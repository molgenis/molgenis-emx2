package org.molgenis.emx2.sql.groupby;

import static java.util.stream.Collectors.joining;
import static org.molgenis.emx2.sql.SqlQuery.AGGREGATE_RANGE_STEPSIZE;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.jooq.JSONB;
import org.jooq.Record;
import org.molgenis.emx2.MolgenisException;

final class GroupByJson {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private GroupByJson() {}

  static Map<String, Object> fieldsToJson(
      Map<String, ? extends GroupBySelected> fields, Record row) {
    Map<String, Object> result = new LinkedHashMap<>();
    fields.forEach((key, field) -> result.put(key, fieldToJson(field, row)));
    return result;
  }

  static String toJsonString(String groupByName, List<Map<String, Object>> jsonRows) {
    try {
      return MAPPER.writeValueAsString(Map.of(groupByName, jsonRows));
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot write the answer of the grouped count", e);
    }
  }

  private static Object fieldToJson(GroupBySelected field, Record row) {
    return switch (field) {
      case GroupBySelectedTable table ->
          hasLinkedRow(table, row) ? fieldsToJson(table.fields(), row) : null;
      case GroupBySelectedDimension dimension -> dimensionToJson(dimension, row);
      case GroupBySelectedPathDimension dimension -> pathDimensionToJson(dimension, row);
      case GroupBySelectedLabel label -> labelToJson(row.get(label.column().alias(), JSONB.class));
      case GroupBySelectedAggregate aggregate -> aggregateToJson(aggregate, row);
      case GroupBySelectedColumnAggregate numbers -> fieldsToJson(numbers.aggregatesByName(), row);
    };
  }

  private static boolean hasLinkedRow(GroupBySelectedTable table, Record row) {
    return !table.hasDimensions() || row.get(columnOfLinkedRow(table).alias()) != null;
  }

  /** Null in a group without a linked row. */
  private static GroupByColumn columnOfLinkedRow(GroupBySelectedTable table) {
    return table.isList() || table.labelKey().isEmpty()
        ? table.linkedRowExistsColumn()
        : table.labelKey().getFirst();
  }

  private static Object dimensionToJson(GroupBySelectedDimension dimension, Record row) {
    if (dimension.breaks() == null) {
      return row.get(dimension.column().alias());
    }
    Integer binNumber = row.get(dimension.column().alias(), Integer.class);
    return binNumber == null ? null : dimension.breaks().toNameAndLabel(binNumber);
  }

  private static Object pathDimensionToJson(GroupBySelectedPathDimension dimension, Record row) {
    NamedGroups groups = dimension.namedGroups();
    if (groups != null) {
      Integer number = row.get(dimension.columns().getFirst().alias(), Integer.class);
      if (number != null) {
        return withTermFields(groups.toNameAndLabel(number), dimension, row);
      }
    }
    Map<String, Object> value = pathValueToJson(dimension, row);
    if (groups != null && value != null) {
      groups.checkIsNoGroupName(value.get("name"));
    }
    return value == null ? null : withTermFields(value, dimension, row);
  }

  private static Map<String, Object> withTermFields(
      Map<String, Object> value, GroupBySelectedPathDimension dimension, Record row) {
    dimension
        .termFields()
        .forEach((field, alias) -> value.put(field, alias == null ? null : row.get(alias)));
    return value;
  }

  @Nullable
  private static Map<String, Object> pathValueToJson(
      GroupBySelectedPathDimension dimension, Record row) {
    List<GroupByColumn> columns = dimension.valueColumns();
    if (columns.isEmpty() || row.get(columns.getFirst().alias()) == null) {
      return null;
    }
    if (dimension.breaks() != null) {
      return dimension.breaks().toNameAndLabel(row.get(columns.getFirst().alias(), Integer.class));
    }
    String name =
        columns.stream()
            .map(column -> GroupBreaks.toText(row.get(column.alias())))
            .collect(joining(NamedGroups.KEY_SEPARATOR));
    Object label = dimension.label() == null ? null : row.get(dimension.label().alias());
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("name", name);
    result.put("label", label == null ? name : label);
    return result;
  }

  private static Object labelToJson(JSONB label) {
    try {
      return label == null ? null : MAPPER.readTree(label.data());
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot read a label of the grouped count", e);
    }
  }

  private static Object aggregateToJson(GroupBySelectedAggregate aggregate, Record row) {
    return switch (aggregate.function()) {
      case COUNT, SUM, AVG, MIN, MAX -> row.get(aggregate.shownAlias());
      case EXISTS -> row.get(aggregate.alias(), Long.class) > 0;
      case RANGE -> {
        long count = row.get(aggregate.shownAlias(), Long.class);
        yield aggregate.isShownRounded() ? rangeOfRoundedCount(count) : rangeOfExactCount(count);
      }
    };
  }

  private static Map<String, Long> rangeOfExactCount(long count) {
    long from = count - count % AGGREGATE_RANGE_STEPSIZE;
    return range(from, from + AGGREGATE_RANGE_STEPSIZE - 1);
  }

  /** Ends at the rounded count, because a range with other steps would narrow that count down. */
  private static Map<String, Long> rangeOfRoundedCount(long roundedCount) {
    return range(Math.max(0, roundedCount - AGGREGATE_RANGE_STEPSIZE + 1), roundedCount);
  }

  private static Map<String, Long> range(long from, long to) {
    Map<String, Long> result = new LinkedHashMap<>();
    result.put("from", from);
    result.put("to", to);
    return result;
  }
}
