package org.molgenis.emx2.web.settings;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.molgenis.emx2.Constants.ADMIN_USER;
import static org.molgenis.emx2.Constants.ANONYMOUS_USER;

import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.web.ApiTestBase;

class SettingsApiTest extends ApiTestBase {

  private static final String SCHEMA_NAME = SettingsApiTest.class.getSimpleName();
  private static final String SETTINGS = "/" + SCHEMA_NAME + "/api/settings";

  @BeforeAll
  static void createSchema() {
    database.becomeAdmin();
    database.dropCreateSchema(SCHEMA_NAME).addMember(ANONYMOUS_USER, Privileges.VIEWER.toString());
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

  private static RequestSpecification manager() {
    return given().sessionId(sessionId);
  }
}
