package org.molgenis.emx2.sql.cube;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.JSONB;
import org.jooq.Record;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.sql.cube.CubeField.Dimension;
import org.molgenis.emx2.sql.cube.CubeField.Label;
import org.molgenis.emx2.sql.cube.CubeField.Measure;
import org.molgenis.emx2.sql.cube.CubeField.MeasuredColumns;

/** Turns the result rows of a cube into nested JSON, in the order of the selection. */
class CubeJson {

  private static final int RANGE_STEP = 10;
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private CubeJson() {}

  static String toJson(String field, CubeTable root, List<Record> groups) {
    try {
      return MAPPER.writeValueAsString(
          Map.of(field, groups.stream().map(group -> tableValue(root, group)).toList()));
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot write the answer of the cube", e);
    }
  }

  private static Object value(CubeField field, Record group) {
    return switch (field) {
      case CubeTable table -> isPresent(table, group) ? tableValue(table, group) : null;
      case Dimension dimension -> group.get(dimension.name());
      case Label label -> labelValue(group.get(label.name(), JSONB.class));
      case Measure measure -> measureValue(measure, group);
      case MeasuredColumns measured -> values(measured.columns(), group);
    };
  }

  private static Object tableValue(CubeTable table, Record group) {
    return values(table.fields(), group);
  }

  private static Map<String, Object> values(Map<String, ? extends CubeField> fields, Record group) {
    Map<String, Object> result = new LinkedHashMap<>();
    fields.forEach((key, field) -> result.put(key, value(field, group)));
    return result;
  }

  /** A table without dimensions splits no groups, so it is always there, with a count of 0. */
  private static boolean isPresent(CubeTable table, Record group) {
    if (!table.hasDimensions()) {
      return true;
    }
    Dimension presence = table.presence();
    Object value = group.get(presence.name());
    return presence.kind() == Dimension.Kind.HAS ? Boolean.TRUE.equals(value) : value != null;
  }

  private static Object labelValue(JSONB label) {
    try {
      return label == null ? null : MAPPER.readTree(label.data());
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot read a label of the cube", e);
    }
  }

  private static Object measureValue(Measure measure, Record group) {
    return switch (measure.function()) {
      case COUNT, SUM, AVG -> group.get(measure.name());
      case EXISTS -> group.get(measure.name(), Long.class) > 0;
      case RANGE -> {
        long from = group.get(measure.name(), Long.class) / RANGE_STEP * RANGE_STEP;
        Map<String, Long> range = new LinkedHashMap<>();
        range.put("from", from);
        range.put("to", from + RANGE_STEP - 1);
        yield range;
      }
    };
  }
}
