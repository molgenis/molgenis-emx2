package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.molgenis.emx2.*;

/**
 * Sample has subclass Biopsy. Modules: Blood and Dna (extends Blood), selected in column 'kind'.
 * Study refers to Sample.
 */
class TestModuleReads {
  private static final String SCHEMA_NAME = TestModuleReads.class.getSimpleName();
  private static final String SAMPLE = "Sample";
  private static final String BIOPSY = "Biopsy";
  private static final String BLOOD = "Blood";
  private static final String DNA = "Dna";
  private static final String LAB = "Lab";
  private static final String STUDY = "Study";

  private static Database database;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  private static Schema sampleSchema(ColumnType kindType) {
    database.dropSchemaIfExists(SCHEMA_NAME);
    Schema schema = database.createSchema(SCHEMA_NAME);
    SchemaMetadata model = new SchemaMetadata();
    model.create(
        table(LAB, column("name").setPkey()),
        table(SAMPLE, column("id").setPkey(), column("name"), column("kind", kindType)),
        table(BIOPSY, column("depth", INT)).setInheritNames(SAMPLE),
        module(
            BLOOD,
            SAMPLE,
            column("volume", INT),
            column("lab").setType(REF).setRefTable(LAB),
            column("report", FILE)),
        module(DNA, BLOOD, column("purity", INT).setRequired(true)),
        table(STUDY, column("code").setPkey(), column("sample").setType(REF).setRefTable(SAMPLE)));
    schema.migrate(model);
    schema.getTable(LAB).insert(row("name", "north"));
    schema
        .getTable(SAMPLE)
        .insert(
            row("id", "s1", "name", "one", "kind", DNA, "volume", 5, "lab", "north", "purity", 9),
            row("id", "s2", "name", "two"));
    schema.getTable(BIOPSY).insert(row("id", "b1", "kind", BLOOD, "volume", 7, "depth", 2));
    schema.getTable(STUDY).insert(row("code", "a", "sample", "s1"));
    return schema;
  }

  private static TableMetadata module(String name, String parent, Column... columns) {
    TableMetadata result = table(name, columns).setTableType(TableType.MODULE);
    result.setInheritNames(parent);
    return result;
  }

  private static Row byId(List<Row> rows, String id) {
    return rows.stream()
        .filter(r -> id.equals(r.getString("id")))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no row " + id));
  }

  private static JsonNode json(String json) {
    try {
      return new ObjectMapper().readTree(json);
    } catch (JsonProcessingException e) {
      throw new AssertionError(e);
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void rowQueryOnRootReturnsModuleColumnsByDefault(ColumnType type) {
    Schema schema = sampleSchema(type);

    List<Row> rows = schema.getTable(SAMPLE).retrieveRows();

    assertEquals(3, rows.size());
    assertEquals(5, byId(rows, "s1").getInteger("volume"));
    assertEquals(9, byId(rows, "s1").getInteger("purity"));
    assertEquals("north", byId(rows, "s1").getString("lab"));
    assertNull(byId(rows, "s2").getInteger("volume"));
    assertNull(byId(rows, "s2").getInteger("purity"));
    assertEquals(7, byId(rows, "b1").getInteger("volume"));
    assertNull(byId(rows, "b1").getInteger("purity"));
  }

  @Test
  void rowQueryReturnsNamedModuleColumns() {
    Schema schema = sampleSchema(MODULE);

    List<Row> rows =
        schema.getTable(SAMPLE).select(s("id"), s("purity"), s("lab", s("name"))).retrieveRows();

    assertEquals(3, rows.size());
    assertEquals(9, byId(rows, "s1").getInteger("purity"));
    assertEquals("north", byId(rows, "s1").getString("lab"));
    assertNull(byId(rows, "s2").getInteger("purity"));
  }

  @Test
  void rowQueryOnSubclassReturnsModuleColumns() {
    Schema schema = sampleSchema(MODULE);

    Row byDefault = byId(schema.getTable(BIOPSY).retrieveRows(), "b1");
    Row named = byId(schema.getTable(BIOPSY).select(s("id"), s("volume")).retrieveRows(), "b1");

    assertEquals(7, byDefault.getInteger("volume"));
    assertEquals(2, byDefault.getInteger("depth"));
    assertEquals(7, named.getInteger("volume"));
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void jsonQueryReturnsNamedModuleColumns(ColumnType type) {
    Schema schema = sampleSchema(type);

    JsonNode rows =
        json(schema
                .query(
                    SAMPLE,
                    s("id"),
                    s("volume"),
                    s("purity"),
                    s("lab", s("name")),
                    s("report", s("filename")))
                .orderBy("id")
                .retrieveJSON())
            .get(SAMPLE);

    assertEquals(7, rows.get(0).get("volume").asInt());
    assertEquals(5, rows.get(1).get("volume").asInt());
    assertEquals(9, rows.get(1).get("purity").asInt());
    assertEquals("north", rows.get(1).get("lab").get("name").asText());
    assertTrue(rows.get(2).get("volume").isNull());
    assertTrue(rows.get(2).get("lab").isNull());
  }

  @Test
  void jsonQueryReturnsModuleColumnsByDefaultOnRootAndSubclass() {
    Schema schema = sampleSchema(MODULE);

    JsonNode samples = json(schema.query(SAMPLE).orderBy("id").retrieveJSON()).get(SAMPLE);
    JsonNode biopsies = json(schema.query(BIOPSY).retrieveJSON()).get(BIOPSY);

    assertEquals(9, samples.get(1).get("purity").asInt());
    assertEquals("north", samples.get(1).get("lab").get("name").asText());
    assertEquals(7, biopsies.get(0).get("volume").asInt());
  }

  @Test
  void jsonQueryReturnsModuleColumnsOfAReferencedRow() {
    Schema schema = sampleSchema(MODULE);

    JsonNode studies =
        json(schema.query(STUDY, s("code"), s("sample", s("id"), s("purity"))).retrieveJSON())
            .get(STUDY);

    assertEquals(9, studies.get(0).get("sample").get("purity").asInt());
  }

  @Test
  void countsOnRootCountEachRowOnce() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema.getTable(SAMPLE).update(row("id", "s1", "kind", BLOOD + "," + DNA, "purity", 9));

    JsonNode aggregate =
        json(schema.query(SAMPLE + "_agg", s("count")).retrieveJSON()).get(SAMPLE + "_agg");

    assertEquals(3, aggregate.get("count").asInt());
    assertEquals(3, schema.getTable(SAMPLE).retrieveRows().size());
  }

  @Test
  void anUpdateOfOnlyAModuleValueStampsTheRow() {
    Schema schema = sampleSchema(MODULE);
    String before =
        byId(schema.getTable(SAMPLE).retrieveRows(), "s1").getString(Constants.MG_UPDATEDON);

    schema.getTable(SAMPLE).update(row("id", "s1", "volume", 6));

    Row after = byId(schema.getTable(SAMPLE).retrieveRows(), "s1");
    assertNotEquals(before, after.getString(Constants.MG_UPDATEDON));
    assertEquals(6, after.getInteger("volume"));
  }

  @Test
  void aDraftRowMayLeaveARequiredModuleColumnEmpty() {
    Schema schema = sampleSchema(MODULE);

    schema.getTable(SAMPLE).insert(row("id", "d1", "kind", DNA, "mg_draft", true));

    Row draft = byId(schema.getTable(SAMPLE).retrieveRows(), "d1");
    assertNull(draft.getInteger("purity"));
    assertTrue(draft.getBoolean("mg_draft"));
  }

  @Test
  void searchDoesNotLookInModuleColumns() {
    Schema schema = sampleSchema(MODULE);
    schema.getTable(SAMPLE).update(row("id", "s1", "lab", "north", "name", "one"));

    assertEquals(1, schema.getTable(SAMPLE).search("one").retrieveRows().size());
    assertEquals(0, schema.getTable(SAMPLE).search("north").retrieveRows().size());
  }

  @Test
  void aggregationInsideAColumnNameIsPartOfTheName() {
    Schema schema = sampleSchema(MODULE);
    schema.getTable(SAMPLE).getMetadata().add(column("lipid_aggregation"));
    schema.getTable(BLOOD).getMetadata().add(column("platelet_aggregation"));
    schema
        .getTable(SAMPLE)
        .update(row("id", "s1", "lipid_aggregation", "low", "platelet_aggregation", "high"));

    Row row =
        byId(
            schema
                .getTable(SAMPLE)
                .select(s("id"), s("lipid_aggregation"), s("platelet_aggregation"))
                .retrieveRows(),
            "s1");
    JsonNode tree =
        json(schema
                .query(SAMPLE, s("id"), s("lipid_aggregation"), s("platelet_aggregation"))
                .orderBy("id")
                .retrieveJSON())
            .get(SAMPLE);

    assertEquals("low", row.getString("lipid_aggregation"));
    assertEquals("high", row.getString("platelet_aggregation"));
    assertEquals("low", tree.get(1).get("lipid_aggregation").asText());
    assertEquals("high", tree.get(1).get("platelet_aggregation").asText());
  }
}
