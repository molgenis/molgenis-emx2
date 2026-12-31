package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Privileges.VIEWER;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;
import static org.molgenis.emx2.sql.SqlDatabase.ANONYMOUS;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import org.molgenis.emx2.tasks.TaskServiceInMemory;

class TestGraphqlAdminFields {

  private static GraphqlExecutor graphql;
  private static Database database;
  private static GraphqlSessionHandlerInterface sessionManager;
  private static final String SCHEMA_NAME = TestGraphqlAdminFields.class.getSimpleName();
  private static final Username TEST_PERSOON = new Username("testPersoon");
  private static final String ANOTHER_SCHEMA_NAME =
      TestGraphqlAdminFields.class.getSimpleName() + "2";

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropCreateSchema(SCHEMA_NAME);
    database.dropCreateSchema(ANOTHER_SCHEMA_NAME);

    graphql = new GraphqlExecutor(database, new TaskServiceInMemory());

    sessionManager =
        new GraphqlSessionHandlerInterface() {
          private Username user;

          @Override
          public void createSession(Username username) {
            this.user = username;
          }

          @Override
          public void destroySession() {
            this.user = null;
          }

          @Override
          public Username getCurrentUser() {
            return user;
          }
        };
  }

  @Test
  void testUsers() {
    database.tx(
        tdb -> {
          tdb.becomeAdmin();
          tdb.dropCreateSchema(SCHEMA_NAME);

          try {
            JsonNode result = execute("{_admin{users{email} userCount}}");
            assertTrue(result.at("/_admin/userCount").intValue() > 0);
            assertEquals(
                result.at("/_admin/userCount").intValue(), result.at("/_admin/users").size());
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
          // test that only admin can do this
          tdb.setActiveUser(ANONYMOUS);
          graphql = new GraphqlExecutor(tdb, new TaskServiceInMemory());

          try {
            assertNull(execute("{_admin{userCount}}").textValue());
          } catch (Exception e) {
            assertTrue(e.getMessage().contains("FieldUndefined"));
          }
          tdb.becomeAdmin();
        });
  }

  @Test
  void testGetUsersWithNullEmail() {
    database.tx(
        tdb -> {
          tdb.becomeAdmin();
          Schema schema = tdb.dropCreateSchema(SCHEMA_NAME);
          schema.addMember(new Username("testUser"), VIEWER.toString());

          try {
            JsonNode result = execute("{_admin{users(email: null){email} userCount}}");
            assertTrue(result.at("/_admin/userCount").intValue() > 0);
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  @Test
  void shouldListCustomRolesWhenASchemaIsDroppedAfterItsNameWasRead() throws IOException {
    String droppedSchemaName = SCHEMA_NAME + "_dropped";
    Database other = new SqlDatabase(false);
    other.becomeAdmin();
    other.dropCreateSchema(droppedSchemaName);
    database.clearCache();
    assertTrue(database.getSchemaNames().contains(droppedSchemaName));
    other.dropSchema(droppedSchemaName);

    graphql = new GraphqlExecutor(database, new TaskServiceInMemory());

    assertTrue(execute("{_admin{customRoles{schemaId role}}}").has("_admin"));
  }

  @Test
  void shouldListCustomRolesPerSchemaForAdmin() {
    database.tx(
        tdb -> {
          tdb.becomeAdmin();
          Schema schema = tdb.dropCreateSchema(SCHEMA_NAME);
          schema.create(
              table("Patient").add(column("id").setPkey()).add(column("name")),
              table("Doctor").add(column("id").setPkey()).add(column("name")));
          String patientViewer = "PatientViewer";
          schema.createRole(patientViewer);
          schema.grant(patientViewer, new TablePermission("Patient").select(true).rowLevel(false));
          tdb.addUser(TEST_PERSOON);
          tdb.setEnabledUser(TEST_PERSOON, true);
          tdb.getSchema(SCHEMA_NAME).addMember(TEST_PERSOON, patientViewer);

          graphql = new GraphqlExecutor(tdb, new TaskServiceInMemory());

          try {
            JsonNode customRoles =
                execute(
                        "{_admin{customRoles{schemaId role users permissions{table select insert update delete isRowLevel}}}}")
                    .at("/_admin/customRoles");

            List<JsonNode> testCustomRoles = new ArrayList<>();
            for (JsonNode entry : customRoles) {
              if (SCHEMA_NAME.equals(entry.get("schemaId").asText())) {
                testCustomRoles.add(entry);
              }
            }
            assertEquals(1, testCustomRoles.size());

            JsonNode customRole = testCustomRoles.get(0);
            assertEquals(patientViewer, customRole.get("role").asText());
            JsonNode permission = customRole.at("/permissions/0");
            assertEquals("Patient", permission.get("table").asText());
            assertTrue(permission.get("select").asBoolean());
            assertFalse(permission.path("insert").asBoolean());
            assertFalse(permission.path("isRowLevel").asBoolean());
            String user = customRole.at("/users/0").asText();
            assertEquals(TEST_PERSOON.value(), user);

          } catch (IOException e) {
            throw new RuntimeException(e);
          }

          tdb.removeUser(TEST_PERSOON);
          tdb.setActiveUser(ANONYMOUS);
          graphql = new GraphqlExecutor(tdb, new TaskServiceInMemory());
          MolgenisException exception =
              assertThrows(
                  MolgenisException.class, () -> execute("{_admin{customRoles{schemaId}}}"));
          assertTrue(exception.getMessage().contains("FieldUndefined"));
          tdb.becomeAdmin();
        });
  }

  @Test
  void shouldDropCustomRoleOfSchema() {
    database.tx(
        tdb -> {
          tdb.becomeAdmin();
          Schema schema = tdb.dropCreateSchema(SCHEMA_NAME);
          schema.create(table("Patient").add(column("id").setPkey()).add(column("name")));
          schema.createRole("PatientViewer");
          graphql = new GraphqlExecutor(tdb, new TaskServiceInMemory());

          try {
            String message =
                execute(
                        "mutation{drop(roles:[{schemaId:\""
                            + SCHEMA_NAME
                            + "\",roles:\"PatientViewer\"}]){message}}")
                    .at("/drop/message")
                    .asText();
            assertEquals(
                "Dropped role 'PatientViewer' from schema '" + SCHEMA_NAME + "'.", message);
          } catch (IOException e) {
            throw new RuntimeException(e);
          }

          assertTrue(
              tdb.getSchema(SCHEMA_NAME).getRoleInfos().stream()
                  .noneMatch(role -> "PatientViewer".equals(role.name())));
        });
  }

  @Test
  void testSetUserAdmin() throws JsonProcessingException {
    database.becomeAdmin();
    graphql = new GraphqlExecutor(database, new TaskServiceInMemory());

    // create and sign in user testAdmin
    executeDb("mutation{signup(email:\"testAdmin\",password:\"test123456\"){message}}");
    executeDb("mutation{signin(email:\"testAdmin\",password:\"test123456\"){message}}");

    // give testAdmin user admin privileges
    executeDb(
        """
      mutation {
        updateUser(updateUser:  {
           email: "testAdmin",
           admin: true
        }) {
          message
        }
      }

      """);

    executeDb("mutation{signout{message}}");
    executeDb("mutation{signin(email:\"testAdmin\",password:\"test123456\"){message}}");
    database.setActiveUser(new Username("testAdmin"));

    // Do an admin only query
    String lastUpdateResult =
        executeDb(
            """
      query {
        _lastUpdate {
          operation
          stamp
          userId
          tableName
          schemaName
        }
      }
      """);
    assertTrue(lastUpdateResult.contains("lastUpdate"));
  }

  private String executeDb(String query) throws JsonProcessingException {
    return convertExecutionResultToJson(graphql.execute(query, null, sessionManager));
  }

  @Test
  void shouldOnlyListTasksAsAdmin() throws JsonProcessingException {
    String query =
        """
        {
          _tasks {
            id
          }
        }
        """;

    database.becomeAdmin();
    graphql = new GraphqlExecutor(database, new TaskServiceInMemory());
    database.setActiveUser(ANONYMOUS);
    MolgenisException exception = assertThrows(MolgenisException.class, () -> executeDb(query));
    assertTrue(
        exception.getMessage().contains("Listing all tasks is only allowed for admin users"));

    database.becomeAdmin();
    assertTrue(executeDb(query).contains("\"_tasks\" : [ ]"));
  }

  @Test
  void testUpdateUser() {
    database.tx(
        testDatabase -> {
          testDatabase.becomeAdmin();
          graphql = new GraphqlExecutor(testDatabase, new TaskServiceInMemory());

          try {
            // setup
            testDatabase.addUser(TEST_PERSOON);
            testDatabase.setEnabledUser(TEST_PERSOON, true);
            testDatabase.getSchema(SCHEMA_NAME).addMember(TEST_PERSOON, "Owner");
            testDatabase.getSchema(ANOTHER_SCHEMA_NAME).addMember(TEST_PERSOON, "Viewer");

            // test
            String query =
                "mutation updateUser($updateUser:InputUpdateUser) {updateUser(updateUser:$updateUser){status, message}}";
            Map<String, Object> variables = createUpdateUserVar();
            String queryResult =
                convertExecutionResultToJson(graphql.executeWithoutSession(query, variables));
            JsonNode node = new ObjectMapper().readTree(queryResult);
            if (node.get("errors") != null) {
              throw new MolgenisException(node.get("errors").get(0).get("message").asText());
            }

            // assert results
            User user = testDatabase.getUser(TEST_PERSOON);
            assertEquals(new Username("testPersoon"), user.getUsername());
            assertFalse(user.getEnabled());

            List<Member> members = testDatabase.getSchema(SCHEMA_NAME).getMembers();
            assertTrue(members.isEmpty());

            Member anotherSchemaMember =
                testDatabase.getSchema(ANOTHER_SCHEMA_NAME).getMembers().stream().findFirst().get();
            assertEquals("Owner", anotherSchemaMember.getRole());
            assertEquals(TEST_PERSOON, anotherSchemaMember.getUsername());

            // clean up
            testDatabase.removeUser(TEST_PERSOON);
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  @Test
  void shouldRemoveUser() {
    database.tx(
        testDatabase -> {
          testDatabase.becomeAdmin();
          testDatabase.addUser(TEST_PERSOON);
          graphql = new GraphqlExecutor(testDatabase, new TaskServiceInMemory());

          try {
            String message =
                execute("mutation{removeUser(email:\"  testPersoon  \"){message}}")
                    .at("/removeUser/message")
                    .asText();
            assertEquals("User testPersoon removed", message);
          } catch (IOException e) {
            throw new RuntimeException(e);
          }

          assertFalse(testDatabase.hasUser(TEST_PERSOON));
        });
  }

  @Test
  void givenNoEmail_whenRemoveUser_thenFail() {
    database.tx(
        testDatabase -> {
          testDatabase.becomeAdmin();
          graphql = new GraphqlExecutor(testDatabase, new TaskServiceInMemory());

          try {
            JsonNode result = execute("mutation{removeUser{status message}}").at("/removeUser");
            assertEquals("FAILED", result.get("status").asText());
            assertEquals("No email provided", result.get("message").asText());
          } catch (IOException e) {
            throw new RuntimeException(e);
          }
        });
  }

  @Test
  void testUpdateUserCannotChangeOwnPassword() {
    database.tx(
        testDatabase -> {
          testDatabase.becomeAdmin();
          graphql = new GraphqlExecutor(testDatabase, new TaskServiceInMemory());
          Username activeUsername = testDatabase.getActiveUsername();
          String newPassword = "bypassAttempt123";

          try {
            String query =
                "mutation updateUser($updateUser:InputUpdateUser) {updateUser(updateUser:$updateUser){status, message}}";
            Map<String, Object> updateUser = new HashMap<>();
            updateUser.put("email", activeUsername.value());
            updateUser.put("password", newPassword);
            Map<String, Object> variables = new HashMap<>();
            variables.put("updateUser", updateUser);

            JsonNode node =
                new ObjectMapper()
                    .readTree(
                        convertExecutionResultToJson(
                            graphql.executeWithoutSession(query, variables)));
            assertEquals("FAILED", node.at("/data/updateUser/status").asText());
            assertTrue(node.at("/data/updateUser/message").asText().contains("changePassword"));
            assertFalse(testDatabase.checkUserPassword(activeUsername, newPassword));
          } catch (IOException e) {
            throw new RuntimeException(e);
          }
        });
  }

  @NotNull
  private static Map<String, Object> createUpdateUserVar() {
    Map<String, Object> variables = new HashMap<>();
    Map<String, Object> updateUser = new HashMap<>();
    updateUser.put("email", TEST_PERSOON.value());
    updateUser.put("password", "12345678");
    updateUser.put("enabled", "false");

    List<Map<String, String>> revokedRoles = new ArrayList<>();
    Map<String, String> revokedRole = new HashMap<>();
    revokedRole.put("schemaId", SCHEMA_NAME);
    revokedRole.put("role", "Owner");
    revokedRoles.add(revokedRole);
    updateUser.put("revokedRoles", revokedRoles);

    List<Map<String, String>> roles = new ArrayList<>();
    Map<String, String> role = new HashMap<>();
    role.put("schemaId", ANOTHER_SCHEMA_NAME);
    role.put("role", "Owner");
    roles.add(role);
    updateUser.put("roles", roles);

    variables.put("updateUser", updateUser);
    return variables;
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
