package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.datamodels.DataModels.Profile.PET_STORE;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import org.molgenis.emx2.tasks.TaskServiceInMemory;

class TestGraphqlFacet {
  private static final String SCHEMA_NAME = TestGraphqlFacet.class.getSimpleName();
  private static GraphqlExecutor graphql;

  @BeforeAll
  static void beforeAll() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME);
    PET_STORE.getImportTask(database, SCHEMA_NAME, "", true).run();
    graphql = new GraphqlExecutor(database.getSchema(SCHEMA_NAME), new TaskServiceInMemory());
  }

  @Test
  void shouldPassPathFilterAndSearchForSeveralFacetsInOneRequest() throws IOException {
    JsonNode data =
        execute(
                """
                {
                  all: Pet_facet(path: ["tags"]) { name label definition parent count }
                  filtered: Pet_facet(path: ["tags"], filter: {name: {equals: "spike"}}) { name count }
                  searched: Pet_facet(path: ["tags"], search: "spike") { name count }
                  nested: Order_facet(path: ["pet.tags"], filter: {pet: {name: {equals: "spike"}}}) {
                    name parent count
                  }
                  pets: Order_facet(path: ["pet"], filter: {pet: {name: {equals: "spike"}}}) {
                    name label count
                  }
                  spike: Order_agg(filter: {pet: {name: {equals: "spike"}}}) { count }
                  red: Pet_agg(filter: {tags: {_match_any_including_children: ["red"]}}) { count }
                }
                """)
            .get("data");

    assertEquals(data.at("/red/count").asInt(), countOf(data.get("all"), "red"));
    assertEquals(1, countOf(data.get("filtered"), "red"));
    assertEquals(1, countOf(data.get("filtered"), "colors"));
    assertEquals(data.get("filtered"), data.get("searched"));
    assertEquals(1, countOf(data.get("nested"), "red"));
    assertEquals(data.at("/spike/count").asInt(), countOf(data.get("pets"), "spike"));
  }

  @Test
  void shouldExplainInvalidPaths() {
    assertTrue(errorFor("[\"unknown\"]").contains("Unknown facet path: unknown"));
    assertTrue(errorFor("[\"name.tags\"]").contains("Unknown facet path: name.tags"));
    assertTrue(errorFor("[\"tags\", \"tags\"]").contains("overlaps"));
    assertTrue(errorFor("[\"tags\", \"tags.parent\"]").contains("overlaps"));
    assertTrue(errorFor("[]").contains("at least one path"));
  }

  private static int countOf(JsonNode options, String name) {
    return options
        .valueStream()
        .filter(option -> name.equals(option.get("name").asText()))
        .findFirst()
        .orElseThrow()
        .get("count")
        .asInt();
  }

  private static String errorFor(String path) {
    String query = "{ Pet_facet(path: " + path + ") { name } }";
    return assertThrows(MolgenisException.class, () -> execute(query)).getMessage();
  }

  private static JsonNode execute(String query) throws IOException {
    return new ObjectMapper()
        .readTree(convertExecutionResultToJson(graphql.executeWithoutSession(query)));
  }
}
