package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.TestDatabaseFactory;

@Tag("slow")
class OmopCdmModelTest {

  private static final String SCHEMA = OmopCdmModelTest.class.getSimpleName();
  private static final Path COMMITTED = Path.of("../../data/_models/specific/omop_cdm.csv");
  private static final String REGENERATE =
      "regenerate omop_cdm.csv with: OMOP_CDM_REGENERATE=1 ./gradlew"
          + " :backend:molgenis-emx2-datamodels:test --tests '*OmopCdmModelTest' --offline";

  @BeforeAll
  static void regenerateOnRequest() throws IOException {
    if (System.getenv("OMOP_CDM_REGENERATE") != null) {
      Files.writeString(COMMITTED, OmopCdmTransform.transform());
    }
  }

  @Test
  void committedModelEqualsTransformOfPinnedCsvs() throws IOException {
    assertTrue(Files.exists(COMMITTED), COMMITTED + " is missing; " + REGENERATE);
    assertEquals(
        OmopCdmTransform.transform(),
        Files.readString(COMMITTED),
        "omop_cdm.csv differs; " + REGENERATE);
  }

  @Test
  void ohdsiDataTypesMapToEmx2TypesAndUnknownTypeStopsTheTransform() {
    Map<String, ColumnType> expected =
        Map.of(
            "integer", ColumnType.INT,
            "Integer", ColumnType.INT,
            "float", ColumnType.DECIMAL,
            "varchar(50)", ColumnType.STRING,
            "varchar(MAX)", ColumnType.TEXT,
            "date", ColumnType.DATE,
            "datetime", ColumnType.DATETIME);
    expected.forEach(
        (ohdsi, emx2) ->
            assertEquals(emx2, OmopCdmTransform.columnType(fieldOfType(ohdsi)), ohdsi));

    MolgenisException e =
        assertThrows(
            MolgenisException.class, () -> OmopCdmTransform.columnType(fieldOfType("bigint")));
    assertTrue(
        e.getMessage().contains("person")
            && e.getMessage().contains("person_id")
            && e.getMessage().contains("bigint"),
        e.getMessage());
  }

  private static List<String> keyColumns(Schema schema, String table) {
    return schema.getTable(table).getMetadata().getColumns().stream()
        .filter(c -> c.getKey() == 1)
        .map(Column::getName)
        .toList();
  }

  private static Row fieldOfType(String type) {
    return Row.row("cdmTableName", "person", "cdmFieldName", "person_id", "cdmDatatype", type);
  }

  @Test
  void schemaFromProfileHasEveryPinnedField() throws IOException {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA);
    DataModels.Profile.OMOP_CDM_V5_4.getImportTask(database, SCHEMA, "omop cdm test", false).run();
    Schema schema = database.getSchema(SCHEMA);

    Set<String> tablesWithOhdsiKey = new HashSet<>();

    for (Row field : OmopCdmTransform.read(OmopCdmTransform.FIELD_LEVEL)) {
      String tableName = field.getString("cdmTableName");
      String columnName = OmopCdmTransform.columnName(field);
      Column column = schema.getTable(tableName).getMetadata().getColumn(columnName);
      assertNotNull(column, tableName + "." + columnName + " is missing; " + REGENERATE);
      assertEquals(
          OmopCdmTransform.isYes(field, "isRequired"),
          column.isRequired(),
          tableName + "." + columnName);
      if (OmopCdmTransform.isYes(field, "isPrimaryKey")) {
        tablesWithOhdsiKey.add(tableName);
      }
    }

    assertEquals(
        List.of("person_id"), keyColumns(schema, "death"), "death must be keyed on person_id");
    assertEquals(
        Set.of("concept_id_1", "concept_id_2", "relationship_id"),
        Set.copyOf(keyColumns(schema, "concept_relationship")));
    assertEquals(3, keyColumns(schema, "concept_relationship").size());
    Set<String> tablesWithId = new HashSet<>();
    for (String name : schema.getTableNames()) {
      if (schema.getTable(name).getMetadata().getColumn(OmopCdmTransform.ID) != null) {
        tablesWithId.add(name);
      }
    }
    assertEquals(Set.of("cdm_source", "fact_relationship", "episode_event"), tablesWithId);

    int refColumns = 0;
    Set<String> tablesWithOwnKey = new HashSet<>();
    for (String name : schema.getTableNames()) {
      TableMetadata metadata = schema.getTable(name).getMetadata();
      for (Column column : metadata.getColumns()) {
        if (column.getColumnType() == ColumnType.REF) {
          refColumns++;
        }
      }
      if (!tablesWithOhdsiKey.contains(name) && metadata.getColumn(OmopCdmTransform.ID) == null) {
        tablesWithOwnKey.add(name);
      }
    }
    assertEquals(176, refColumns);
    assertEquals(8, tablesWithOwnKey.size(), tablesWithOwnKey.toString());

    TableMetadata concept = schema.getTable("concept").getMetadata();
    for (String column : List.of("domain_id", "vocabulary_id", "concept_class_id")) {
      assertEquals(ColumnType.REF, concept.getColumn(column).getColumnType(), column);
    }
    assertEquals("domain", concept.getColumn("domain_id").getRefTableName());
    assertEquals("vocabulary", concept.getColumn("vocabulary_id").getRefTableName());
    assertEquals("concept_class", concept.getColumn("concept_class_id").getRefTableName());
    Column relationshipId =
        schema.getTable("concept_relationship").getMetadata().getColumn("relationship_id");
    assertEquals(ColumnType.REF, relationshipId.getColumnType());
    assertEquals("relationship", relationshipId.getRefTableName());
    Column gender = schema.getTable("person").getMetadata().getColumn("gender_concept_id");
    assertEquals(ColumnType.REF, gender.getColumnType());
    assertEquals("concept", gender.getRefTableName());
  }
}
