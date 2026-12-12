package org.molgenis.emx2.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.molgenis.emx2.Constants.ADMIN_USER;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.tasks.TaskStatus.COMPLETED;
import static org.molgenis.emx2.tasks.TaskStatus.ERROR;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.BinaryFileWrapper;
import org.molgenis.emx2.ColumnType;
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
  private static final Path SOURCE_DIR = Path.of("../../tools/intercept/src");
  private static final String PYCACHE = "__pycache__";
  private static final Duration RUN_TIMEOUT = Duration.ofMinutes(10);

  private static TaskServiceInDatabase taskService;

  @BeforeAll
  static void loadSchemasAndRows() throws IOException {
    database.becomeAdmin();
    for (String name : List.of(STAGING, TARGET, TARGET_CONFLICT, CATALOGUE)) {
      database.dropSchemaIfExists(name);
    }
    DataModels.Profile.INTERCEPT_STAGING
        .getImportTask(database, STAGING, "INTERCEPT staging", true)
        .run();
    database.createSchema(TARGET);
    database.createSchema(TARGET_CONFLICT);
    DataModels.Profile.INTERCEPT_CATALOGUE
        .getImportTask(database, CATALOGUE, "INTERCEPT catalogue", false)
        .run();

    taskService = new TaskServiceInDatabase(SYSTEM_SCHEMA, MolgenisWebservice.hostUrl);
    byte[] zip = zipOfSourceDirectory();
    addRow(zip, TARGET, "target=\"" + TARGET + "\"");
    addRow(zip, TARGET_CONFLICT, "target=\"" + TARGET_CONFLICT + "\"");
    addRow(zip, CATALOGUE, "catalogue=\"" + CATALOGUE + "\"");
  }

  @Test
  void rerunningTheTargetRowLeavesTheTargetUnchanged() throws Exception {
    assertEquals(COMPLETED, run(TARGET).getStatus());
    Map<String, String> afterFirst = snapshot(TARGET);
    assertFalse(afterFirst.isEmpty());

    assertEquals(COMPLETED, run(TARGET).getStatus());
    assertEquals(afterFirst, snapshot(TARGET));
  }

  @Test
  void rerunningTheCatalogueRowLeavesTheCatalogueUnchanged() throws Exception {
    assertEquals(COMPLETED, run(CATALOGUE).getStatus());
    Map<String, String> afterFirst = snapshot(CATALOGUE);

    assertEquals(COMPLETED, run(CATALOGUE).getStatus());
    assertEquals(afterFirst, snapshot(CATALOGUE));
  }

  @Test
  void aConflictingUploadEndsInErrorAndLeavesTheTargetUnchanged() throws Exception {
    assertEquals(COMPLETED, run(TARGET_CONFLICT).getStatus());
    Table answers = database.getSchema(TARGET_CONFLICT).getTable("Q_DEMO_PROBAND");
    answers
        .getMetadata()
        .alterColumn(
            "start date", answers.getMetadata().getColumn("start date").setType(ColumnType.STRING));
    answers.update(row("participant", "XA_P_S006", "start date", "not a date"));
    Map<String, String> before = snapshot(TARGET_CONFLICT);

    assertEquals(ERROR, run(TARGET_CONFLICT).getStatus());
    assertEquals(before, snapshot(TARGET_CONFLICT));
  }

  private static void addRow(byte[] zip, String name, String runArguments) {
    database
        .getSchema(SYSTEM_SCHEMA)
        .getTable("Scripts")
        .save(
            row(
                "name",
                name,
                "type",
                "python",
                "script",
                "from intercept.job import run\n\nrun(source=\"%s\", %s)\n"
                    .formatted(STAGING, runArguments),
                "dependencies",
                "requests>=2.31",
                "outputFileExtension",
                "csv",
                "extraFile",
                new BinaryFileWrapper("application/zip", "intercept.zip", zip)));
  }

  private static byte[] zipOfSourceDirectory() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes);
        Stream<Path> files = Files.walk(SOURCE_DIR)) {
      for (Path file :
          files
              .filter(Files::isRegularFile)
              .filter(path -> !path.toString().contains(PYCACHE))
              .toList()) {
        zip.putNextEntry(new ZipEntry(SOURCE_DIR.relativize(file).toString()));
        zip.write(Files.readAllBytes(file));
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  private static Task run(String scriptName) throws InterruptedException {
    ScriptTask script = taskService.getScript(scriptName);
    script.submitUser(ADMIN_USER.value());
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
