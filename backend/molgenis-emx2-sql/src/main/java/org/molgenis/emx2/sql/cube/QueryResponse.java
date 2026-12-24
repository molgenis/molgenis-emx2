package org.molgenis.emx2.sql.cube;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Result;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.cube.QueryRequest.Item;
import org.molgenis.emx2.sql.cube.QueryRequest.Key;
import org.molgenis.emx2.sql.cube.QueryRequest.Measure;
import org.molgenis.emx2.sql.cube.QueryRequest.Node;
import org.molgenis.emx2.sql.cube.QueryRequest.Ordering;
import org.molgenis.emx2.sql.cube.SqlCubeQuery.Kind;

/**
 * The groups a cube returns: merges the records of its statements by the group keys, applies the
 * order and the page in Java where the statements cannot, leaves out the groups below the floor of
 * 10 roots, and writes each group as a map.
 */
final class QueryResponse {
  static final String RANK_PREFIX = "o_";
  static final String KEY_RANK = "key_rank";

  private final QueryRequest request;
  private final int offset;
  private final int limit;

  QueryResponse(QueryRequest request, int offset, int limit) {
    this.request = request;
    this.offset = offset;
    this.limit = limit;
  }

  private static boolean isShown(long count, Permissions permissions) {
    return permissions.isExact() || count >= SqlQuery.AGGREGATE_COUNT_THRESHOLD;
  }

  private List<Merged> sortedAndPaged(List<Merged> rows) {
    int size = request.orderings.size();
    String[] aliases = new String[size];
    boolean[] reversed = new boolean[size];
    for (int i = 0; i < size; i++) {
      Ordering ordering = request.orderings.get(i);
      if (ordering.separateCount()) {
        aliases[i] = ordering.node().countAlias;
        reversed[i] = ordering.order() == Order.DESC;
      } else {
        aliases[i] = RANK_PREFIX + i;
      }
    }
    List<Ranked> sorted = new ArrayList<>();
    for (Merged row : rows) {
      long[] ranks = new long[size + 1];
      for (int i = 0; i < size; i++) {
        ranks[i] = row.number(aliases[i]);
      }
      ranks[size] = row.number(KEY_RANK);
      sorted.add(new Ranked(row, ranks));
    }
    sorted.sort(
        (a, b) -> {
          for (int i = 0; i < size; i++) {
            int order = Long.compare(a.ranks()[i], b.ranks()[i]);
            if (order != 0) {
              return reversed[i] ? -order : order;
            }
          }
          return Long.compare(a.ranks()[size], b.ranks()[size]);
        });
    int from = Math.min(offset, sorted.size());
    int end = limit > 0 ? Math.min(sorted.size(), from + limit) : sorted.size();
    return sorted.subList(from, end).stream().map(Ranked::row).toList();
  }

  /** The groups of the first statement, with the rows of the other statements at the same keys. */
  private List<Merged> merge(List<Result<Record>> results) {
    Map<String, Slot> slots = slotsOf(results);
    List<Map<List<Object>, Record>> byKeys = new ArrayList<>();
    for (Result<Record> result : results.subList(1, results.size())) {
      Map<List<Object>, Record> lookup = new HashMap<>();
      result.forEach(record -> lookup.put(keysOf(record), record));
      byKeys.add(lookup);
    }
    List<Merged> rows = new ArrayList<>();
    for (Record record : results.get(0)) {
      Merged row = new Merged(record, slots);
      if (!byKeys.isEmpty()) {
        List<Object> groupKeys = keysOf(record);
        byKeys.forEach(lookup -> row.others.add(lookup.get(groupKeys)));
      }
      rows.add(row);
    }
    return rows;
  }

  private Map<String, Slot> slotsOf(List<Result<Record>> results) {
    Map<String, Slot> slots = new HashMap<>();
    for (int statement = 0; statement < results.size(); statement++) {
      Field<?>[] fields = results.get(statement).fields();
      for (int column = 0; column < fields.length; column++) {
        slots.putIfAbsent(fields[column].getName(), new Slot(statement, column));
      }
    }
    return slots;
  }

  private List<Object> keysOf(Record record) {
    List<Object> values = new ArrayList<>();
    for (Key key : request.keys) {
      values.add(record.get(key.alias));
    }
    return values;
  }

  List<Map<String, Object>> groups(List<Result<Record>> results) {
    List<Merged> rows = merge(results);
    if (request.dropsGroups()) {
      rows =
          rows.stream()
              .filter(row -> isShown(countOf(request.root, row), request.root.permissions))
              .toList();
    }
    if (request.pagesInJava) {
      rows = sortedAndPaged(rows);
    }
    List<Map<String, Object>> groups = new ArrayList<>();
    for (Merged row : rows) {
      groups.add(group(request.root, row));
    }
    return groups;
  }

  private Map<String, Object> group(Node node, Merged row) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (Item item : node.items) {
      out.put(item.outName, itemValue(node, item, row));
    }
    return out;
  }

  private Object itemValue(Node node, Item item, Merged row) {
    return switch (item.kind) {
      case COUNT, EXISTS, RANGE, SUM, AVG -> measureValue(node, item, row);
      case VALUE -> row.get(item.key.alias);
      case BIN_DATE, BIN_DATETIME, BIN_NUMBER ->
          item.bins.range(row.root.get(item.key.alias, Integer.class));
      case LABEL -> row.get(item.labelAlias);
      case LINK -> isPresent(item.child, row) ? group(item.child, row) : null;
      case NONE -> throw new IllegalStateException("A cube item is never NONE");
    };
  }

  private long countOf(Node node, Merged row) {
    return row.number(node.countAlias);
  }

  /** The value of a measure as the user's level shows it: null when it is too small to show. */
  private Object measureValue(Node node, Item item, Merged row) {
    long count = countOf(node, row);
    return switch (item.kind) {
      case EXISTS -> isShown(count, node.permissions) ? count > 0 : null;
      case RANGE -> isShown(count, node.permissions) ? range(count) : null;
      case COUNT -> isShown(count, node.permissions) ? count : null;
      case SUM, AVG -> sumOrAverage(node, row, item.kind == Kind.SUM);
      default -> throw new IllegalStateException("Not a measure: " + item.kind);
    };
  }

  private static Map<String, Long> range(long count) {
    long step = SqlQuery.AGGREGATE_RANGE_STEPSIZE;
    long from = count / step * step;
    Map<String, Long> range = new LinkedHashMap<>();
    range.put(Bins.FROM, from);
    range.put(Bins.TO, from + step - 1);
    return range;
  }

  private Map<String, Object> sumOrAverage(Node node, Merged row, boolean sum) {
    Map<String, Object> values = new LinkedHashMap<>();
    for (Measure measure : node.measures.values()) {
      if (sum ? measure.sum : measure.avg) {
        Object value = row.get(sum ? measure.sumAlias : measure.avgAlias);
        boolean shown = isShown(row.number(measure.valueCountAlias), node.permissions);
        values.put(measure.identifier, shown ? value : null);
      }
    }
    return values;
  }

  private boolean isPresent(Node node, Merged row) {
    if (node.presence != null) {
      return Boolean.TRUE.equals(row.get(node.presence.alias));
    }
    return node.identity.isEmpty()
        || node.identity.stream().anyMatch(key -> row.get(key.alias) != null);
  }

  /** Where an alias is read: the first statement that selects it, and its column there. */
  private record Slot(int statement, int column) {}

  /** A group with its order ranks read once: one per order entry, then the key rank. */
  private record Ranked(Merged row, long[] ranks) {}

  /** A group of the root's statement and the rows of the other statements at the same keys. */
  private static final class Merged {
    final Record root;
    final List<Record> others = new ArrayList<>();
    private final Map<String, Slot> slots;

    Merged(Record root, Map<String, Slot> slots) {
      this.root = root;
      this.slots = slots;
    }

    Object get(String alias) {
      Slot slot = slots.get(alias);
      if (slot == null) {
        return null;
      }
      Record record = slot.statement() == 0 ? root : others.get(slot.statement() - 1);
      return record == null ? null : record.get(slot.column());
    }

    long number(String alias) {
      Object value = get(alias);
      return value == null ? 0L : ((Number) value).longValue();
    }
  }
}
