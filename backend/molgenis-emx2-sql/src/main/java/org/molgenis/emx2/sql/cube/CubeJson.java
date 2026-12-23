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
import org.molgenis.emx2.sql.cube.SelectedField.SelectedAggregate;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedAggregateMap;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedDimension;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedLabel;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedTotalOver;

class CubeJson {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private CubeJson() {}

  static List<Object> values(SelectedTable base, List<Record> groups) {
    return groups.stream().map(group -> tableValue(base, group)).toList();
  }

  static String toJson(String field, List<Object> groups) {
    try {
      return MAPPER.writeValueAsString(Map.of(field, groups));
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot write the answer of the cube", e);
    }
  }

  private static Object value(SelectedField field, Record group) {
    return switch (field) {
      case SelectedTable table -> isPresent(table, group) ? tableValue(table, group) : null;
      case SelectedDimension dimension -> dimensionValue(dimension, group);
      case SelectedLabel label -> labelValue(group.get(label.column().alias(), JSONB.class));
      case SelectedAggregate aggregate -> aggregateValue(aggregate, group);
      case SelectedAggregateMap aggregateMap ->
          values(aggregateMap.aggregatesByJsonFieldName(), group);
      case SelectedTotalOver totalOver ->
          totalOver.dimensions().isEmpty() ? null : totalOver.dimensions();
    };
  }

  private static Object tableValue(SelectedTable table, Record group) {
    return values(table.fields(), group);
  }

  private static Map<String, Object> values(
      Map<String, ? extends SelectedField> fields, Record group) {
    Map<String, Object> result = new LinkedHashMap<>();
    fields.forEach((key, field) -> result.put(key, value(field, group)));
    return result;
  }

  private static boolean isPresent(SelectedTable table, Record group) {
    if (!table.hasDimensions()) {
      return true;
    }
    CubeColumn presence = table.presenceColumn();
    Object value = group.get(presence.alias());
    return presence.isHasRows() ? Boolean.TRUE.equals(value) : value != null;
  }

  private static Object dimensionValue(SelectedDimension dimension, Record group) {
    if (dimension.bins() == null) {
      return group.get(dimension.column().alias());
    }
    Integer binNumber = group.get(dimension.column().alias(), Integer.class);
    return binNumber == null ? null : dimension.bins().toRange(binNumber);
  }

  private static Object labelValue(JSONB label) {
    try {
      return label == null ? null : MAPPER.readTree(label.data());
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot read a label of the cube", e);
    }
  }

  private static Object aggregateValue(SelectedAggregate aggregate, Record group) {
    return switch (aggregate.function()) {
      case COUNT, SUM, AVG -> group.get(aggregate.shownAlias());
      case EXISTS -> group.get(aggregate.alias(), Long.class) > 0;
      case RANGE -> {
        long from = group.get(aggregate.alias(), Long.class);
        from -= from % AGGREGATE_RANGE_STEPSIZE;
        Map<String, Long> range = new LinkedHashMap<>();
        range.put("from", from);
        range.put("to", from + AGGREGATE_RANGE_STEPSIZE - 1);
        yield range;
      }
    };
  }
}
