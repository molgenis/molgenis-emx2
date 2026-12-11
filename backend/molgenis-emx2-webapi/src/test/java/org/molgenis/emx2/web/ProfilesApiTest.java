package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

import io.javalin.Javalin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ProfilesApiTest {

  private static Javalin app;

  @BeforeAll
  static void startServer() {
    app = Javalin.create();
    ProfilesApi.create(app);
    app.start(0);
  }

  @AfterAll
  static void stopServer() {
    app.stop();
  }

  @Test
  void listsProfilesFromSharedModels() {
    given()
        .port(app.port())
        .when()
        .get("/api/profiles")
        .then()
        .statusCode(200)
        .body(containsString("Samples"));
  }
}
