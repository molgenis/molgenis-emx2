package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.emptyString;

import io.javalin.Javalin;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests the RDF API routes on a web server without a database: only behaviour that is decided
 * before a route reads data belongs here.
 */
class RDFApiRoutingTest {

  private static final String ALLOWED_METHODS = "GET, HEAD, OPTIONS";
  private static Javalin app;

  @BeforeAll
  static void startServer() {
    app = Javalin.create();
    RDFApi.create(app);
    app.start(0);
  }

  @AfterAll
  static void stopServer() {
    app.stop();
  }

  static Stream<String> routes() {
    List<String> prefixes = List.of("", "/apps/some-app");
    List<String> apis = List.of("/api/rdf", "/api/ttl", "/api/jsonld");
    List<String> resources =
        List.of("", "/some-table", "/some-table/some-row", "/some-table/column/some-column");
    return prefixes.stream()
        .flatMap(
            prefix ->
                apis.stream()
                    .flatMap(
                        api ->
                            Stream.concat(
                                Stream.of(prefix + api),
                                resources.stream()
                                    .map(resource -> prefix + "/some-schema" + api + resource))));
  }

  @ParameterizedTest
  @MethodSource("routes")
  void optionsAnswersNoContentAndListsAllowedMethods(String path) {
    given()
        .port(app.port())
        .when()
        .options(path)
        .then()
        .statusCode(204)
        .header("Allow", ALLOWED_METHODS)
        .body(emptyString());
  }

  @ParameterizedTest
  @MethodSource("routes")
  void otherMethodsAnswerMethodNotAllowedAndListAllowedMethods(String path) {
    for (String method : List.of("POST", "PUT", "PATCH", "DELETE", "TRACE")) {
      given()
          .port(app.port())
          .when()
          .request(method, path)
          .then()
          .statusCode(405)
          .header("Allow", ALLOWED_METHODS);
    }
  }
}
