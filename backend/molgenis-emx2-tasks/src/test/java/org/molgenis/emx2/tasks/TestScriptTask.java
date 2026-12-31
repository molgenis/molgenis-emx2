package org.molgenis.emx2.tasks;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Constants.ANONYMOUS_USER;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.tasks.ScriptType.BASH;
import static org.molgenis.emx2.tasks.ScriptType.PYTHON;
import static org.molgenis.emx2.tasks.TaskStatus.COMPLETED;
import static org.molgenis.emx2.tasks.TaskStatus.ERROR;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.io.ImportDirectoryTask;
import org.molgenis.emx2.sql.JWTgenerator;
import org.molgenis.emx2.sql.SqlDatabase;

@Tag("slow")
public class TestScriptTask {
  private static final URL LOCALHOST = localhostUrl();
  private static final Username SUBMIT_USER = new Username("TestScriptTaskUser");
  private static final Username FLAGGED_ADMIN = new Username("TestScriptTaskAdmin");

  @Tag("windowsFail")
  @Test
  public void testPython() {
    System.out.println("first");
    ScriptTask r1 =
        new ScriptTask("hello")
            .type(PYTHON)
            // example with some characters that need escaping
            .parameters("\"netherlands & world\"")
            .extraFile(new Row())
            .script(
"""
import time
import sys
# you can get parameters via sys.argv[1]
print('Hello, '+sys.argv[1]+'!')
time.sleep(1)
print('Halfway')
time.sleep(1)
print('Complete')
""");
    r1.run();
    if (ERROR.equals(r1.getStatus())) {
      System.out.println(r1);
      fail(r1.getSubTasks().stream().map(Task::getDescription).toList().toString());
    } else {
      assertEquals(COMPLETED, r1.getStatus());
    }

    // check for the arguments
    assertTrue(r1.toString().contains("world"));

    System.out.println("\nsecond");
    ScriptTask r2 =
        new ScriptTask("error")
            .type(PYTHON)
            .script(
"""
import sys
print('Error message', file=sys.stderr)
""");
    // System.out.println(r2);
    r2.run();
  }

  @Test
  public void testBashScript() {
    Task bashTask =
        new ScriptTask("bashTest")
            .type(BASH)
            .script(
"""
echo "hello world"
ls -la
echo "bey"
""");
    bashTask.run();
    assertEquals(COMPLETED, bashTask.getStatus());
  }

  @Test
  public void testPythonScript_shouldFail() throws MalformedURLException {
    Task task =
        new ScriptTask("error")
            .type(PYTHON)
            .script(
"""
import sys
failureVariable = fail
print('unreachable')
""")
            .setServerUrl(URI.create("http://localhost:8080/").toURL())
            .failureAddress("test@test.com");
    task.run();
    assertEquals(ERROR, task.getStatus());
  }

  @Test
  public void testPythonExtraFiles() throws MalformedURLException, InterruptedException {
    TaskServiceInDatabase taskService = new TaskServiceInDatabase(SYSTEM_SCHEMA, () -> LOCALHOST);

    SqlDatabase database = new SqlDatabase(true);
    database.becomeAdmin();
    Schema schema = database.getSchema(SYSTEM_SCHEMA);

    ClassLoader classLoader = getClass().getClassLoader();
    Path path =
        new File(Objects.requireNonNull(classLoader.getResource("TestScriptTask")).getFile())
            .toPath();
    ImportDirectoryTask importDirectoryTask = new ImportDirectoryTask(path, schema, false);
    importDirectoryTask.run();

    Task csvTask =
        taskService.getTask(
            taskService.submit(taskService.getScript("CSV attachment test").parameters("")));
    TaskStatus csvTaskStatus = csvTask.getStatus();
    while (csvTaskStatus != COMPLETED && csvTaskStatus != ERROR) {
      Thread.sleep(1000);
      csvTaskStatus = csvTask.getStatus();
    }
    Task zipTask =
        taskService.getTask(
            taskService.submit(taskService.getScript("ZIP attachment test").parameters("")));
    TaskStatus zipTaskStatus = zipTask.getStatus();
    while (zipTaskStatus != COMPLETED && zipTaskStatus != ERROR) {
      Thread.sleep(1000);
      zipTaskStatus = zipTask.getStatus();
    }
    assertEquals(COMPLETED, csvTaskStatus);
    assertEquals(COMPLETED, zipTaskStatus);
  }

  @Test
  public void testPythonExtraFiles_shouldFail() throws MalformedURLException, InterruptedException {
    TaskServiceInDatabase taskService = new TaskServiceInDatabase(SYSTEM_SCHEMA, () -> LOCALHOST);

    SqlDatabase database = new SqlDatabase(true);
    database.becomeAdmin();
    Schema schema = database.getSchema(SYSTEM_SCHEMA);

    ClassLoader classLoader = getClass().getClassLoader();
    Path path =
        new File(Objects.requireNonNull(classLoader.getResource("TestScriptTask")).getFile())
            .toPath();
    ImportDirectoryTask importDirectoryTask = new ImportDirectoryTask(path, schema, false);
    importDirectoryTask.run();

    Task venvTask =
        taskService.getTask(
            taskService.submit(taskService.getScript("Invalid filename test").parameters("")));
    TaskStatus venvTaskStatus = venvTask.getStatus();
    while (venvTaskStatus != COMPLETED && venvTaskStatus != ERROR) {
      Thread.sleep(1000);
      venvTaskStatus = venvTask.getStatus();
    }
    assertTrue(
        venvTask
            .getDescription()
            .contains(
                "Script failed: Invalid file name 'venv.zip'. Ensure the name of the extra file is not any of 'script.py', 'requirements.txt', or 'venv.zip'."));
  }

  @Test
  public void testWriteOutputFile_whenFailing() {
    ScriptTask scriptTask =
        new ScriptTask("error")
            .type(PYTHON)
            .script(
                """
                import os

                OUTPUT_FILE = os.environ.get("OUTPUT_FILE")

                with open(OUTPUT_FILE, 'w') as f:
                    f.write("Hello world")

                raise ValueError("Something happened.")
                """);
    scriptTask.run();
    assertEquals(ERROR, scriptTask.getStatus());
    assertEquals("Hello world", new String(scriptTask.getOutput()));
  }

  @Test
  void scriptSeesServerUrl() throws MalformedURLException {
    ScriptTask task =
        new ScriptTask("serverUrl")
            .type(BASH)
            .script("echo \"url=$MOLGENIS_URL\"")
            .setServerUrl(URI.create("http://localhost:8080/").toURL());
    task.run();
    assertEquals(COMPLETED, task.getStatus());
    assertTrue(task.toString().contains("url=http://localhost:8080/"));
  }

  @Test
  void tokenActsAsSubmitUser() throws InterruptedException {
    SqlDatabase database = new SqlDatabase(true);
    database.becomeAdmin();
    if (!database.hasUser(SUBMIT_USER)) {
      database.addUser(SUBMIT_USER);
    }
    Task task =
        runToEnd(
            new ScriptTask("token")
                .type(BASH)
                .script("echo \"token=$MOLGENIS_TOKEN\"")
                .submitUser(SUBMIT_USER.value()));
    assertEquals(COMPLETED, task.getStatus());
    String token =
        task.getSubTasks().stream()
            .map(Task::getDescription)
            .filter(line -> line.startsWith("token="))
            .findFirst()
            .orElseThrow()
            .substring("token=".length());
    assertEquals(SUBMIT_USER, JWTgenerator.getUserFromToken(database, token));
  }

  @Test
  void runWithoutUserGetsNoToken() throws InterruptedException {
    String failIfTokenSet = "if [ -n \"${MOLGENIS_TOKEN+x}\" ]; then exit 1; fi";
    assertEquals(
        COMPLETED,
        runToEnd(new ScriptTask("noUser").type(BASH).script(failIfTokenSet)).getStatus());
    assertEquals(
        COMPLETED,
        runToEnd(
                new ScriptTask("anonymous")
                    .type(BASH)
                    .script(failIfTokenSet)
                    .submitUser(ANONYMOUS_USER.value()))
            .getStatus());
  }

  @Test
  void runAsUnknownUserFailsBeforeStart() throws InterruptedException {
    Task task =
        runToEnd(
            new ScriptTask("unknownUser")
                .type(BASH)
                .script("echo started")
                .submitUser("TestScriptTaskUnknownUser"));
    assertEquals(ERROR, task.getStatus());
    assertFalse(task.toString().contains("Script started"));
  }

  @Test
  void cronRunChecksWhoNamedTheCronUser() throws InterruptedException {
    String schemaName = TestScriptTask.class.getSimpleName() + "_cron";
    SqlDatabase database = new SqlDatabase(true);
    database.becomeAdmin();
    database.dropCreateSchema(schemaName);
    TaskServiceInDatabase taskService = new TaskServiceInDatabase(schemaName, () -> null);
    for (Username user : List.of(SUBMIT_USER, FLAGGED_ADMIN)) {
      if (!database.hasUser(user)) {
        database.addUser(user);
      }
    }
    database.setAdminUser(FLAGGED_ADMIN, true);
    database.getSchema(schemaName).addMember(SUBMIT_USER, "Editor");
    database.setActiveUser(SUBMIT_USER);
    database
        .getSchema(schemaName)
        .getTable("Scripts")
        .insert(
            row(
                "name",
                "namesAdmin",
                "type",
                "bash",
                "script",
                "echo ran",
                "cronUser",
                "admin",
                "cron",
                "0/1 * * * * ?"),
            row(
                "name",
                "namesSelf",
                "type",
                "bash",
                "script",
                "echo ran",
                "cronUser",
                SUBMIT_USER.value()));
    database.setActiveUser(FLAGGED_ADMIN);
    database
        .getSchema(schemaName)
        .getTable("Scripts")
        .insert(
            row(
                "name",
                "adminNamesOther",
                "type",
                "bash",
                "script",
                "echo ran",
                "cronUser",
                SUBMIT_USER.value()));
    database.becomeAdmin();

    assertEquals(ERROR, firstScheduledRun(taskService, "namesAdmin"));
    assertEquals(
        COMPLETED,
        runToEnd(taskService, taskService.getScript("namesSelf").asCronRun()).getStatus());
    assertEquals(
        COMPLETED,
        runToEnd(taskService, taskService.getScript("adminNamesOther").asCronRun()).getStatus());
  }

  @Test
  void aScheduledRunGetsTheParametersOfItsRow() throws InterruptedException {
    TaskServiceInDatabase taskService =
        serviceWithPythonRow("_cronParameters", "--from row", "['--from row']");
    assertEquals(COMPLETED, firstScheduledRun(taskService, "checksArguments"));
  }

  @Test
  void aCronRunOfARowWithoutParametersGetsNoArgument() throws InterruptedException {
    TaskServiceInDatabase taskService = serviceWithPythonRow("_cronNoParameters", null, "[]");
    assertEquals(
        COMPLETED,
        runToEnd(taskService, taskService.getScript("checksArguments").asCronRun()).getStatus());
  }

  private static TaskServiceInDatabase serviceWithPythonRow(
      String suffix, String parameters, String expectedArguments) {
    String schemaName = TestScriptTask.class.getSimpleName() + suffix;
    SqlDatabase database = new SqlDatabase(true);
    database.becomeAdmin();
    database.dropCreateSchema(schemaName);
    TaskServiceInDatabase taskService = new TaskServiceInDatabase(schemaName, () -> null);
    database.clearCache();
    database
        .getSchema(schemaName)
        .getTable("Scripts")
        .insert(
            row(
                "name",
                "checksArguments",
                "type",
                "python",
                "script",
                "import sys\nsys.exit(0 if sys.argv[1:] == " + expectedArguments + " else 1)",
                "parameters",
                parameters,
                "cronUser",
                "admin",
                "cron",
                "0/1 * * * * ?"));
    return taskService;
  }

  private static TaskStatus firstScheduledRun(TaskServiceInDatabase taskService, String name)
      throws InterruptedException {
    TaskServiceScheduler scheduler = new TaskServiceScheduler(taskService);
    scheduler.schedule(taskService.getScript(name));
    try {
      long deadline = System.currentTimeMillis() + 30_000;
      while (System.currentTimeMillis() < deadline) {
        for (Row job : taskService.getJobTable().retrieveRows()) {
          String status = job.getString("status");
          if (COMPLETED.name().equals(status) || ERROR.name().equals(status)) {
            return TaskStatus.valueOf(status);
          }
        }
        Thread.sleep(200);
      }
      throw new AssertionError("no scheduled run of " + name + " ended within 30 seconds");
    } finally {
      scheduler.unschedule(name);
    }
  }

  private static Task runToEnd(Task task) throws InterruptedException {
    return runToEnd(new TaskServiceInDatabase(SYSTEM_SCHEMA, () -> null), task);
  }

  private static Task runToEnd(TaskService taskService, Task task) throws InterruptedException {
    Task submitted = taskService.getTask(taskService.submit(task));
    while (submitted.getStatus() != COMPLETED && submitted.getStatus() != ERROR) {
      Thread.sleep(100);
    }
    return submitted;
  }

  private static URL localhostUrl() {
    try {
      return URI.create("http://localhost:8080/").toURL();
    } catch (MalformedURLException e) {
      throw new IllegalStateException(e);
    }
  }
}
