package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionDeniedException;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.datamodels.test.CrossSchemaReferenceExample;
import org.molgenis.emx2.sql.TestDatabaseFactory;

public class TestGraphqlCrossSchemaRefs {

  private static final String schemaName1 = TestGraphqlCrossSchemaRefs.class.getSimpleName() + "1";
  private static final String schemaName2 = TestGraphqlCrossSchemaRefs.class.getSimpleName() + "2";

  private static GraphqlExecutor graphql;

  @BeforeAll
  public static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(schemaName2);
    database.dropSchemaIfExists(schemaName1);
    Schema schema1 = database.createSchema(schemaName1);
    Schema schema2 = database.createSchema(schemaName2);

    CrossSchemaReferenceExample.create(schema1, schema2);
    graphql = new GraphqlExecutor(schema2);
  }

  @Test
  public void test() throws IOException {
    assertEquals(
        "parent1", execute("{Child{name,parent{name}}}").at("/Child/0/parent/name").asText());

    assertEquals(
        "dog", execute("{PetLover{name,pets{species}}}").at("/PetLover/0/pets/1/species").asText());

    // checks for a reported bug that ChildInput were not created
    assertTrue(
        execute("mutation{save(Child:{name:\"test\"}){message}}")
            .at("/save/message")
            .asText()
            .contains("upserted"));
  }

  @Test
  void testThatSeemingSelfReferenceWorksFix4264() throws IOException {
    // test that seemingly self reference works
    // when table name in schema1 and schema2 have same name
    // test fix https://github.com/molgenis/molgenis-emx2/issues/4264
    execute("{Parent{name,parents{name,hobby}}}");
  }

  @Test
  void aLinkNeedsViewerInTheSchemaOfItsTable() throws IOException {
    Database database = TestDatabaseFactory.getTestDatabase();
    Username user = new Username(schemaName1 + "_count");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    database.getSchema(schemaName1).addMember(user, Privileges.COUNT.toString());
    database.getSchema(schemaName2).addMember(user, Privileges.VIEWER.toString());
    database.setActiveUser(user);
    GraphqlExecutor asUser = new GraphqlExecutor(database.getSchema(schemaName2));

    assertTrue(json(asUser, "{Child{name}}").contains("child1"));
    for (String query :
        List.of("{Child{parent{name}}}", "{Child{parent{hobby}}}", "{PetLover{pets{name}}}")) {
      MolgenisException refused =
          assertThrows(MolgenisException.class, () -> json(asUser, query), query);
      assertTrue(refused.getMessage().contains("FieldUndefined"), refused.getMessage());
    }
    String filter = "{Child(filter:{parent:{equals:[{name:\"parent1\"}]}}){name}}";
    assertThrows(PermissionDeniedException.class, () -> json(asUser, filter));
    for (Map.Entry<String, String> fragment :
        GraphqlTableFragmentGenerator.generate(database.getSchema(schemaName2)).entrySet()) {
      assertFalse(fragment.getValue().contains("hobby"), fragment.getValue());
    }
  }

  private static String json(GraphqlExecutor executor, String query) throws IOException {
    return convertExecutionResultToJson(executor.executeWithoutSession(query));
  }

  private JsonNode execute(String query) throws IOException {
    String result = convertExecutionResultToJson(graphql.executeWithoutSession(query));
    JsonNode node = new ObjectMapper().readTree(result);
    if (node.get("errors") != null) {
      throw new MolgenisException(node.get("errors").get(0).get("message").asText());
    }
    return new ObjectMapper().readTree(result).get("data");
  }
}
