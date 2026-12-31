package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Username;

class CafeVariomeAuthTest extends ApiTestBase {

  private static final String SCHEMA_NAME = CafeVariomeAuthTest.class.getSimpleName();
  private static final Username KEYCLOAK_USER =
      new Username(SCHEMA_NAME.toLowerCase() + "@example.org");
  private static final String ACTIVE_TOKEN = "active-token";
  private static final String COUNT_QUERY = "{\"advanced\":{\"granularity\":\"count\"}}";
  private static HttpServer keycloak;

  @BeforeAll
  static void setUpSchemaAndKeycloak() throws IOException {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(table("Individuals", column("id").setPkey()));
    schema.getTable("Individuals").insert(new Row().setString("id", "i1"));
    if (!database.hasUser(KEYCLOAK_USER)) {
      database.addUser(KEYCLOAK_USER);
    }
    schema.addMember(KEYCLOAK_USER, Privileges.VIEWER.toString());

    keycloak = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    keycloak.createContext(
        "/introspect",
        exchange -> {
          String form =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          String body =
              form.contains("token=" + ACTIVE_TOKEN)
                  ? "{\"active\":true,\"email\":\"" + KEYCLOAK_USER.value() + "\"}"
                  : "{\"active\":false}";
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    keycloak.start();

    env.set(Constants.CV_CLIENT_SECRET, "test-secret");
    env.set(
        Constants.CV_INTROSPECT_URI,
        "http://localhost:" + keycloak.getAddress().getPort() + "/introspect");
  }

  @AfterAll
  static void stopKeycloak() {
    env.remove(Constants.CV_CLIENT_SECRET);
    env.remove(Constants.CV_INTROSPECT_URI);
    keycloak.stop(0);
  }

  @Test
  void activeKeycloakToken_queriesWithRolesOfKeycloakUser() {
    given()
        .header("Authorization", "Bearer " + ACTIVE_TOKEN)
        .body(COUNT_QUERY)
        .post("/" + SCHEMA_NAME + "/api/cafevariome/record")
        .then()
        .statusCode(200)
        .body("recordCount", equalTo(1));
  }

  @Test
  void inactiveKeycloakToken_isRejected() {
    given()
        .header("Authorization", "Bearer expired-token")
        .body(COUNT_QUERY)
        .post("/" + SCHEMA_NAME + "/api/cafevariome/record")
        .then()
        .statusCode(401);
  }

  @Test
  void missingKeycloakToken_isRejected() {
    given()
        .body(COUNT_QUERY)
        .post("/" + SCHEMA_NAME + "/api/cafevariome/record")
        .then()
        .statusCode(401);
  }
}
