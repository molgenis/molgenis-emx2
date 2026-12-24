package org.molgenis.emx2.sql.cube;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;

/**
 * What a user may read from one node of a cube. A cube answers at one level: the lowest of the
 * user's levels on the tables it touches, and every node, link and filter touches its table. A
 * Permissions holds the level of its node's table, no higher than the cap it was made with. A cube,
 * and the GraphQL type of one, ask this class and nothing else.
 *
 * <p>At Viewer a node offers every dimension and label. Below Viewer it offers ontologies, enums,
 * booleans and bins, no label, and so never groups by row identity: a primary key is never a
 * dimension, a filter or a measure there. A column counts the table that owns it. A lookup is open:
 * a table the user can view whole, reached through a ref, that is not the root or a table reached
 * through a refback on the path. Permission decides, not table type: every user can view an
 * ontology, so an ontology reached through a ref is a lookup. Its key and labels are offered at
 * every level, because one of its rows is shared by many roots. A lookup with a table below it that
 * is no lookup is closed in that query, so its key never stands beside a row the user cannot view.
 */
public final class Permissions {

  /**
   * The {@link org.molgenis.emx2.AggregateLevel} of a user on a table, with Viewer above Count: a
   * Viewer reads every row, so a cube offers every dimension and label.
   */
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

  /**
   * The lowest level among the tables a query touches, the table that sets it, and the lookups
   * closed by a table below them.
   */
  public static final class Touched {
    private Level level = Level.VIEWER;
    private String table;
    private final Map<String, String> closedBy = new HashMap<>();
    private final Map<String, Map<String, Optional<Column>>> columns = new HashMap<>();

    void add(TableMetadata touched, Level own) {
      if (own.ordinal() < level.ordinal()) {
        level = own;
        table = touched.getTableName();
      }
    }

    public Level level() {
      return level;
    }

    private void close(TableMetadata lookup, TableMetadata below) {
      closedBy.putIfAbsent(nameOf(lookup), below.getTableName());
    }

    private String closedBy(TableMetadata lookup) {
      return closedBy.get(nameOf(lookup));
    }

    private Column column(TableMetadata table, String name) {
      return columns
          .computeIfAbsent(nameOf(table), key -> new HashMap<>())
          .computeIfAbsent(
              name, key -> Optional.ofNullable(table.getColumnByNameIncludingSubclasses(key)))
          .orElse(null);
    }

    private static String nameOf(TableMetadata table) {
      return table.getSchemaName() + "." + table.getTableName();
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

  private final Database database;
  private final TableMetadata table;
  private final Permissions parent;
  private final Level level;
  private final Level cap;
  private final Touched touched;
  private final List<TableMetadata> owned;
  private final boolean lookup;
  private final boolean rowLevelRestricted;

  private Permissions(
      Database database,
      TableMetadata table,
      Permissions parent,
      Level own,
      Level cap,
      Touched touched,
      List<TableMetadata> owned,
      boolean throughRef) {
    this.database = database;
    this.table = table;
    this.parent = parent;
    this.level = own.isAtLeast(cap) ? cap : own;
    this.cap = cap;
    this.touched = touched;
    this.owned = owned;
    this.rowLevelRestricted = isRowLevelRestricted(database, table);
    this.lookup =
        throughRef
            && own == Level.VIEWER
            && !rowLevelRestricted
            && owned.stream().noneMatch(each -> inherits(table, each) || inherits(each, table));
  }

  public static Level levelOf(Database database, TableMetadata table) {
    Schema own = database.getSchema(table.getSchemaName());
    if (own == null) {
      return Level.NONE;
    }
    if (PermissionEvaluator.canView(own, table)) {
      return Level.VIEWER;
    }
    return switch (PermissionEvaluator.getAggregateLevel(own, table)) {
      case NONE -> Level.NONE;
      case EXISTS -> Level.EXISTS;
      case RANGE -> Level.RANGE;
      case AGGREGATOR -> Level.AGGREGATOR;
      case COUNT -> Level.COUNT;
    };
  }

  private static boolean isRowLevelRestricted(Database database, TableMetadata table) {
    Schema own = database.getSchema(table.getSchemaName());
    return own == null || PermissionEvaluator.isRowLevelRestricted(own, table);
  }

  /** The permissions on a root at the user's own level, for the types of the GraphQL schema. */
  public static Permissions root(Database database, TableMetadata table) {
    return root(database, table, Level.VIEWER, new Touched());
  }

  TableMetadata table() {
    return table;
  }

  /** True when the user sees only some rows of the table; also when the schema is unknown. */
  public boolean isRowLevelRestricted() {
    return rowLevelRestricted;
  }

  /**
   * The permissions on the node a link leads to, which touches its table; null when not offered.
   */
  public Permissions child(Column link) {
    TableMetadata target = link.getRefTable();
    boolean throughRef = link.getColumnType() != ColumnType.REFBACK;
    List<TableMetadata> path = owned;
    if (!throughRef) {
      path = new ArrayList<>(owned);
      path.add(target);
    }
    Permissions child = grant(database, target, this, cap, touched, path, throughRef);
    if (child != null && !child.lookup) {
      for (Permissions above = this; above != null; above = above.parent) {
        if (above.lookup) {
          touched.close(above.table, target);
        }
      }
    }
    return child;
  }

  /**
   * The permissions on a root, no higher than cap; null when the user may not ask if it has rows.
   */
  public static Permissions root(
      Database database, TableMetadata table, Level cap, Touched touched) {
    return grant(database, table, null, cap, touched, List.of(table), false);
  }

  private static Permissions grant(
      Database database,
      TableMetadata table,
      Permissions parent,
      Level cap,
      Touched touched,
      List<TableMetadata> owned,
      boolean throughRef) {
    Level own = levelOf(database, table);
    if (!own.isAtLeast(Level.EXISTS)) {
      return null;
    }
    if (!isOntology(table)) {
      touched.add(table, own);
    }
    return new Permissions(database, table, parent, own, cap, touched, owned, throughRef);
  }

  private boolean isViewable(TableMetadata owner) {
    return levelOf(database, owner) == Level.VIEWER && !isRowLevelRestricted(database, owner);
  }

  private static boolean inherits(TableMetadata table, TableMetadata ancestor) {
    for (TableMetadata each = table; each != null; each = each.getInheritedTable()) {
      if (each.getSchemaName().equals(ancestor.getSchemaName())
          && each.getTableName().equals(ancestor.getTableName())) {
        return true;
      }
    }
    return false;
  }

  public static boolean isOntology(TableMetadata table) {
    return table.getTableType() == TableType.ONTOLOGIES;
  }

  /**
   * The one way a cube gets a column of a table by name: selection, filter at any depth and measure
   * all call it, so every column the query reaches counts the table that owns it. The text search
   * column counts every table whose text it holds. Null when the table has no such column.
   */
  public Column column(String name) {
    if (Constants.TEXT_SEARCH_COLUMN_NAME.equals(name)) {
      readsSearch();
      return null;
    }
    Column column = touched.column(table, name);
    if (column != null) {
      touch(column.getTable(), column.getName());
    }
    return column;
  }

  /** Search matches the text of a table and of every table it inherits. */
  public void readsSearch() {
    for (TableMetadata owner = table; owner != null; owner = owner.getInheritedTable()) {
      touch(owner, Constants.TEXT_SEARCH_COLUMN_NAME);
    }
  }

  private void touch(TableMetadata owner, String what) {
    if (owner == null || isOntology(owner)) {
      return;
    }
    Level own = levelOf(database, owner);
    if (!own.isAtLeast(Level.EXISTS)) {
      throw new LevelRefusal(
          "Cube failed: column "
              + what
              + " needs EXISTS permission on table "
              + owner.getTableName());
    }
    touched.add(owner, own);
  }

  /** True at Viewer and at a lookup that this query does not close. */
  public boolean isOpen() {
    return level == Level.VIEWER || lookup && touched.closedBy(table) == null;
  }

  /** Why this node is a closed lookup in this query; empty when it is not. */
  public String whyClosed() {
    String below = isOpen() || !lookup ? null : touched.closedBy(table);
    return below == null
        ? ""
        : ". Table "
            + table.getTableName()
            + " is a lookup you can view, but this query also reads table "
            + below
            + " below it, which is no lookup for you. Ask for one of the two";
  }

  /** A column of an open node is open when the user can also view the table that holds it. */
  public boolean isOpen(Column column) {
    return level == Level.VIEWER || isOpen() && isViewable(column.getTable());
  }

  /**
   * The key of a table that is not open is row identity: below Viewer it is never offered. A key
   * column that is a link is no identity: the table it leads to decides, as for any link.
   */
  public boolean isIdentity(Column column) {
    return column.isPrimaryKey()
        && SqlCubeQuery.kindOf(column) != SqlCubeQuery.Kind.LINK
        && !isOpen(column);
  }

  /**
   * What a column is at this node. Decided in this order: a key that is no link is identity and
   * reads as a label, whatever its type, except that at Viewer a key that is an enum or boolean
   * keeps its kind; then the kind of the column; an ontology table also offers its columns that
   * have no kind.
   */
  public SqlCubeQuery.Kind kindAt(Column column) {
    SqlCubeQuery.Kind kind = SqlCubeQuery.kindOf(column);
    if (!isOntology(column.getTable())
        && column.isPrimaryKey()
        && !column.isSystemColumn()
        && kind != SqlCubeQuery.Kind.LINK
        && (!isOpen(column) || kind != SqlCubeQuery.Kind.VALUE)) {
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
        && (level == Level.VIEWER || Bins.of(column) == null && !column.isPrimaryKey());
  }

  /** Viewer takes any filter, also a search. */
  public boolean isViewer() {
    return level == Level.VIEWER;
  }
}
