package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import io.restassured.http.Method;
import io.restassured.path.json.JsonPath;
import java.net.URI;
import java.net.URL;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.tasks.Task;

class TaskApiTest extends ApiTestBase {

  private static final Username TEST_USER = new Username("task_api_test_user");
  private static final String TEST_PASS = "helloworld";

  @BeforeAll
  static void addTestUser() {
    database.addUser(TEST_USER);
    database.setUserPassword(TEST_USER, TEST_PASS);
  }

  @AfterAll
  static void removeTestUser() {
    database.removeUser(TEST_USER);
  }

  private static Stream<Arguments> unauthorizedPaths() {
    return Stream.of(
        Arguments.of(Method.GET, "/api/tasks", "Unable to list tasks: can only be done by admin"),
        Arguments.of(
            Method.POST, "/api/tasks/clear", "Unable to clear tasks: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/api/tasks/scheduled",
            "Unable to view scheduled tasks: can only be done by admin"),
        Arguments.of(
            Method.GET, "/api/scripts/name", "Retrieve task failed: can only be done by admin"),
        Arguments.of(
            Method.POST, "/api/scripts/name", "Submit task failed: can only be done by admin"),
        Arguments.of(Method.GET, "/api/tasks/123", "Unable to get task: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/api/tasks/123/output",
            "Retrieve task output failed: can only be done by admin"),
        Arguments.of(
            Method.POST,
            "/api/tasks/123/cancel",
            "Unable to cancel task: can only be done by admin"),
        Arguments.of(
            Method.DELETE, "/api/tasks/123", "Unable to delete task: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/api/tasks/123/delete",
            "Unable to delete task: can only be done by admin"),
        Arguments.of(
            Method.GET, "/my-schema/api/tasks", "Unable to list tasks: can only be done by admin"),
        Arguments.of(
            Method.POST,
            "/my-schema/api/tasks/clear",
            "Unable to clear tasks: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/my-schema/api/tasks/123",
            "Unable to get task: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/my-schema/api/scripts/script-name",
            "Retrieve task failed: can only be done by admin"),
        Arguments.of(
            Method.POST,
            "/my-schema/api/scripts/script-name",
            "Submit task failed: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/my-schema/api/tasks/123/output",
            "Retrieve task output failed: can only be done by admin"),
        Arguments.of(
            Method.POST,
            "/my-schema/api/tasks/123/cancel",
            "Unable to cancel task: can only be done by admin"),
        Arguments.of(
            Method.DELETE,
            "/my-schema/my-app/api/tasks/123",
            "Unable to delete task: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/my-schema/my-app/api/tasks/123/delete",
            "Unable to delete task: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/my-schema/my-app/api/tasks",
            "Unable to list tasks: can only be done by admin"),
        Arguments.of(
            Method.POST,
            "/my-schema/my-app/api/tasks/clear",
            "Unable to clear tasks: can only be done by admin"),
        Arguments.of(
            Method.GET,
            "/my-schema/my-app/api/tasks/123",
            "Unable to get task: can only be done by admin"),
        Arguments.of(
            Method.POST,
            "/my-schema/my-app/api/tasks/123/cancel",
            "Unable to cancel task: can only be done by admin"));
  }

  @ParameterizedTest
  @MethodSource("unauthorizedPaths")
  void givenSession_whenNonAdmin_thenUnauthorized(
      Method method, String path, String expectedMessage) {
    login(TEST_USER, "helloworld");
    String message =
        given()
            .sessionId(sessionId)
            .request(method, path)
            .then()
            .statusCode(400)
            .extract()
            .asString();
    assertTrue(
        message.contains(expectedMessage),
        "Unexpected message: " + message + ", for path: " + path);
  }

  @ParameterizedTest
  @MethodSource("unauthorizedPaths")
  void givenNoSession_thenUnauthorized(Method method, String path, String expectedMessage) {
    String message = given().request(method, path).then().statusCode(400).extract().asString();
    assertTrue(
        message.contains(expectedMessage),
        "Unexpected message: " + message + ", for path: " + path);
  }

  @ParameterizedTest
  @MethodSource("cancelPaths")
  void givenAdmin_whenCancelUnknownTask_thenNotFound(String path) {
    login(ADMIN_USER, "admin");

    String message =
        given().sessionId(sessionId).post(path).then().statusCode(400).extract().asString();
    assertTrue(
        message.contains("Task with id '123' not found"),
        "Unexpected message: " + message + ", for path: " + path);
  }

  @Test
  void givenNonAdmin_whenCancelUnknownTask_thenNotAllowed() {
    login(TEST_USER, TEST_PASS);

    String message =
        given()
            .sessionId(sessionId)
            .post("/api/tasks/123/cancel")
            .then()
            .statusCode(400)
            .extract()
            .asString();
    assertTrue(
        message.contains("Unable to cancel task: can only be done by admin"),
        "Unexpected message: " + message + ", for path: " + "/api/tasks/123/cancel");
  }

  @Test
  void givenAdmin_whenCancelTask_thenReturnTaskId() {
    login(ADMIN_USER, "admin");
    String taskId = TaskApi.taskService.submit(new Task());
    String cancelMsg =
        given()
            .sessionId(sessionId)
            .post("/api/tasks/" + taskId + "/cancel")
            .then()
            .statusCode(200)
            .extract()
            .asString();
    Assertions.assertEquals("cancelled task " + taskId, cancelMsg);
  }

  @Test
  void givenScriptPostedThroughApi_thenScriptSeesHostUrlAtSubmitTime() throws Exception {
    URL originalHostUrl = MolgenisWebservice.hostUrl;
    MolgenisWebservice.hostUrl = URI.create("http://host-set-after-start.test:4321").toURL();
    try {
      assertScriptSeesUrl("URL_SEEN=http://host-set-after-start.test:4321");
    } finally {
      MolgenisWebservice.hostUrl = originalHostUrl;
    }
  }

  private static void assertScriptSeesUrl(String expected) throws InterruptedException {
    String scriptName = "TaskApiTest_prints_url";
    database.becomeAdmin();
    database
        .getSchema(SYSTEM_SCHEMA)
        .getTable("Scripts")
        .save(
            Row.row(
                "name",
                scriptName,
                "type",
                "python",
                "script",
                "import os\nprint('URL_SEEN=' + os.environ.get('MOLGENIS_URL', 'MISSING'))\n"));
    login(ADMIN_USER, "admin");

    String taskId =
        given()
            .sessionId(sessionId)
            .body("")
            .post("/api/scripts/" + scriptName)
            .then()
            .statusCode(200)
            .extract()
            .path("id");

    String task = "";
    for (int attempt = 0; attempt < 60; attempt++) {
      task = given().sessionId(sessionId).get("/api/tasks/" + taskId).asString();
      String status = JsonPath.from(task).getString("status");
      if ("COMPLETED".equals(status) || "ERROR".equals(status)) {
        break;
      }
      Thread.sleep(500);
    }
    assertTrue(task.contains(expected), task);
  }

  private static Stream<Arguments> cancelPaths() {
    return Stream.of(
        Arguments.of("/api/tasks/123/cancel"),
        Arguments.of("/my-schema/api/tasks/123/cancel"),
        Arguments.of("/my-schema/my-app/api/tasks/123/cancel"));
  }
}
