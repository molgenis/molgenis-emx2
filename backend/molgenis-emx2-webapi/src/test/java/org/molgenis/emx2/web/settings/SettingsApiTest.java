package org.molgenis.emx2.web.settings;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.molgenis.emx2.Constants.ADMIN_USER;
import static org.molgenis.emx2.Constants.ANONYMOUS_USER;

import io.restassured.specification.RequestSpecification;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.web.ApiTestBase;

class SettingsApiTest extends ApiTestBase {

  private static final String SCHEMA_NAME = SettingsApiTest.class.getSimpleName();
  private static final String SCHEMA_NAME_OWN = SCHEMA_NAME + "_own";
  private static final String SCHEMA_NAME_PRIVATE = SCHEMA_NAME + "_private";
  private static final String SETTINGS = "/" + SCHEMA_NAME + "/api/settings";
  private static final String OWN_SETTINGS = "/" + SCHEMA_NAME_OWN + "/api/settings";
  private static final String OWN_DEFINITION =
      """
      columns:
        - heading: contact
          label: Contact
        - name: helpdesk email
          label: Helpdesk email
          description: Shown to visitors who need help.
          type: email
        - name: max rows
          type: int
          defaultValue: 10
        - name: show help
          type: bool
        - name: language
          type: enum
          values: [en, nl]
          required: true
      """;

  @BeforeAll
  static void createSchemas() {
    database.becomeAdmin();
    for (String name : List.of(SCHEMA_NAME, SCHEMA_NAME_OWN)) {
      database.dropCreateSchema(name).addMember(ANONYMOUS_USER, Privileges.VIEWER.toString());
    }
    database.dropCreateSchema(SCHEMA_NAME_PRIVATE);
  }

  @BeforeEach
  void asAdmin() {
    login(ADMIN_USER, ADMIN_USER.value());
  }

  @Test
  void aSaveReachesAVisitorWhoAlreadyReadTheSettings() {
    given().get(SETTINGS + "/json").then().statusCode(200);

    manager().body("theme: umcg").put(SETTINGS + "/yaml").then().statusCode(200);

    given().get(SETTINGS + "/json").then().statusCode(200).body("theme", equalTo("umcg"));
  }

  @Test
  void aVisitorCannotSave() {
    given().body("theme: dark").put(SETTINGS + "/yaml").then().statusCode(400);
  }

  @Test
  void aVisitorOfAPrivateSchemaIsAskedToSignIn() {
    given()
        .get("/" + SCHEMA_NAME_PRIVATE + "/api/settings/definition")
        .then()
        .statusCode(404)
        .body(
            "errors[0].message",
            equalTo(
                "Schema '"
                    + SCHEMA_NAME_PRIVATE
                    + "' unknown. Might you need to sign in or ask permission?"));
  }

  @Test
  void anOwnSettingReachesTheFormAndTheSuggestions() {
    manager().body(OWN_DEFINITION).put(OWN_SETTINGS + "/definition/custom").then().statusCode(200);

    given()
        .get(OWN_SETTINGS + "/definition")
        .then()
        .statusCode(200)
        .rootPath("tables.find { it.name == 'Custom' }.columns")
        .body("id", contains("contact", "helpdeskEmail", "maxRows", "showHelp", "language"))
        .body("find { it.id == 'helpdeskEmail' }.label", equalTo("Helpdesk email"))
        .body(
            "find { it.id == 'helpdeskEmail' }.description",
            equalTo("Shown to visitors who need help."))
        .body("find { it.id == 'helpdeskEmail' }.heading", equalTo("contact"))
        .body("find { it.id == 'maxRows' }.defaultValue", equalTo("10"))
        .body("find { it.id == 'language' }.required", equalTo(true))
        .body("find { it.id == 'language' }.allowedValues", contains("en", "nl"));

    given()
        .get(OWN_SETTINGS + "/jsonschema")
        .then()
        .statusCode(200)
        .rootPath("'$defs'.Custom")
        .body("properties.'helpdesk email'.format", equalTo("email"))
        .body(
            "properties.'helpdesk email'.description", equalTo("Shown to visitors who need help."))
        .body("properties.'max rows'.type", equalTo("integer"))
        .body("properties.'max rows'.default", equalTo(10))
        .body("properties.'show help'.type", equalTo("boolean"))
        .body("properties.language.enum", contains("en", "nl"))
        .body("required", contains("language"));
  }

  @Test
  void aSubmenuHasTheSameDefinitionAsTheMenu() {
    given()
        .get(SETTINGS + "/definition")
        .then()
        .body("tables[0].columns.find { it.id == 'menu' }.refTableId", equalTo("MenuItems"))
        .body("tables[1].columns.find { it.id == 'submenu' }.refTableId", equalTo("MenuItems"));
    given()
        .get(SETTINGS + "/jsonschema")
        .then()
        .body("properties.menu.items.'$ref'", equalTo("#/$defs/MenuItems"))
        .body("'$defs'.MenuItems.properties.submenu.items.'$ref'", equalTo("#/$defs/MenuItems"));
  }

  @Test
  void whatTheFormSavesReadsBackAsYaml() {
    manager().body(OWN_DEFINITION).put(OWN_SETTINGS + "/definition/custom").then().statusCode(200);

    manager()
        .body("{\"custom\":{\"maxRows\":\"many\",\"showHelp\":\"yes\",\"language\":\"fr\"}}")
        .put(OWN_SETTINGS + "/json")
        .then()
        .statusCode(400)
        .body("errors.path", contains("custom.maxRows", "custom.showHelp", "custom.language"));
    manager()
        .body("{\"custom\":{\"maxRows\":5,\"showHelp\":true,\"language\":\"nl\"}}")
        .put(OWN_SETTINGS + "/json")
        .then()
        .statusCode(200);

    given()
        .get(OWN_SETTINGS + "/yaml")
        .then()
        .body(equalTo("custom:\n  max rows: 5\n  show help: true\n  language: nl\n"));
  }

  private static RequestSpecification manager() {
    return given().sessionId(sessionId);
  }
}
