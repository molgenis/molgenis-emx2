package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.BinaryFileWrapper;
import org.molgenis.emx2.datamodels.DataModels;
import org.molgenis.emx2.io.MolgenisIO;
import org.molgenis.emx2.tasks.ScriptTask;
import org.molgenis.emx2.tasks.Task;
import org.molgenis.emx2.tasks.TaskServiceInDatabase;
import org.molgenis.emx2.tasks.TaskStatus;

@Tag("slow")
class OmopFromOmopTest extends ApiTestBase {

  private static final String SOURCE = OmopFromOmopTest.class.getSimpleName();
  private static final String TARGET = SOURCE + "_derived";
  private static final String DEMO = SOURCE + "_demo";
  private static final String SCRIPT = SOURCE + " from-omop";
  private static final Path FIXTURE = Path.of("../../tools/omop/tests/fixtures/source");
  private static final Path PACKAGE_ROOT = Path.of("../../tools/omop/src");
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static ScriptTask finished;
  private static String visitTableId;

  @BeforeAll
  static void loadFixtureAndRunTheJob() throws Exception {
    database.becomeAdmin();
    database.dropSchemaIfExists(SOURCE);
    database.dropSchemaIfExists(TARGET);
    database.dropSchemaIfExists(DEMO);
    Task demo = DataModels.Regular.OMOP_DEMO.getImportTask(database, DEMO, "from-omop demo", true);
    demo.run();
    assertEquals(TaskStatus.COMPLETED, demo.getStatus());
    Task profile =
        DataModels.Profile.OMOP_CDM_V5_4.getImportTask(database, SOURCE, "from-omop test", false);
    profile.run();
    assertEquals(TaskStatus.COMPLETED, profile.getStatus(), profile.getDescription());
    MolgenisIO.fromDirectory(FIXTURE, database.getSchema(SOURCE), false);
    database.createSchema(TARGET);
    login(ADMIN_USER, "admin");
    assertFalse(tableNames(TARGET).contains("person"));

    database
        .getSchema(SYSTEM_SCHEMA)
        .getTable("Scripts")
        .save(
            row(
                "name",
                SCRIPT,
                "type",
                "python",
                "script",
                "from omop.job import run\n\nrun(source=\"%s\", target=\"%s\")\n"
                    .formatted(SOURCE, TARGET),
                "dependencies",
                "requests>=2.31",
                "outputFileExtension",
                "csv",
                "extraFile",
                new BinaryFileWrapper("application/zip", "omop.zip", packageZip())));

    TaskServiceInDatabase taskService =
        new TaskServiceInDatabase(SYSTEM_SCHEMA, new URL("http://localhost:" + port));
    ScriptTask script = taskService.getScript(SCRIPT);
    String id = taskService.submit(script.submitUser(ADMIN_USER.value()));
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

  @Test
  void aPlainSelectOverEveryVisitColumnOfTheSyntheaDemoWorks() {
    JsonNode columns = visitColumns();
    List<String> selection = new ArrayList<>();
    for (JsonNode column : columns) {
      String type = column.get("columnType").asText();
      String id = column.get("id").asText();
      if (id.startsWith("mg_")) {
        continue;
      }
      if (type.equals("ONTOLOGY") || type.equals("ONTOLOGY_ARRAY")) {
        selection.add(id + "{name}");
      } else if (!List.of("HEADING", "REFBACK", "REF", "REF_ARRAY").contains(type)) {
        selection.add(id);
      }
    }
    assertTrue(selection.size() > 50, "visit columns: " + selection.size());

    JsonNode result =
        query(DEMO, "{" + visitTableId + "(limit:5){" + String.join(" ", selection) + "}}");
    assertFalse(result.has("errors"), result.toString());
    assertEquals(5, result.at("/data/" + visitTableId).size());
  }

  @Test
  void anAggregateOverMoreThan50VisitColumnsCountsEveryVisitAndMaxesEveryNumericColumn() {
    List<String> numeric = new ArrayList<>();
    for (JsonNode column : visitColumns()) {
      String type = column.get("columnType").asText();
      if (type.equals("DECIMAL") || type.equals("INT")) {
        numeric.add(column.get("id").asText());
      }
    }
    assertTrue(numeric.size() > 50, "numeric visit columns: " + numeric.size());

    JsonNode result =
        query(DEMO, "{" + visitTableId + "_agg{count max{" + String.join(" ", numeric) + "}}}");
    assertFalse(result.has("errors"), result.toString());
    JsonNode aggregate = result.at("/data/" + visitTableId + "_agg");
    assertEquals(1791, aggregate.get("count").asInt());
    for (String column : numeric) {
      assertTrue(aggregate.at("/max/" + column).isNumber(), column + ": " + aggregate);
    }
  }

  private static JsonNode visitColumns() {
    JsonNode tables = query(DEMO, "{_schema{tables{name id columns{id columnType}}}}");
    for (JsonNode table : tables.at("/data/_schema/tables")) {
      if (table.get("name").asText().equals("visit_occurrence")) {
        visitTableId = table.get("id").asText();
        return table.get("columns");
      }
    }
    throw new IllegalStateException(tables.toString());
  }

  private static List<Integer> personIds(String filter) {
    JsonNode result =
        query(TARGET, "{Person(filter:{" + filter + "},orderby:{person_id:ASC}){person_id}}");
    assertNotNull(result.at("/data/Person"), result.toString());
    List<Integer> ids = new ArrayList<>();
    result.at("/data/Person").forEach(person -> ids.add(person.get("person_id").asInt()));
    return ids;
  }

  private static List<String> tableNames(String schema) throws IOException {
    List<String> names = new ArrayList<>();
    query(schema, "{_schema{tables{name}}}")
        .at("/data/_schema/tables")
        .forEach(table -> names.add(table.get("name").asText()));
    return names;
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

  private static byte[] packageZip() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes);
        Stream<Path> files = Files.walk(PACKAGE_ROOT)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".py")).toList()) {
        zip.putNextEntry(new ZipEntry(PACKAGE_ROOT.relativize(file).toString()));
        zip.write(Files.readAllBytes(file));
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }
}
