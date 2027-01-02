package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.MODULE_ARRAY;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestGraphqlModules {

  private static final String SCHEMA_NAME = TestGraphqlModules.class.getSimpleName();
  private static final String COLUMNS_QUERY =
      "{_schema{tables{name,tableType,columns{name,columnType,allowedValues}}}}";
  private static final String SAMPLES_QUERY = "{Sample(orderby:{id:ASC}){id,volume}}";

  private static Database database;
  private static GraphqlExecutor graphql;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    SchemaMetadata model = new SchemaMetadata();
    TableMetadata blood = table("Blood", column("volume", INT)).setTableType(TableType.MODULE);
    blood.setInheritNames("Sample");
    model.create(
        table("Sample", column("id").setPkey(), column("kind", MODULE_ARRAY)),
        table("Biopsy", column("depth", INT)).setInheritNames("Sample"),
        blood);
    schema.migrate(model);
    schema
        .getTable("Sample")
        .insert(row("id", "s1", "kind", "Blood", "volume", 5), row("id", "s2"));
    graphql = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));
  }

  @Test
  void queriesReturnModuleColumnsOnRootAndSubclass() throws IOException {
    execute("mutation{insert(Biopsy:{id:\"b1\",kind:[\"Blood\"],volume:7}){message}}");

    JsonNode samples = execute("{Sample(orderby:{id:ASC}){id,volume}}").get("Sample");
    JsonNode biopsies = execute("{Biopsy{id,volume}}").get("Biopsy");
    JsonNode all = execute("{Sample{...SampleAllFields}}").get("Sample");

    assertEquals(7, samples.get(0).get("volume").asInt());
    assertEquals(5, samples.get(1).get("volume").asInt());
    assertFalse(samples.get(2).has("volume"), samples.toString());
    assertEquals(7, biopsies.get(0).get("volume").asInt());
    assertTrue(all.toString().contains("\"volume\":5"), all.toString());
    execute("mutation{delete(Biopsy:{id:\"b1\"}){message}}");
  }

  @Test
  void insertUpdateAndSaveWriteModuleColumns() throws IOException {
    assertFalse(execute(SAMPLES_QUERY).toString().contains("\"i1\""));

    execute("mutation{insert(Sample:{id:\"i1\",kind:[\"Blood\"],volume:1}){message}}");
    assertTrue(execute(SAMPLES_QUERY).toString().contains("\"i1\",\"volume\":1"));
    execute("mutation{update(Sample:{id:\"i1\",volume:2}){message}}");
    assertTrue(execute(SAMPLES_QUERY).toString().contains("\"i1\",\"volume\":2"));
    execute("mutation{save(Sample:{id:\"i1\",kind:[\"Blood\"],volume:3}){message}}");
    assertTrue(execute(SAMPLES_QUERY).toString().contains("\"i1\",\"volume\":3"));
    execute("mutation{delete(Sample:{id:\"i1\"}){message}}");
  }

  @Test
  void schemaChangeAddsAModuleAndSchemaQueryReturnsIt() throws IOException {
    assertFalse(execute(COLUMNS_QUERY).toString().contains("\"name\":\"Created\""));

    execute(
        """
        mutation{change(tables:[
          {name:"Created",columns:[
            {name:"id",key:1},
            {name:"parts",columnType:"MODULE_ARRAY",allowedValues:["Part"]}
          ]},
          {name:"Part",tableType:"MODULE",inheritNames:["Created"],columns:[{name:"size"}]}
        ]){message}}""");

    database.clearCache();
    graphql = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));
    String schema = execute(COLUMNS_QUERY).toString();
    assertTrue(schema.contains("\"name\":\"Part\",\"tableType\":\"MODULE\""), schema);
    assertTrue(
        schema.contains(
            "\"name\":\"parts\",\"columnType\":\"MODULE_ARRAY\",\"allowedValues\":[\"Part\"]"),
        schema);
    execute("mutation{insert(Created:{id:\"c1\",parts:[\"Part\"],size:\"big\"}){message}}");
    assertEquals("big", execute("{Created{size}}").get("Created").get(0).get("size").asText());
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"Specimen\",\"Slide\",\"Stain\"", "\"Slide\",\"Stain\",\"Specimen\""})
  void oneDropMutationDropsARootWithItsSubclassesAndModulesAndTheirRows(String tables)
      throws IOException {
    execute(
        """
        mutation{change(tables:[
          {name:"Specimen",columns:[{name:"id",key:1},{name:"stains",columnType:"MODULE_ARRAY"}]},
          {name:"Slide",inheritNames:["Specimen"]},
          {name:"Stain",tableType:"MODULE",inheritNames:["Specimen"],columns:[{name:"colour"}]}
        ]){message}}""");
    database.clearCache();
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.getTable("Slide").insert(row("id", "x1", "stains", "Stain", "colour", "red"));
    graphql = new GraphqlExecutor(schema);

    execute("mutation{drop(tables:[" + tables + "]){message}}");

    assertFalse(
        execute("{_schema{tables{name}}}").toString().contains("Specimen"), "root is dropped");
  }

  @Test
  void dropOfAnUnknownTableIsRefused() {
    MolgenisException refused =
        assertThrows(
            MolgenisException.class, () -> execute("mutation{drop(tables:[\"Nope\"]){message}}"));

    assertTrue(refused.getMessage().contains("Nope"), refused.getMessage());
  }

  private JsonNode execute(String query) throws IOException {
    String result = convertExecutionResultToJson(graphql.executeWithoutSession(query, Map.of()));
    JsonNode node = new ObjectMapper().readTree(result);
    if (node.get("errors") != null) {
      throw new AssertionError(node.get("errors").toString());
    }
    return node.get("data");
  }
}
