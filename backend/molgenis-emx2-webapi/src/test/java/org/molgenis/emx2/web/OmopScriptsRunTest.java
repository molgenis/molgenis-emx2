package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.datamodels.DataModels;
import org.molgenis.emx2.io.MolgenisIO;
import org.molgenis.emx2.tasks.ScriptTask;
import org.molgenis.emx2.tasks.Task;
import org.molgenis.emx2.tasks.TaskServiceInDatabase;
import org.molgenis.emx2.tasks.TaskStatus;

@Tag("slow")
class OmopScriptsRunTest extends ApiTestBase {

  private static final String SOURCE = OmopScriptsRunTest.class.getSimpleName();
  private static final String TARGET = SOURCE + "_derived";
  private static final String SCRIPT = "omop-to-userfriendly";
  private static final Path FIXTURE = Path.of("../../tools/omop/tests/fixtures/source");
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static ScriptTask finished;

  @BeforeAll
  static void loadFixtureAndRunTheInstalledScript() throws Exception {
    database.becomeAdmin();
    database.dropSchemaIfExists(SOURCE);
    database.dropSchemaIfExists(TARGET);
    Task profile =
        DataModels.Profile.OMOP_CDM_V5_4.getImportTask(
            database, SOURCE, "omop scripts test", false);
    profile.run();
    assertEquals(TaskStatus.COMPLETED, profile.getStatus(), profile.getDescription());
    MolgenisIO.fromDirectory(FIXTURE, database.getSchema(SOURCE), false);
    login(ADMIN_USER, "admin");

    TaskServiceInDatabase taskService =
        new TaskServiceInDatabase(SYSTEM_SCHEMA, new URL("http://localhost:" + port));
    ScriptTask script = taskService.getScript(SCRIPT);
    String id =
        taskService.submit(
            script
                .parameters("--source " + SOURCE + " --target " + TARGET)
                .submitUser(ADMIN_USER.value()));
    await()
        .atMost(Duration.ofMinutes(5))
        .pollInterval(Duration.ofSeconds(1))
        .until(
            () -> {
              TaskStatus status = taskService.getTask(id).getStatus();
              return status == TaskStatus.COMPLETED || status == TaskStatus.ERROR;
            });
    finished = (ScriptTask) taskService.getTask(id);
  }

  @Test
  void jobEndsCompletedWithItsReportAndTheFourOmopPrefixes() {
    assertEquals(TaskStatus.COMPLETED, finished.getStatus(), finished.toString());
    assertTrue(new String(finished.getOutput()).contains("kept,measurement,subtable,15"));

    JsonNode settings = query(TARGET, "{_settings(keys:[\"semantic_prefixes\"]){key value}}");
    String prefixes = settings.at("/data/_settings/0/value").asText();
    for (String prefix : List.of("athena,", "omopUnit,", "omopType,", "omopField,")) {
      assertTrue(prefixes.contains(prefix), prefix);
    }
  }

  @Test
  void personsFilterOnAConceptColumnThroughTheirVisits() {
    assertEquals(List.of(2), personIds("visits:{systolicBloodPressure:{between:[125,200]}}"));
    assertEquals(List.of(1), personIds("visits:{smoking:{name:{equals:\"Never smoker\"}}}"));
  }

  @Test
  void personsFilterOnAMultiselectThroughTheirVisits() {
    assertEquals(
        List.of(1, 2),
        personIds("visits:{conditions:{name:{equals:\"Type 2 diabetes mellitus\"}}}"));
  }

  @Test
  void aConceptRefReturnsTheFullConceptNameAsItsLabel() {
    JsonNode result =
        query(
            TARGET,
            "{Measurement(filter:{measurement_id:{equals:13}}){unit_concept_id{name label}}}");

    assertEquals("pound US", result.at("/data/Measurement/0/unit_concept_id/name").asText());
    assertEquals("pound (US)", result.at("/data/Measurement/0/unit_concept_id/label").asText());
  }

  private static List<Integer> personIds(String filter) {
    JsonNode result =
        query(TARGET, "{Person(filter:{" + filter + "},orderby:{person_id:ASC}){person_id}}");
    assertNotNull(result.at("/data/Person"), result.toString());
    List<Integer> ids = new ArrayList<>();
    result.at("/data/Person").forEach(person -> ids.add(person.get("person_id").asInt()));
    return ids;
  }

  private static JsonNode query(String schema, String graphql) {
    try {
      String body =
          given()
              .sessionId(sessionId)
              .body(MAPPER.writeValueAsString(Map.of("query", graphql)))
              .post("/" + schema + "/api/graphql")
              .asString();
      return MAPPER.readTree(body);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
