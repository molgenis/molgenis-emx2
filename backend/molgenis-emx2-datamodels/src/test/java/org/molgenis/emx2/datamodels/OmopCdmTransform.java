package org.molgenis.emx2.datamodels;

import static org.molgenis.emx2.Row.row;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.io.readers.CsvTableWriter;

final class OmopCdmTransform {

  static final String TABLE_LEVEL = "/omop/OMOP_CDMv5.4_Table_Level.csv";
  static final String FIELD_LEVEL = "/omop/OMOP_CDMv5.4_Field_Level.csv";
  static final String PROFILE = "OMOP";
  static final String ID = "id";

  static final List<String> HEADER =
      List.of(
          "tableName",
          "tableExtends",
          "tableType",
          "columnName",
          "columnType",
          "key",
          "required",
          "refSchema",
          "refTable",
          "refLink",
          "refBack",
          "refLabel",
          "defaultValue",
          "validation",
          "visible",
          "computed",
          "semantics",
          "profiles",
          "label",
          "description",
          "formLabel");

  static final Map<String, List<String>> NATURAL_KEYS =
      Map.of(
          "death", List.of("person_id"),
          "concept_relationship", List.of("concept_id_1", "concept_id_2", "relationship_id"),
          "concept_ancestor", List.of("ancestor_concept_id", "descendant_concept_id"),
          "concept_synonym", List.of("concept_id", "concept_synonym_name", "language_concept_id"),
          "drug_strength", List.of("drug_concept_id", "ingredient_concept_id"),
          "source_to_concept_map",
              List.of("source_vocabulary_id", "target_concept_id", "source_code", "valid_end_date"),
          "cohort",
              List.of("cohort_definition_id", "subject_id", "cohort_start_date", "cohort_end_date"),
          "cohort_definition", List.of("cohort_definition_id"));

  private static final Pattern VARCHAR = Pattern.compile("varchar\\((\\d+)\\)");

  private OmopCdmTransform() {}

  static String transform() throws IOException {
    List<Row> tables = read(TABLE_LEVEL);
    List<Row> fields = read(FIELD_LEVEL);
    Set<String> tablesWithKey = new HashSet<>();
    for (Row field : fields) {
      if (isYes(field, "isPrimaryKey")) {
        tablesWithKey.add(field.getString("cdmTableName"));
      }
    }
    requireNaturalKeyColumns(fields);
    List<Row> out = new ArrayList<>();
    for (Row table : tables) {
      String name = table.getString("cdmTableName");
      out.add(
          row(
              "tableName", name,
              "profiles", PROFILE,
              "description", text(table, "tableDescription")));
      if (!tablesWithKey.contains(name) && !NATURAL_KEYS.containsKey(name)) {
        out.add(
            row(
                "tableName",
                name,
                "columnName",
                ID,
                "columnType",
                ColumnType.AUTO_ID.name().toLowerCase(),
                "key",
                1,
                "required",
                "TRUE",
                "computed",
                "${mg_autoid}",
                "profiles",
                PROFILE));
      }
      for (Row field : fields) {
        if (name.equals(field.getString("cdmTableName"))) {
          out.add(columnRow(field));
        }
      }
    }
    StringWriter writer = new StringWriter();
    CsvTableWriter.write(out, HEADER, writer, ',');
    return writer.toString();
  }

  private static void requireNaturalKeyColumns(List<Row> fields) {
    Set<String> present = new HashSet<>();
    for (Row field : fields) {
      present.add(field.getString("cdmTableName") + "." + columnName(field));
    }
    NATURAL_KEYS.forEach(
        (table, columns) -> {
          for (String column : columns) {
            if (!present.contains(table + "." + column)) {
              throw new MolgenisException(
                  "natural key column not in the OMOP field csv: " + table + "." + column);
            }
          }
        });
  }

  static List<Row> read(String resource) throws IOException {
    try (Reader reader =
        new InputStreamReader(
            OmopCdmTransform.class.getResourceAsStream(resource), Charset.forName("x-MacRoman"))) {
      List<Row> rows = new ArrayList<>();
      CsvTableReader.read(reader).forEach(rows::add);
      return rows;
    }
  }

  static Row columnRow(Row field) {
    Row column =
        row(
            "tableName", field.getString("cdmTableName"),
            "columnName", columnName(field),
            "columnType", emx2Type(field).name().toLowerCase(),
            "profiles", PROFILE,
            "description", description(field));
    if (emx2Type(field) == ColumnType.REF) {
      column.set("refTable", refTable(field));
    }
    if (isKey(field)) {
      column.set("key", 1);
    }
    if (isYes(field, "isRequired")) {
      column.set("required", "TRUE");
    }
    return column;
  }

  static String columnName(Row field) {
    return field.getString("cdmFieldName").replace("\"", "").toLowerCase();
  }

  static ColumnType emx2Type(Row field) {
    return isYes(field, "isForeignKey") ? ColumnType.REF : columnType(field);
  }

  static String refTable(Row field) {
    return field.getString("fkTableName").toLowerCase();
  }

  static ColumnType columnType(Row field) {
    String type = field.getString("cdmDatatype");
    String lower = type.toLowerCase();
    if (VARCHAR.matcher(lower).matches()) {
      return ColumnType.STRING;
    }
    return switch (lower) {
      case "integer" -> ColumnType.INT;
      case "float" -> ColumnType.DECIMAL;
      case "varchar(max)" -> ColumnType.TEXT;
      case "date" -> ColumnType.DATE;
      case "datetime" -> ColumnType.DATETIME;
      default ->
          throw new MolgenisException(
              "OMOP data type not mapped: table "
                  + field.getString("cdmTableName")
                  + ", field "
                  + field.getString("cdmFieldName")
                  + ", type "
                  + type);
    };
  }

  static String description(Row field) {
    List<String> parts = new ArrayList<>();
    for (String key : List.of("userGuidance", "etlConventions")) {
      String value = text(field, key);
      if (value != null) {
        parts.add(value);
      }
    }
    return parts.isEmpty() ? null : String.join("\n\n", parts);
  }

  static String text(Row row, String key) {
    String value = row.getString(key);
    if (value == null) {
      return null;
    }
    value = value.replace("\r\n", "\n").replace('\r', '\n').strip();
    return value.isEmpty() || value.equals("NA") ? null : value;
  }

  static boolean isKey(Row field) {
    return isYes(field, "isPrimaryKey")
        || NATURAL_KEYS
            .getOrDefault(field.getString("cdmTableName"), List.of())
            .contains(columnName(field));
  }

  static boolean isYes(Row row, String key) {
    return "Yes".equals(row.getString(key));
  }
}
