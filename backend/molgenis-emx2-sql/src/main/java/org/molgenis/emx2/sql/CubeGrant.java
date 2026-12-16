package org.molgenis.emx2.sql;

import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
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
   * A column counts the table that owns it, which an inherited column does not share with its node.
   */
  public void reads(Database database, Column column) {
    TableMetadata owner = column.getTable();
    if (owner == null || isOntology(owner)) {
      return;
    }
    Level own = levelOf(database, owner);
    if (!own.isAtLeast(Level.EXISTS)) {
      throw new MolgenisException(
          "Cube failed: column "
              + column.getName()
              + " needs EXISTS permission on table "
              + owner.getTableName());
    }
    touched.add(owner, own);
  }

  /** Below Viewer a primary key is row identity, so it reads as a label, which needs Viewer. */
  public SqlCubeQuery.Kind kindAt(Column column) {
    if (level != Level.VIEWER
        && column.isPrimaryKey()
        && !column.isReference()
        && !isOntology(column.getTable())) {
      return SqlCubeQuery.Kind.LABEL;
    }
    SqlCubeQuery.Kind kind = SqlCubeQuery.kindOf(column);
    if (kind == SqlCubeQuery.Kind.NONE
        && !column.isSystemColumn()
        && !column.getColumnType().isArray()
        && isOntology(column.getTable())) {
      return SqlCubeQuery.Kind.LABEL;
    }
    return kind;
  }

  public Level level() {
    return level;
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
