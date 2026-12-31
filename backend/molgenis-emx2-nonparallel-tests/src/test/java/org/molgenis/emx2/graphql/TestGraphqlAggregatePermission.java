package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.molgenis.emx2.Privileges.AGGREGATOR;
import static org.molgenis.emx2.datamodels.DataModels.Profile.PET_STORE;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;
import static org.molgenis.emx2.sql.SqlDatabase.ANONYMOUS;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import org.molgenis.emx2.tasks.TaskService;
import org.molgenis.emx2.tasks.TaskServiceInMemory;

public class TestGraphqlAggregatePermission {

  private static final Username AGGREGATE_TEST_USER = new Username("AGGREGATE_TEST_USER");

  private static GraphqlExecutor grapql;
  private static final String schemaName = TestGraphqlAggregatePermission.class.getSimpleName();

  @BeforeAll
  public static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(schemaName);
    PET_STORE.getImportTask(database, schemaName, "", true).run();
    Schema schema = database.getSchema(schemaName);
    schema.removeMember(ANONYMOUS);
    schema.addMember(AGGREGATE_TEST_USER, AGGREGATOR.toString());
    database.setActiveUser(AGGREGATE_TEST_USER);
    TaskService taskService = new TaskServiceInMemory();
    grapql = new GraphqlExecutor(database.getSchema(schemaName), taskService);
  }

  @Test
  public void aggregateShouldNotHaveTableGraphql() {
    assertThrows(MolgenisException.class, () -> execute("{Pet{name}}"));
  }

  @Test
  public void aggregateShouldHaveOntologyGraphql() {
    assertDoesNotThrow(() -> execute("{Tag{name}}"));
  }

  @Test
  public void aggregateShouldHaveCountGraphql() {
    assertDoesNotThrow(() -> execute("{Pet_agg{count}}"));
  }

  @Test
  public void aggregateShouldNotHaveGroupByGraphql() {
    assertThrows(MolgenisException.class, () -> execute("{Pet_groupBy{count,tags{name}}}"));
    assertThrows(MolgenisException.class, () -> execute("{Pet_groupBy{sum{weight},tags{name}}}"));
  }

  @Test
  void aggregateShouldNotHaveFacetGraphql() {
    assertThrows(MolgenisException.class, () -> execute("{Pet_facet(path:[\"tags\"]){count}}"));
  }

  private JsonNode execute(String query) throws IOException {
    String result = convertExecutionResultToJson(grapql.executeWithoutSession(query));
    JsonNode node = new ObjectMapper().readTree(result);
    if (node.get("errors") != null) {
      throw new MolgenisException(node.get("errors").get(0).get("message").asText());
    }
    return new ObjectMapper().readTree(result).get("data");
  }
}
