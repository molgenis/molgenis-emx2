package org.molgenis.emx2.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Constants.ADMIN_USER;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.tasks.TaskStatus.COMPLETED;
import static org.molgenis.emx2.tasks.TaskStatus.ERROR;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.datamodels.DataModels;
import org.molgenis.emx2.tasks.ScriptTask;
import org.molgenis.emx2.tasks.Task;
import org.molgenis.emx2.tasks.TaskServiceInDatabase;

@Tag("slow")
class InterceptConvertJobTest extends ApiTestBase {

  private static final String SCHEMA_NAME = InterceptConvertJobTest.class.getSimpleName();
  private static final String STAGING = SCHEMA_NAME + "_staging";
  private static final String TARGET = SCHEMA_NAME + "_target";
  private static final String TARGET_CONFLICT = SCHEMA_NAME + "_conflict";
  private static final String CATALOGUE = SCHEMA_NAME + "_catalogue";
  private static final String TARGET_ROW = "INTERCEPT convert";
  private static final String CATALOGUE_ROW = "INTERCEPT catalogue convert";
  private static final Set<String> ASSIGNMENT_COLUMNS =
      Set.of(
          "participant",
          "country",
          "status",
          "availability date",
          "due date",
          "entered by",
          "start date",
          "end date",
          "current group");
  private static final Duration RUN_TIMEOUT = Duration.ofMinutes(10);

  private static TaskServiceInDatabase taskService;

  @BeforeAll
  static void loadSchemas() {
    database.becomeAdmin();
    for (String name : List.of(STAGING, TARGET, TARGET_CONFLICT, CATALOGUE)) {
      database.dropSchemaIfExists(name);
    }
    taskService = new TaskServiceInDatabase(SYSTEM_SCHEMA, () -> MolgenisWebservice.hostUrl);
    DataModels.Profile.INTERCEPT_STAGING
        .getImportTask(database, STAGING, "INTERCEPT staging", true)
        .run();
    database.createSchema(TARGET_CONFLICT);
    DataModels.Profile.DATA_CATALOGUE
        .getImportTask(database, CATALOGUE, "INTERCEPT catalogue", false)
        .run();
  }

  @ParameterizedTest
  @ValueSource(strings = {TARGET_ROW, CATALOGUE_ROW})
  void creatingTheStagingSchemaInstallsTheRowWithTheConverterZip(String name) throws IOException {
    List<Row> rows =
        database
            .getSchema(SYSTEM_SCHEMA)
            .query("Scripts")
            .select(s("name"), s("parameters"), s("extraFile", s("contents")))
            .where(f("name", Operator.EQUALS, name))
            .retrieveRows();
    assertEquals(1, rows.size());
    assertTrue(rows.get(0).getString("parameters").startsWith("--source "));
    List<String> entries = new ArrayList<>();
    try (ZipInputStream in =
        new ZipInputStream(new ByteArrayInputStream(rows.get(0).getBinary("extraFile_contents")))) {
      for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
        entries.add(entry.getName());
      }
    }
    assertTrue(entries.contains("intercept/job.py"), entries.toString());
  }

  @Test
  void rerunningTheTargetRowLeavesTheTargetUnchanged() throws Exception {
    assertNull(database.getSchema(TARGET));
    assertEquals(COMPLETED, runTarget(TARGET).getStatus());
    assertEveryAssignmentSampleAndAnswerArrived(TARGET);
    Map<String, String> afterFirst = snapshot(TARGET);

    assertEquals(COMPLETED, runTarget(TARGET).getStatus());
    assertEquals(afterFirst, snapshot(TARGET));
  }

  @Test
  void rerunningTheCatalogueRowLeavesTheCatalogueUnchanged() throws Exception {
    assertEquals(COMPLETED, runCatalogue().getStatus());
    Map<String, String> afterFirst = snapshot(CATALOGUE);

    assertEquals(COMPLETED, runCatalogue().getStatus());
    assertEquals(afterFirst, snapshot(CATALOGUE));
  }

  @Test
  void aConflictingUploadEndsInErrorAndLeavesTheTargetUnchanged() throws Exception {
    assertEquals(COMPLETED, runTarget(TARGET_CONFLICT).getStatus());
    Table answers = database.getSchema(TARGET_CONFLICT).getTable("Q_DEMO_PROBAND");
    answers
        .getMetadata()
        .alterColumn(
            "start date", answers.getMetadata().getColumn("start date").setType(ColumnType.STRING));
    answers.update(row("participant", "XA_P_S006", "start date", "not a date"));
    Map<String, String> before = snapshot(TARGET_CONFLICT);

    assertEquals(ERROR, runTarget(TARGET_CONFLICT).getStatus());
    assertEquals(before, snapshot(TARGET_CONFLICT));
  }

  private static Task runTarget(String target) throws InterruptedException {
    return run(TARGET_ROW, "--source " + STAGING + " --target " + target);
  }

  private static Task runCatalogue() throws InterruptedException {
    return run(CATALOGUE_ROW, "--source " + STAGING + " --catalogue " + CATALOGUE + "  # a note");
  }

  private static Task run(String scriptName, String parameters) throws InterruptedException {
    ScriptTask script = taskService.getScript(scriptName);
    script.parameters(parameters).submitUser(ADMIN_USER.value());
    Task task = taskService.getTask(taskService.submit(script));
    long deadline = System.nanoTime() + RUN_TIMEOUT.toNanos();
    while (task.getStatus() != COMPLETED && task.getStatus() != ERROR) {
      if (System.nanoTime() > deadline) {
        throw new IllegalStateException("script " + scriptName + " did not end");
      }
      Thread.sleep(500);
    }
    if (task.getStatus() == ERROR) {
      System.out.println(task);
    }
    return task;
  }

  private static void assertEveryAssignmentSampleAndAnswerArrived(String target) {
    Schema staging = database.getSchema(STAGING);
    Schema schema = database.getSchema(target);
    List<String> questionnaires =
        schema.getTableNames().stream().filter(name -> name.startsWith("Q_")).toList();
    assertFalse(questionnaires.isEmpty());
    int assignments = 0;
    for (String name : questionnaires) {
      List<Row> rows = schema.getTable(name).retrieveRows();
      assignments += rows.size();
      long answers =
          rows.stream()
              .flatMap(row -> row.getValueMap().entrySet().stream())
              .filter(cell -> !cell.getKey().startsWith("mg_"))
              .filter(cell -> !ASSIGNMENT_COLUMNS.contains(cell.getKey()))
              .filter(cell -> cell.getValue() != null && !cell.getValue().toString().isEmpty())
              .count();
      assertTrue(answers > 0, name + " holds no answers");
    }
    assertEquals(staging.getTable("questionnaire_assignment").retrieveRows().size(), assignments);
    assertEquals(
        staging.getTable("sample").retrieveRows().size(),
        schema.getTable("Samples").retrieveRows().size());
  }

  private static Map<String, String> snapshot(String schemaName) throws NoSuchAlgorithmException {
    Schema schema = database.getSchema(schemaName);
    Map<String, String> snapshot = new TreeMap<>();
    for (String tableName : schema.getTableNames()) {
      List<String> rows =
          schema.getTable(tableName).retrieveRows().stream()
              .map(InterceptConvertJobTest::nonSystemValues)
              .sorted()
              .toList();
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      rows.forEach(r -> digest.update(r.getBytes(StandardCharsets.UTF_8)));
      snapshot.put(tableName, rows.size() + ":" + HexFormat.of().formatHex(digest.digest()));
    }
    return snapshot;
  }

  private static String nonSystemValues(Row row) {
    Map<String, Object> values = new TreeMap<>();
    row.getValueMap()
        .forEach(
            (key, value) -> {
              if (!key.startsWith("mg_")) {
                values.put(key, Arrays.deepToString(new Object[] {value}));
              }
            });
    return values.toString();
  }
}
