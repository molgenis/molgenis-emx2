package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.datamodels.DataModels;
import org.molgenis.emx2.tasks.Task;
import org.molgenis.emx2.tasks.TaskStatus;

@Tag("slow")
class OmopScriptsSpaceTest extends ApiTestBase {

  private static final String SOURCE = OmopScriptsSpaceTest.class.getSimpleName() + " source";
  private static final String TARGET = OmopScriptsSpaceTest.class.getSimpleName() + "_data";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static String taskId;
  private static String status;

  @BeforeAll
  static void createSourceWithDemoDataAndPostTheScriptLikeTheTasksApp() throws Exception {
    database.becomeAdmin();
    database.dropSchemaIfExists(TARGET);
    database.dropSchemaIfExists(SOURCE);
    Task profile =
        DataModels.Profile.OMOP_CDM_V5_4.getImportTask(database, SOURCE, "space test", true);
    profile.run();
    assertEquals(TaskStatus.COMPLETED, profile.getStatus(), profile.getDescription());
    login(ADMIN_USER, "admin");

    String reference =
        given()
            .sessionId(sessionId)
            .body("--source '" + SOURCE + "' --target " + TARGET)
            .post("/api/scripts/omop-to-userfriendly")
            .asString();
    taskId = MAPPER.readTree(reference).at("/id").asText();
    await()
        .atMost(Duration.ofMinutes(10))
        .pollInterval(Duration.ofSeconds(2))
        .until(
            () -> {
              status = task().at("/status").asText();
              return "COMPLETED".equals(status) || "ERROR".equals(status);
            });
  }

  @Test
  void aSourceNamedWithASpaceIsConvertedIntoTheTargetWithItsRows() throws Exception {
    assertEquals("COMPLETED", status, task().toString());
    String output = given().sessionId(sessionId).get("/api/tasks/" + taskId + "/output").asString();
    assertEquals(true, output.contains("kept,measurement,"), output);
    assertEquals(28, count("Person_agg"));
    assertEquals(1791, count("Visit_occurrence_agg"));
  }

  private static JsonNode task() throws Exception {
    return MAPPER.readTree(given().sessionId(sessionId).get("/api/tasks/" + taskId).asString());
  }

  private static int count(String field) throws Exception {
    String body =
        given()
            .sessionId(sessionId)
            .body(MAPPER.writeValueAsString(Map.of("query", "{" + field + "{count}}")))
            .post("/" + TARGET + "/api/graphql")
            .asString();
    return MAPPER.readTree(body).at("/data/" + field + "/count").asInt();
  }
}
