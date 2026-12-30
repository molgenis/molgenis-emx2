package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;
import java.util.Set;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.TableMetadata;

/** What a user and an administrator can do about a cube that reached its time limit. */
class CubeTimeoutAdvice {

  private final CubeSelectedTable base;
  private final boolean isFacet;
  private final int timeoutSeconds;

  CubeTimeoutAdvice(CubeSelection selection, int timeoutSeconds) {
    this.base = requireNonNull(selection).base();
    this.isFacet = selection.isFacet();
    this.timeoutSeconds = timeoutSeconds;
  }

  int timeoutSeconds() {
    return timeoutSeconds;
  }

  String userMessage() {
    return isFacet ? facetMessage() : cubeMessage();
  }

  /** A facet has no timeout argument, and no other dimension to split it by. */
  private String facetMessage() {
    return "Facet on %s did not finish within %d seconds. %s. Add a filter to the facet."
        .formatted(baseName(), timeoutSeconds, indexAdvice());
  }

  private String cubeMessage() {
    Set<String> lists = new LinkedHashSet<>();
    for (CubeSelectedTable table : base.withAllReadTables()) {
      if (table.isList()) {
        lists.add(baseName() + "." + table.path());
      }
    }
    return "Cube on %s did not finish within %d seconds. List steps in the query: %s. %s."
            .formatted(
                baseName(),
                timeoutSeconds,
                lists.isEmpty() ? "none" : String.join(", ", lists),
                indexAdvice())
        + " Add a filter to the cube, or split it per group: run one cube per value of a dimension."
        + " A Manager of the schema or an admin can run the cube with a longer time limit, up to the"
        + " server maximum of %d seconds, with the timeout argument."
            .formatted(CubeSettings.maxTimeoutSeconds());
  }

  /** Names and paths only, because a filter value can be personal data. */
  String logMessage() {
    Set<String> dimensions = new LinkedHashSet<>();
    Set<String> filters = new LinkedHashSet<>();
    for (CubeSelectedTable table : base.withAllReadTables()) {
      String prefix = table.isBase() ? "" : table.path() + ".";
      table
          .fields()
          .forEach(
              (name, field) -> {
                if (field instanceof CubeSelectedDimension
                    || field instanceof CubeSelectedPathDimension
                    || field instanceof CubeSelectedLabel) {
                  dimensions.add(prefix + name);
                }
              });
      addFilterPaths(prefix, table.filter(), filters);
    }
    return "Cube timed out: schema %s, table %s, limit %d seconds, dimensions %s, filters %s"
        .formatted(
            base.metadata().getSchemaName(), baseName(), timeoutSeconds, dimensions, filters);
  }

  private static void addFilterPaths(String prefix, Filter filter, Set<String> paths) {
    for (Filter part : filter.getSubfilters()) {
      boolean isGroup = part.getOperator() == Operator.AND || part.getOperator() == Operator.OR;
      String path = isGroup ? prefix : prefix + part.getColumn();
      if (part.getSubfilters().isEmpty()) {
        paths.add(path);
      } else {
        addFilterPaths(isGroup ? path : path + ".", part, paths);
      }
    }
  }

  private String baseName() {
    return base.metadata().getTableName();
  }

  private String indexAdvice() {
    List<String> entries = indexEntries();
    return entries.isEmpty()
        ? "No indexes entry applies"
        : "An indexes entry would serve it: " + String.join(" and ", entries);
  }

  private List<String> indexEntries() {
    List<String> result = new ArrayList<>();
    for (CubeSelectedTable table : base.withAllReadTables()) {
      if (!table.isRefbackOfSingleRef()) {
        continue;
      }
      Column linkToParent = table.parentLinkColumn().getRefBackColumn();
      TableMetadata storage = linkToParent.getTable();
      List<String> entry = new ArrayList<>(storedDimensions(table));
      if (!entry.isEmpty() && storedColumnNames(storage).containsAll(entry)) {
        entry.add(linkToParent.getName());
        if (!isDeclared(storage, entry)) {
          result.add("table " + storage.getTableName() + ": " + String.join(",", entry));
        }
      }
    }
    return result;
  }

  /** Without the columns that a subclass inherits, except the key. */
  private static List<String> storedColumnNames(TableMetadata table) {
    return table.getStoredColumns().stream().map(Column::getName).toList();
  }

  private static boolean isDeclared(TableMetadata table, List<String> entry) {
    return table.getIndexEntries().stream()
        .anyMatch(declared -> new HashSet<>(declared).equals(new HashSet<>(entry)));
  }

  /** Empty when the list also groups by a value that an index on its columns does not hold. */
  private Set<String> storedDimensions(CubeSelectedTable list) {
    if (!list.labelKey().isEmpty()) {
      return Set.of();
    }
    CubeSelectedTable listBehindARef = CubeSqlLinkSets.findFirstListBehindRef(base);
    SequencedSet<String> result = new LinkedHashSet<>();
    for (CubeSelected field : list.fields().values()) {
      if (field instanceof CubeSelectedPathDimension) {
        return Set.of();
      } else if (field instanceof CubeSelectedDimension dimension) {
        if (dimension.breaks() != null || dimension.elements() != null) {
          return Set.of();
        }
        result.add(dimension.column().sourceField().getName());
      } else if (field instanceof CubeSelectedTable linked && linked.hasDimensions()) {
        if (linked.parentLinkColumn().isRefArray()) {
          return Set.of();
        }
        String column = linked.parentLinkColumn().getName();
        if (linked.isOnPathTo(listBehindARef)) {
          result.addFirst(column);
        } else if (!linked.isList()) {
          result.addLast(column);
        }
      }
    }
    return result;
  }
}
