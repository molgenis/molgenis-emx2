package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.sql.SqlQuery.AGGREGATE_RANGE_STEPSIZE;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.JSONB;
import org.jooq.Record;
import org.molgenis.emx2.MolgenisException;

class CubeJson {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private CubeJson() {}

  static Map<String, Object> groupToJson(CubeSelectedTable base, Record group) {
    return fieldsToJson(base.fields(), group);
  }

  static String toJson(String field, List<Map<String, Object>> jsonRows) {
    try {
      return MAPPER.writeValueAsString(Map.of(field, jsonRows));
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot write the answer of the cube", e);
    }
  }

  private static Object fieldToJson(CubeSelected field, Record group) {
    return switch (field) {
      case CubeSelectedTable table ->
          hasLinkedRow(table, group) ? fieldsToJson(table.fields(), group) : null;
      case CubeSelectedDimension dimension -> dimensionToJson(dimension, group);
      case CubeSelectedLabel label -> labelToJson(group.get(label.column().alias(), JSONB.class));
      case CubeSelectedAggregate aggregate -> aggregateToJson(aggregate, group);
      case CubeSelectedColumnAggregate numbers ->
          fieldsToJson(numbers.aggregatesByJsonFieldName(), group);
      case CubeSelectedTotalOver totalOver ->
          totalOver.dimensions().isEmpty() ? null : totalOver.dimensions();
    };
  }

  private static Map<String, Object> fieldsToJson(
      Map<String, ? extends CubeSelected> fields, Record group) {
    Map<String, Object> result = new LinkedHashMap<>();
    fields.forEach((key, field) -> result.put(key, fieldToJson(field, group)));
    return result;
  }

  private static boolean hasLinkedRow(CubeSelectedTable table, Record group) {
    return !table.hasDimensions() || group.get(columnOfLinkedRow(table).alias()) != null;
  }

  /** Null in a group without a linked row. */
  private static CubeColumn columnOfLinkedRow(CubeSelectedTable table) {
    return table.isList() || table.labelKey().isEmpty()
        ? table.linkedRowExistsColumn()
        : table.labelKey().getFirst();
  }

  private static Object dimensionToJson(CubeSelectedDimension dimension, Record group) {
    if (dimension.bins() == null) {
      return group.get(dimension.column().alias());
    }
    Integer binNumber = group.get(dimension.column().alias(), Integer.class);
    return binNumber == null ? null : dimension.bins().toRange(binNumber);
  }

  private static Object labelToJson(JSONB label) {
    try {
      return label == null ? null : MAPPER.readTree(label.data());
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot read a label of the cube", e);
    }
  }

  private static Object aggregateToJson(CubeSelectedAggregate aggregate, Record group) {
    return switch (aggregate.function()) {
      case COUNT, SUM, AVG, MIN, MAX -> group.get(aggregate.shownAlias());
      case EXISTS -> group.get(aggregate.alias(), Long.class) > 0;
      case RANGE -> {
        long count = group.get(aggregate.shownAlias(), Long.class);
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
