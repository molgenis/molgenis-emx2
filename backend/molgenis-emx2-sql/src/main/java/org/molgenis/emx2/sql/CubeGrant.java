package org.molgenis.emx2.sql;

import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;

/**
 * What a user may read from one node of a cube. A cube answers at one level: the lowest of the
 * user's levels on the tables it touches, and every node, link and filter touches its table. A
 * grant holds the level of its node's table, no higher than the cap it was made with. A cube, and
 * the GraphQL type of one, ask this class and nothing else.
 *
 * <p>At Viewer a node offers every dimension and label. Below Viewer it offers ontologies, enums,
 * booleans and bins, no label, and so never groups by row identity: a primary key is never a
 * dimension, a filter or a measure there. A column counts the table that owns it. An ontology table
 * never counts and offers all its columns at every level; a link out of it counts its target.
 */
public final class CubeGrant {

  /** The level of a user on a table; Viewer is above Count. */
  public enum Level {
    NONE,
    EXISTS,
    RANGE,
    AGGREGATOR,
    COUNT,
    VIEWER;

    boolean isAtLeast(Level other) {
      return ordinal() >= other.ordinal();
    }
  }

  /** The lowest level among the tables a query touches, and the table that sets it. */
  public static final class Touched {
    private Level level = Level.VIEWER;
    private String table;

    void add(TableMetadata touched, Level own) {
      if (own.ordinal() < level.ordinal()) {
        level = own;
        table = touched.getTableName();
      }
    }

    public Level level() {
      return level;
    }

    /** Why a cube answers below Viewer; empty when it does not. */
    public String because() {
      return level == Level.VIEWER
          ? ""
          : ". The cube answers at one level, the lowest of the tables it reads: here "
              + level
              + ", because it reads table "
              + table
              + ", where your level is "
              + level
              + ".";
    }
  }

  private final Level level;
  private final Level cap;
  private final Touched touched;

  private CubeGrant(Level own, Level cap, Touched touched) {
    this.level = own.isAtLeast(cap) ? cap : own;
    this.cap = cap;
    this.touched = touched;
  }

  public static Level levelOf(Database database, TableMetadata table) {
    Schema own = database.getSchema(table.getSchemaName());
    if (own == null) {
      return Level.NONE;
    }
    if (PermissionEvaluator.canView(own, table)) {
      return Level.VIEWER;
    }
    AggregateLevel aggregate = PermissionEvaluator.getAggregateLevel(own, table);
    return Level.valueOf(aggregate.name());
  }

  /** True when the user sees only some rows of the table; also when the schema is unknown. */
  public static boolean isRowLevelRestricted(Database database, TableMetadata table) {
    Schema own = database.getSchema(table.getSchemaName());
    return own == null || PermissionEvaluator.isRowLevelRestricted(own, table);
  }

  /** The grant on a root at the user's own level, for the types of the GraphQL schema. */
  public static CubeGrant root(Database database, TableMetadata table) {
    return root(database, table, Level.VIEWER, new Touched());
  }

  /** The grant on a root, no higher than cap; null when the user may not ask if it has rows. */
  public static CubeGrant root(Database database, TableMetadata table, Level cap, Touched touched) {
    return of(database, table, cap, touched);
  }

  /** The grant on the node a link leads to, which touches its table; null when not offered. */
  public CubeGrant child(Database database, Column link) {
    return of(database, link.getRefTable(), cap, touched);
  }

  private static CubeGrant of(Database database, TableMetadata table, Level cap, Touched touched) {
    Level own = levelOf(database, table);
    if (!own.isAtLeast(Level.EXISTS)) {
      return null;
    }
    if (!isOntology(table)) {
      touched.add(table, own);
    }
    return new CubeGrant(own, cap, touched);
  }

  public static boolean isOntology(TableMetadata table) {
    return table.getTableType() == TableType.ONTOLOGIES;
  }

  /**
   * The one way a cube gets a column of a table by name: selection, filter at any depth and measure
   * all call it, so every column the query reaches counts the table that owns it. The text search
   * column counts every table whose text it holds. Null when the table has no such column.
   */
  public Column column(Database database, TableMetadata table, String name) {
    if (Constants.TEXT_SEARCH_COLUMN_NAME.equals(name)) {
      readsSearch(database, table);
      return null;
    }
    Column column = table.getColumnByNameIncludingSubclasses(name);
    if (column != null) {
      touch(database, column.getTable(), column.getName());
    }
    return column;
  }

  /** Search matches the text of a table and of every table it inherits. */
  public void readsSearch(Database database, TableMetadata table) {
    for (TableMetadata owner = table; owner != null; owner = owner.getInheritedTable()) {
      touch(database, owner, Constants.TEXT_SEARCH_COLUMN_NAME);
    }
  }

  private void touch(Database database, TableMetadata owner, String what) {
    if (owner == null || isOntology(owner)) {
      return;
    }
    Level own = levelOf(database, owner);
    if (!own.isAtLeast(Level.EXISTS)) {
      throw new MolgenisException(
          "Cube failed: column "
              + what
              + " needs EXISTS permission on table "
              + owner.getTableName());
    }
    touched.add(owner, own);
  }

  /**
   * The key of a table that is not an ontology is row identity: below Viewer it is never offered.
   */
  public boolean isIdentity(Column column) {
    return level != Level.VIEWER && column.isPrimaryKey() && !isOntology(column.getTable());
  }

  /**
   * What a column is at this node. Decided in this order: a key is identity and reads as a label,
   * whatever its type, except that at Viewer a key that is a link or an enum or boolean keeps its
   * kind; then the kind of the column; an ontology table also offers its columns that have no kind.
   */
  public SqlCubeQuery.Kind kindAt(Column column) {
    SqlCubeQuery.Kind kind = SqlCubeQuery.kindOf(column);
    if (!isOntology(column.getTable())
        && column.isPrimaryKey()
        && !column.isSystemColumn()
        && (level != Level.VIEWER
            || kind != SqlCubeQuery.Kind.LINK && kind != SqlCubeQuery.Kind.VALUE)) {
      return SqlCubeQuery.Kind.LABEL;
    }
    if (kind == SqlCubeQuery.Kind.NONE
        && !column.isSystemColumn()
        && !column.getColumnType().isArray()
        && isOntology(column.getTable())) {
      return SqlCubeQuery.Kind.LABEL;
    }
    return kind;
  }

  public boolean canRange() {
    return level.isAtLeast(Level.RANGE);
  }

  /** Count, sum and average, which are null under 10 unless the level is Count or Viewer. */
  public boolean canCount() {
    return level.isAtLeast(Level.AGGREGATOR);
  }

  public boolean isExact() {
    return level.isAtLeast(Level.COUNT);
  }

  /** Sum and average of a binned column give exact values, so they need Viewer. */
  public boolean offersMeasureOf(Column column) {
    return column.getColumnType().isNumericType()
        && (level == Level.VIEWER || CubeBins.of(column) == null && !column.isPrimaryKey());
  }

  /** Viewer takes any filter, also a search. */
  public boolean isViewer() {
    return level == Level.VIEWER;
  }

  /** A label, a key and a string need Viewer, except in an ontology table. */
  public boolean offersLabel(Column column) {
    return level == Level.VIEWER || isOntology(column.getTable());
  }
}
