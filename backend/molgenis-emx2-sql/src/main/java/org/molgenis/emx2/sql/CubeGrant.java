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

/**
 * What a user may read from one node of a cube: the measures their level on the node's table gives,
 * and which columns of the table may be dimensions or labels. A cube, and the GraphQL type of one,
 * ask this class and nothing else.
 *
 * <p>Viewer on the table gives every dimension and label. Below Viewer a node offers ontologies,
 * enums, booleans and bins, no label, and so never groups by row identity. A node reached by a ref
 * or ref_array from a Viewer table, where the user is not Viewer on it, offers only the primary key
 * and the columns that the ref's label names, with no value and no measure. A refback from a Viewer
 * table, and any link from a table below Viewer, leads to a node that offers values only, however
 * high the user's level on the target is.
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

  enum Mode {
    FULL,
    RESTRICTED,
    VALUES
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
  private final Mode mode;
  private final Allowed allowed;
  private final String typeKey;

  private CubeGrant(Level level, Mode mode, Allowed allowed, String typeKey) {
    this.level = level;
    this.mode = mode;
    this.allowed = allowed;
    this.typeKey = typeKey;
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

  /** The grant on a root; null when the user may not even ask whether the table has rows. */
  public static CubeGrant root(Database database, TableMetadata table) {
    Level level = levelOf(database, table);
    return level.isAtLeast(Level.EXISTS) ? new CubeGrant(level, Mode.FULL, null, "") : null;
  }

  /** The grant on the node a link leads to; null when that link is not offered. */
  public CubeGrant child(Database database, Column link) {
    Level target = levelOf(database, link.getRefTable());
    if (!target.isAtLeast(Level.EXISTS)) {
      return null;
    }
    String key = typeKey + SEPARATOR + safe(link.getIdentifier());
    if (mode == Mode.RESTRICTED) {
      return restrictedChild(target, link, key);
    }
    if (link.isOntology()) {
      return new CubeGrant(target, Mode.FULL, null, "");
    }
    if (mode != Mode.FULL || level != Level.VIEWER) {
      return new CubeGrant(target, Mode.VALUES, null, "_values");
    }
    return fullChild(target, link, key);
  }

  private CubeGrant restrictedChild(Level target, Column link, String key) {
    Allowed next = allowed.links().get(link.getIdentifier());
    if (next == null || !keysAreInTheHoldingRow(link)) {
      return null;
    }
    return new CubeGrant(target, Mode.RESTRICTED, next, key);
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

  private CubeGrant fullChild(Level target, Column link, String key) {
    if (target == Level.VIEWER) {
      return new CubeGrant(target, Mode.FULL, null, "");
    }
    if (!keysAreInTheHoldingRow(link)) {
      return new CubeGrant(target, Mode.VALUES, null, "_values");
    }
    return new CubeGrant(
        target,
        Mode.RESTRICTED,
        Allowed.of(link),
        "_via_" + safe(link.getSchemaName()) + SEPARATOR + safe(link.getTableName()) + key);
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
    return mode != Mode.RESTRICTED;
  }

  /** Enum, boolean and bin dimensions, and ontology links. */
  public boolean offersValues() {
    return mode != Mode.RESTRICTED;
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

  /** Viewer on a node reached with all its dimensions: it takes any filter, also a search. */
  public boolean isUnrestricted() {
    return mode == Mode.FULL && level == Level.VIEWER;
  }

  public boolean canSearch() {
    return isUnrestricted();
  }

  /** A key or label column of a key-only node, whatever its type; a ref column is never one. */
  private boolean isOfferedKeyOrLabel(Column column) {
    return !column.isReference()
        && !column.isSystemColumn()
        && (column.getKey() == 1 || allowed.labels().contains(column.getIdentifier()));
  }

  /** The kind a node reads a column as: a key-only node reads its key and labels as labels. */
  public SqlCubeQuery.Kind kindAt(Column column) {
    SqlCubeQuery.Kind kind = SqlCubeQuery.kindOf(column);
    if (kind == SqlCubeQuery.Kind.NONE && mode == Mode.RESTRICTED && isOfferedKeyOrLabel(column)) {
      return SqlCubeQuery.Kind.LABEL;
    }
    return kind;
  }

  /** The same grant with a level no higher than the given one, for the measures of a group. */
  CubeGrant cappedAt(Level cap) {
    return level.isAtLeast(cap) ? new CubeGrant(cap, mode, allowed, typeKey) : this;
  }

  public boolean offersLabel(Column column) {
    return switch (mode) {
      case FULL -> level == Level.VIEWER;
      case RESTRICTED -> isOfferedKeyOrLabel(column);
      case VALUES -> false;
    };
  }
}
