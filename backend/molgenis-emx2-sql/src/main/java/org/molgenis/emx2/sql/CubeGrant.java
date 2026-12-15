package org.molgenis.emx2.sql;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;

/**
 * What a user may read from one node of a cube: the measures their level on the node's table gives,
 * and which columns of the table may be dimensions or labels. A cube, and the GraphQL type of one,
 * ask this class and nothing else.
 *
 * <p>Viewer on the table gives every dimension and label. Below Viewer a root offers only
 * ontologies, enums, booleans and bins. A node reached by a plain ref from a Viewer table, where
 * the user is not Viewer, offers the primary key and the columns that the ref's label names. A node
 * reached by a plain ref from a table below Viewer offers measures only.
 */
public final class CubeGrant {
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
    MEASURES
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
    String key = typeKey + "_" + link.getIdentifier();
    return switch (mode) {
      case MEASURES -> null;
      case RESTRICTED -> {
        Allowed next = allowed.links().get(link.getName());
        yield next == null ? null : new CubeGrant(target, Mode.RESTRICTED, next, key);
      }
      case FULL -> fullChild(target, link, key);
    };
  }

  private CubeGrant fullChild(Level target, Column link, String key) {
    if (link.isOntology()) {
      return new CubeGrant(target, Mode.FULL, null, "");
    }
    if (level != Level.VIEWER) {
      return new CubeGrant(target, Mode.MEASURES, null, "_measures");
    }
    if (target == Level.VIEWER) {
      return new CubeGrant(target, Mode.FULL, null, "");
    }
    return new CubeGrant(
        target,
        Mode.RESTRICTED,
        Allowed.of(link),
        "_via_" + link.getTableName().replaceAll("\\W", "_") + key);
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

  public boolean canSearch() {
    return level == Level.VIEWER;
  }

  /** An enum, a boolean or a bin of the node's own column. */
  public boolean offersValue() {
    return mode == Mode.FULL;
  }

  public boolean offersLabel(Column column) {
    return switch (mode) {
      case FULL -> level == Level.VIEWER;
      case RESTRICTED -> allowed.labels().contains(column.getName());
      case MEASURES -> false;
    };
  }
}
