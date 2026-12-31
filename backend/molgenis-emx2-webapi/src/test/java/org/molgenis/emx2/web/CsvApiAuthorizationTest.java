package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Constants.IS_CHANGELOG_ENABLED;
import static org.molgenis.emx2.Constants.MOLGENIS_ADMIN_PW;
import static org.molgenis.emx2.datamodels.DataModels.Profile.PET_STORE;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_PW_DEFAULT;
import static org.molgenis.emx2.sql.SqlDatabase.ANONYMOUS;
import static org.molgenis.emx2.web.Constants.ACCEPT_CSV;

import io.restassured.response.Response;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.utils.EnvironmentProperty;

/** Verifies role-based access control on {@link CsvApi}. */
@Tag("slow")
class CsvApiAuthorizationTest extends ApiTestBase {

  private static final String SCHEMA = "pet store csv auth";
  private static final String SCHEMA_WITHOUT_ANONYMOUS = SCHEMA + " without anonymous";
  private static final Username VIEWER = new Username("csvauth_viewer");
  private static final Username PET_READER = new Username("csvauth_pet_reader");
  private static final Username MANAGER = new Username("csvauth_manager");

  private static final String ADMIN_PASS =
      (String)
          EnvironmentProperty.getParameter(MOLGENIS_ADMIN_PW, ADMIN_PW_DEFAULT, ColumnType.STRING);

  @BeforeAll
  static void setup() {
    login(database.getAdminUserName(), ADMIN_PASS);
    database.dropSchemaIfExists(SCHEMA);
    PET_STORE.getImportTask(database, SCHEMA, "", true).run();
    Schema schema = database.getSchema(SCHEMA);
    schema.getMetadata().setSetting(IS_CHANGELOG_ENABLED, "true");

    database.setUserPassword(VIEWER, VIEWER.value());
    database.setUserPassword(MANAGER, MANAGER.value());
    schema.addMember(VIEWER, Privileges.VIEWER.toString());
    schema.addMember(MANAGER, Privileges.MANAGER.toString());
    schema.addMember(ANONYMOUS, Privileges.VIEWER.toString());

    database.dropSchemaIfExists(SCHEMA_WITHOUT_ANONYMOUS);
    PET_STORE.getImportTask(database, SCHEMA_WITHOUT_ANONYMOUS, "", true).run();
    Schema withoutAnonymous = database.getSchema(SCHEMA_WITHOUT_ANONYMOUS);
    withoutAnonymous.removeMember(ANONYMOUS);
    withoutAnonymous.addMember(VIEWER, Privileges.VIEWER.toString());
    database.setUserPassword(PET_READER, PET_READER.value());
    withoutAnonymous.createRole("PetReader");
    withoutAnonymous.grant("PetReader", new TablePermission("Pet").select(true));
    withoutAnonymous.addMember(PET_READER, "PetReader");
    withoutAnonymous.addMember(PET_READER, Privileges.COUNT.toString());
  }

  @AfterAll
  static void teardown() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA);
  }

  @Test
  void changelogAsAdmin_succeeds() {
    login(database.getAdminUserName(), ADMIN_PASS);
    assertEquals(200, getCsv("/" + SCHEMA + "/api/csv/changelog").getStatusCode());
  }

  @Test
  void changelogAsManager_succeeds() {
    login(MANAGER, MANAGER.value());
    assertEquals(200, getCsv("/" + SCHEMA + "/api/csv/changelog").getStatusCode());
  }

  @Test
  void changelogAsViewer_isRejected() {
    login(VIEWER, VIEWER.value());
    Response response = getCsv("/" + SCHEMA + "/api/csv/changelog");
    assertEquals(400, response.getStatusCode());
    assertTrue(
        response
            .body()
            .asString()
            .contains(
                "Schema '" + SCHEMA + "' unknown. Might you need to sign in or ask permission?"));
  }

  @Test
  void changelogAnonymous_isRejected() {
    Response response = given().accept(ACCEPT_CSV).when().get("/" + SCHEMA + "/api/csv/changelog");
    assertEquals(400, response.getStatusCode());
    assertTrue(
        response
            .body()
            .asString()
            .contains(
                "Schema '" + SCHEMA + "' unknown. Might you need to sign in or ask permission?"));
  }

  // --- /api/csv/members: handler does explicit canManage ---

  @Test
  void membersAsManager_succeeds() {
    login(MANAGER, MANAGER.value());
    assertEquals(200, getCsv("/" + SCHEMA + "/api/csv/members").getStatusCode());
  }

  @Test
  void membersAsViewer_isRejected() {
    login(VIEWER, VIEWER.value());
    Response response = getCsv("/" + SCHEMA + "/api/csv/members");
    assertEquals(400, response.getStatusCode());
    assertTrue(response.body().asString().contains("Unauthorized"));
  }

  // --- a link needs viewer on the table that it points to ---

  @Test
  void tableWithoutViewerOnALinkedTable_hasNoColumnForTheLink() {
    login(VIEWER, VIEWER.value());
    assertTrue(headerOfPets().contains("category"));

    login(PET_READER, PET_READER.value());
    assertTrue(headerOfPets().contains("name"));
    assertFalse(headerOfPets().contains("category"));
    String excel = "/" + SCHEMA_WITHOUT_ANONYMOUS + "/api/excel/Pet";
    assertEquals(200, given().sessionId(sessionId).when().get(excel).getStatusCode());
  }

  private static List<String> headerOfPets() {
    String csv = getCsv("/" + SCHEMA_WITHOUT_ANONYMOUS + "/api/csv/Pet").body().asString();
    return List.of(csv.lines().findFirst().orElseThrow().split(","));
  }

  private static Response getCsv(String path) {
    return given().sessionId(sessionId).accept(ACCEPT_CSV).when().get(path);
  }
}
