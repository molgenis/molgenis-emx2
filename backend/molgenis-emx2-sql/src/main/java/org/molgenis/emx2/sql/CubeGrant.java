package org.molgenis.emx2.sql;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;

/**
 * What a user may read from one node of a cube. A cube answers at one level: the lowest of the
 * user's levels on the tables it touches. A grant holds the level of its node's table, no higher
 * than the cap it was made with, and a cube and the GraphQL type of one ask this class and nothing
 * else.
 *
 * <p>At Viewer a node offers every dimension and label. Below Viewer it offers ontologies, enums,
 * booleans and bins, no label, and so never groups by row identity. The one exception is a ref or
 * ref_array from a Viewer table to a table below Viewer: that node offers only the primary key and
 * the columns that the ref's label names, with no value and no measure, and does not touch the
 * target table.
 */
public final class CubeGrant {
  private static final String SEPARATOR = "_0_";
  private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");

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

  /** The columns of a node that a label may read, and the links among them with their own. */
  private record Allowed(Set<String> labels, Map<String, Allowed> links) {
    static Allowed of(Column ref) {
      Allowed allowed = new Allowed(new HashSet<>(), new HashMap<>());
      add(allowed, ref.getRefLabel());
      add(allowed, ref.getRefLabelDefault());
      return allowed;
    }

    private static void add(Allowed allowed, String template) {
      if (template == null) {
        return;
      }
      Matcher matcher = PLACEHOLDER.matcher(template);
      while (matcher.find()) {
        allowed.addPath(matcher.group(1).split("\\.", -1), 0);
      }
    }

    private void addPath(String[] path, int from) {
      if (from == path.length - 1) {
        labels.add(path[from]);
      } else {
        links
            .computeIfAbsent(path[from], name -> new Allowed(new HashSet<>(), new HashMap<>()))
            .addPath(path, from + 1);
      }
    }
  }

  private final Level level;
  private final Level cap;
  private final Allowed allowed;
  private final String typeKey;
  private final boolean ontology;
  private final Touched touched;

  private CubeGrant(
      Level own, Level cap, Allowed allowed, String typeKey, boolean ontology, Touched touched) {
    this.level = own.isAtLeast(cap) ? cap : own;
    this.cap = cap;
    this.allowed = allowed;
    this.typeKey = typeKey;
    this.ontology = ontology;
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
    Level own = levelOf(database, table);
    if (!own.isAtLeast(Level.EXISTS)) {
      return null;
    }
    touched.add(table, own);
    return new CubeGrant(own, cap, null, "", isOntology(table), touched);
  }

  private static boolean isOntology(TableMetadata table) {
    return table.getTableType() == TableType.ONTOLOGIES;
  }

  /** The tables the query reads through the grants made from this one, and their lowest level. */
  public Touched touched() {
    return touched;
  }

  /**
   * The grant on the node a link leads to; null when that link is not offered. A node that reads
   * the target's rows touches the target's table; a key-and-label node does not.
   */
  public CubeGrant child(Database database, Column link) {
    Level target = levelOf(database, link.getRefTable());
    if (!target.isAtLeast(Level.EXISTS)) {
      return null;
    }
    String key = typeKey + SEPARATOR + safe(link.getIdentifier());
    if (allowed != null) {
      Allowed next = allowed.links().get(link.getIdentifier());
      return next == null || !keysAreInTheHoldingRow(link)
          ? null
          : new CubeGrant(target, cap, next, key, false, touched);
    }
    if (!link.isOntology()
        && level == Level.VIEWER
        && target != Level.VIEWER
        && keysAreInTheHoldingRow(link)) {
      String via = "_via_" + safe(link.getSchemaName()) + SEPARATOR + safe(link.getTableName());
      return new CubeGrant(target, cap, Allowed.of(link), via + key, false, touched);
    }
    touched.add(link.getRefTable(), target);
    return new CubeGrant(target, cap, null, "", isOntology(link.getRefTable()), touched);
  }

  /** A leaf operator on a link reads the target's rows: false when the user may not. */
  public boolean touchLeaf(Database database, Column link) {
    Level target = levelOf(database, link.getRefTable());
    if (target.isAtLeast(Level.EXISTS)) {
      touched.add(link.getRefTable(), target);
    }
    return target.isAtLeast(Level.EXISTS);
  }

  /**
   * A GraphQL name part where no two names give the same text: underscores double, others escape.
   */
  private static String safe(String name) {
    StringBuilder result = new StringBuilder();
    name.codePoints()
        .forEach(
            code -> {
              if (code == '_') {
                result.append("__");
              } else if (Character.isLetterOrDigit(code) && code < 128) {
                result.appendCodePoint(code);
              } else {
                result.append("_x").append(Integer.toHexString(code)).append('_');
              }
            });
    return result.toString();
  }

  private static boolean keysAreInTheHoldingRow(Column link) {
    return link.getColumnType() == ColumnType.REF || link.getColumnType() == ColumnType.REF_ARRAY;
  }

  /** Tells apart the GraphQL types of one table that offer different fields. */
  public String typeKey() {
    return typeKey;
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

  /** A node that shows only a target's key and label has no measure, whatever the level. */
  public boolean offersMeasures() {
    return allowed == null;
  }

  /** Enum, boolean and bin dimensions, and ontology links. */
  public boolean offersValues() {
    return allowed == null;
  }

  public boolean canOrderByCount() {
    return offersMeasures() && isExact();
  }

  /** Sum and average of a binned column give exact values, so they need Viewer. */
  public boolean offersMeasureOf(Column column) {
    return offersMeasures()
        && column.getColumnType().isNumericType()
        && (level == Level.VIEWER || CubeBins.of(column) == null);
  }

  /** Viewer on a node reached with all its dimensions: it takes any filter. */
  public boolean isUnrestricted() {
    return allowed == null && (level == Level.VIEWER || ontology);
  }

  public boolean canSearch() {
    return allowed == null && level == Level.VIEWER;
  }

  /** A key or label column of a key-only node, whatever its type; a ref column is never one. */
  private boolean isOfferedKeyOrLabel(Column column) {
    return !column.isReference()
        && !column.isSystemColumn()
        && (column.getKey() == 1 || allowed.labels().contains(column.getIdentifier()));
  }

  /** The kind a node reads a column as: a key-only node reads its key and labels as labels. */
  public SqlCubeQuery.Kind kindAt(Column column) {
    if (allowed != null && isOfferedKeyOrLabel(column)) {
      return SqlCubeQuery.Kind.LABEL;
    }
    return SqlCubeQuery.kindOf(column);
  }

  public boolean offersLabel(Column column) {
    return allowed == null ? level == Level.VIEWER || ontology : isOfferedKeyOrLabel(column);
  }
}
