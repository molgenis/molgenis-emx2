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

  static Map<String, Object> fieldsToJson(Map<String, ? extends CubeSelected> fields, Record row) {
    Map<String, Object> result = new LinkedHashMap<>();
    fields.forEach((key, field) -> result.put(key, fieldToJson(field, row)));
    return result;
  }

  static String toJsonString(String cubeName, List<Map<String, Object>> jsonRows) {
    try {
      return MAPPER.writeValueAsString(Map.of(cubeName, jsonRows));
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot write the answer of the cube", e);
    }
  }

  private static Object fieldToJson(CubeSelected field, Record row) {
    return switch (field) {
      case CubeSelectedTable table ->
          hasLinkedRow(table, row) ? fieldsToJson(table.fields(), row) : null;
      case CubeSelectedDimension dimension -> dimensionToJson(dimension, row);
      case CubeSelectedLabel label -> labelToJson(row.get(label.column().alias(), JSONB.class));
      case CubeSelectedAggregate aggregate -> aggregateToJson(aggregate, row);
      case CubeSelectedColumnAggregate numbers ->
          fieldsToJson(numbers.aggregatesByJsonFieldName(), row);
      case CubeSelectedTotalOver totalOver ->
          totalOver.dimensions().isEmpty() ? null : totalOver.dimensions();
    };
  }

  private static boolean hasLinkedRow(CubeSelectedTable table, Record row) {
    return !table.hasDimensions() || row.get(columnOfLinkedRow(table).alias()) != null;
  }

  /** Null in a group without a linked row. */
  private static CubeColumn columnOfLinkedRow(CubeSelectedTable table) {
    return table.isList() || table.labelKey().isEmpty()
        ? table.linkedRowExistsColumn()
        : table.labelKey().getFirst();
  }

  private static Object dimensionToJson(CubeSelectedDimension dimension, Record row) {
    if (dimension.bins() == null) {
      return row.get(dimension.column().alias());
    }
    Integer binNumber = row.get(dimension.column().alias(), Integer.class);
    return binNumber == null ? null : dimension.bins().toRange(binNumber);
  }

  private static Object labelToJson(JSONB label) {
    try {
      return label == null ? null : MAPPER.readTree(label.data());
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot read a label of the cube", e);
    }
  }

  private static Object aggregateToJson(CubeSelectedAggregate aggregate, Record row) {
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
