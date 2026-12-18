package org.molgenis.emx2.tasks;

import static org.jooq.impl.DSL.name;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Constants.ADMIN_USER;
import static org.molgenis.emx2.Constants.ANONYMOUS_USER;
import static org.molgenis.emx2.Constants.FILE_CONTENTS;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.utils.TypeUtils.millisecondsToLocalDateTime;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jooq.Result;
import org.molgenis.emx2.*;
import org.molgenis.emx2.sql.JWTgenerator;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.SqlSchema;

public class TaskServiceInDatabase extends TaskServiceInMemory {
  private SqlDatabase database;
  private String systemSchemaName;
  private Supplier<URL> hostUrl;

  public TaskServiceInDatabase(String systemSchemaName, Supplier<URL> hostUrl) {
    this.database = new SqlDatabase(false);
    this.systemSchemaName = systemSchemaName;
    this.hostUrl = hostUrl;
    this.init();
  }

  @Override
  public List<ScriptTask> getScripts() {
    Result<org.jooq.Record> result =
        this.database.getJooq().fetch("select * from {0}", name(systemSchemaName, "Scripts"));
    return result.stream().map(record -> new ScriptTask(new Row(record.intoMap()))).toList();
  }

  @Override
  public String submit(Task task) {
    if (task instanceof ScriptTask scriptTask) {
      issueToken(scriptTask);
    }
    // we insert task to database
    save(task);

    // and we add a change handler to write task status changes to database
    task.setChangedHandler(
        new TaskChangedHandler() {
          @Override
          public void handleChange(Task changedTask) {
            save(changedTask);
          }

          @Override
          public void handleOutputFile(Task changedTask, File outFile) {
            saveWithOutput(changedTask, outFile);
          }
        });
    return super.submit(task);
  }

  @Override
  public Task getTask(String id) {
    Task task = super.getTask(id);
    if (task == null) {
      return getTaskFromDatabase(id);
    }
    return task;
  }

  public Task getTaskFromDatabase(String id) {
    final StringBuilder json = new StringBuilder();
    database.tx(
        db -> {
          db.becomeAdmin();
          List<Row> rows =
              db.getSchema(systemSchemaName)
                  .getTable("Jobs")
                  .where(f("id", EQUALS, id))
                  .retrieveRows();
          if (!rows.isEmpty()) {
            Row jobRow = rows.get(0);
            json.append(jobRow.getString("log"));
          }
        });
    try {
      ObjectMapper mapper = new ObjectMapper();
      mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
      return mapper.readValue(json.toString(), Task.class);
    } catch (Exception e) {
      throw new MolgenisException("getTask(" + id + ") failed", e);
    }
  }

  @Override
  public ScriptTask getScript(String scriptName) {
    SqlSchema systemSchema = database.getSchema(this.systemSchemaName);
    ScriptTask scriptTask = retrieveTaskFromDatabase(systemSchema, scriptName);
    return scriptTask.setServerUrl(hostUrl.get());
  }

  private void issueToken(ScriptTask scriptTask) {
    if (scriptTask.getSubmitUser() == null || scriptTask.getStatus() == TaskStatus.ERROR) {
      return;
    }
    Username user = new Username(scriptTask.getSubmitUser());
    if (ANONYMOUS_USER.equals(user)) {
      return;
    }
    database.tx(
        db -> {
          db.becomeAdmin();
          if (!db.hasUser(user)) {
            scriptTask.setError("Cannot run script as user '" + user + "': user does not exist");
          } else if (scriptTask.isCronRun()
              && !mayNameCronUser(db, scriptTask.getLastEditor(), user)) {
            scriptTask.setError(
                "Cannot run script as cron user '"
                    + user
                    + "': it was last changed by '"
                    + scriptTask.getLastEditor()
                    + "', who is neither an admin nor that user");
          } else {
            scriptTask.token(JWTgenerator.createTemporaryToken(db, user));
          }
        });
  }

  private static boolean mayNameCronUser(Database db, String editor, Username cronUser) {
    if (editor == null) {
      return false;
    }
    Username editorName = new Username(editor);
    if (editorName.equals(cronUser) || ADMIN_USER.equals(editorName)) {
      return true;
    }
    User editorUser = db.getUser(editorName);
    return editorUser != null && editorUser.isAdmin();
  }

  private static Column cronUserColumn() {
    return column("cronUser")
        .setDescription(
            "User whose rights a cron run gets. Without it, a cron run gets no MOLGENIS_TOKEN.");
  }

  private static Column parametersColumn() {
    return column("parameters")
        .setType(ColumnType.TEXT)
        .setDescription(
            "The text the tasks app puts in the parameters box when someone starts the script. Use it as a template or as help.");
  }

  private ScriptTask retrieveTaskFromDatabase(Schema systemSchema, String scriptName) {
    Table table = systemSchema.getTable("Scripts");
    List<Row> rows = table.where(f("name", EQUALS, scriptName)).retrieveRows();
    if (rows.size() != 1) {
      throw new MolgenisException("Script " + scriptName + " not found");
    }
    Row scriptMetadata = rows.getFirst();

    String columnName = "extraFile";
    String fileId = scriptMetadata.getString("extraFile");
    List<Row> fileRows =
        table
            .query()
            .select(s(columnName, s("contents"), s("mimetype"), s("filename"), s("extension")))
            .where(f(columnName, f("id", EQUALS, fileId)))
            .retrieveRows();
    byte[] fileContents = new byte[0];
    if (!fileRows.isEmpty()) {
      fileContents = fileRows.getFirst().getBinary(columnName + FILE_CONTENTS);
    }
    scriptMetadata.set(columnName + FILE_CONTENTS, fileContents);
    return new ScriptTask(scriptMetadata);
  }

  private void save(Task task) {
    this.saveWithOutput(task, null);
  }

  private void saveWithOutput(Task task, File outputFile) {
    Row jobRow = getRowFromTask(task);

    // in case of script we have some more info to store
    if (task instanceof ScriptTask scriptTask) {
      jobRow.set("script", scriptTask.getName());
      if (outputFile != null) {
        jobRow.set("output", new BinaryFileWrapper(outputFile));
      }
      jobRow.set("parameters", scriptTask.getParameters());
    }

    database.tx(
        db -> {
          db.becomeAdmin();
          if (db.getSchema(systemSchemaName)
              .getTable("Jobs")
              .where(f("id", EQUALS, jobRow.getString("id")))
              .retrieveRows()
              .isEmpty()) {
            db.getSchema(systemSchemaName).getTable("Jobs").insert(jobRow);
          } else {
            db.getSchema(systemSchemaName).getTable("Jobs").update(jobRow);
          }
        });
  }

  private Row getRowFromTask(Task task) {
    return row(
        "id",
        task.getId(),
        "status",
        task.getStatus(),
        "type",
        task.getClass().getSimpleName(),
        "description",
        task.getDescription(),
        "submitDate",
        millisecondsToLocalDateTime(task.getSubmitTimeMilliseconds()),
        "submitUser",
        task.getSubmitUser(),
        "startDate",
        millisecondsToLocalDateTime(task.getStartTimeMilliseconds()),
        "duration",
        task.getDuration(),
        "log",
        task.toString());
  }

  private void init() {
    this.database.tx(
        db -> {
          db.becomeAdmin();

          Schema schema = null;
          if (!db.hasSchema(this.systemSchemaName)) {
            schema = db.createSchema(this.systemSchemaName);
          } else {
            schema = db.getSchema(this.systemSchemaName);
          }

          if (schema.getTableNames().contains("Scripts")) {
            TableMetadata scriptsMetadata = schema.getTable("Scripts").getMetadata();
            if (!scriptsMetadata.getColumnNames().contains("failureAddress")) {
              scriptsMetadata.add(
                  column("failureAddress")
                      .setType(ColumnType.EMAIL)
                      .setDescription("Email address to be notified when a job fails"));
            }
            if (!scriptsMetadata.getColumnNames().contains("extraFile")) {
              scriptsMetadata.add(
                  column("extraFile")
                      .setLabel("extra file")
                      .setType(ColumnType.FILE)
                      .setDescription(
                          "Upload a file required for running the script. A ZIP file will be automatically extracted."));
            }
            if (!scriptsMetadata.getColumnNames().contains("cronUser")) {
              scriptsMetadata.add(cronUserColumn());
            }
            if (!scriptsMetadata.getColumnNames().contains("parameters")) {
              scriptsMetadata.add(parametersColumn());
            }
          } else {
            Table scripTypes =
                schema.create(table("ScriptTypes").setTableType(TableType.ONTOLOGIES));
            Table jobStatus = schema.create(table("JobStatus").setTableType(TableType.ONTOLOGIES));
            Table scripts =
                schema.create(
                    table(
                        "Scripts",
                        column("name").setPkey(),
                        column("type")
                            .setType(ColumnType.ONTOLOGY)
                            .setRefTable("ScriptTypes")
                            .setDefaultValue("python"),
                        column("script").setType(ColumnType.TEXT),
                        column("dependencies")
                            .setType(ColumnType.TEXT)
                            .setDescription(
                                "For Python, this should match requirements format for 'pip install -r requirements.txt'"),
                        column("extraFile")
                            .setLabel("extra file")
                            .setType(ColumnType.FILE)
                            .setDescription(
                                "Upload a file required for running the script. A ZIP file will be automatically extracted."),
                        column("outputFileExtension")
                            .setDescription("Extension, without the '.'. E.g. 'txt' or 'json'"),
                        column("disabled")
                            .setType(ColumnType.BOOL)
                            .setDescription(
                                "Set true to disable the script, it will then not be executable"),
                        column("failureAddress")
                            .setType(ColumnType.EMAIL)
                            .setDescription("Email address to be notified when a job fails"),
                        cronUserColumn(),
                        parametersColumn(),
                        column("cron")
                            .setDescription(
                                "If you want to run this script regularly you can add a cron expression. Cron expression. A cron expression is a string comprised of 6 or 7 fields separated by white space. These fields are: Seconds, Minutes, Hours, Day of month, Month, Day of week, and optionally Year. Use * for any and ? for ignore.Note you cannot set 'day of week' and 'day of month' at same time (use ? for one of them). An example input is 0 0 12 * * ? for a job that fires at noon every day. See http://www.quartz-scheduler.org/documentation/quartz-2.3.0/tutorials/tutorial-lesson-06.html")));
            schema.create(
                table(
                    "Jobs",
                    column("id").setPkey(),
                    column("status").setType(ColumnType.ONTOLOGY).setRefTable("JobStatus"),
                    column("type").setDescription("Type of the task, typically its class"),
                    column("description")
                        .setType(ColumnType.TEXT)
                        .setDescription("As provided by the task"),
                    column("parameters")
                        .setType(ColumnType.TEXT)
                        .setDescription("As provided by user who started the script"),
                    column("script").setDescription("Contents of the script that was run"),
                    column("submitUser").setDescription("User that submitted the job"),
                    column("submitDate").setType(ColumnType.DATETIME),
                    column("startDate")
                        .setType(ColumnType.DATETIME)
                        .setDescription("When the job moved from submitted to running"),
                    column("duration")
                        .setType(ColumnType.INT)
                        .setDescription("Duration in milliseconds"),
                    column("log")
                        .setType(ColumnType.TEXT)
                        .setDescription("Log of task execution in JSON format"),
                    column("output")
                        .setType(ColumnType.FILE)
                        .setDescription(
                            "output of the script, if output extension != null and based on OUTPUT_FILE environment variable")));
            // import defaults
            String demoScript =
"""
import os;
import sys
# you can get parameters via sys.argv[1]
print('Hello, world!')
print("MOLGENIS_URL="+os.environ.get('MOLGENIS_URL', ''))
print("MOLGENIS_TOKEN is " + ("set" if 'MOLGENIS_TOKEN' in os.environ else "not set"))
if len(sys.argv) >= 2:
    print("sys.argv[1]="+sys.argv[1]);
OUTPUT_FILE=os.environ['OUTPUT_FILE'];
print("OUTPUT_FILE="+os.environ['OUTPUT_FILE']);
f = open(OUTPUT_FILE, "a")
f.write("Readme")
f.close()
""";
            scripts.insert(
                row(
                    "name",
                    "hello world",
                    "script",
                    demoScript,
                    "type",
                    "python",
                    "outputFileExtension",
                    "txt"));
            scripTypes.insert(
                row("name", "python"), row("name", "bash")); // lowercase by convention
            jobStatus.insert(
                Arrays.stream(TaskStatus.values()).map(value -> row("name", value)).toList());
          } // else, migrations in the future

          // check that there are no 'waiting' or 'running' tasks from before server restarted
          Table jobsTable = schema.getTable("Jobs");
          List<Row> faultyJobRows =
              jobsTable
                  .where(
                      f(
                          "status",
                          or(
                              f("name", EQUALS, TaskStatus.WAITING),
                              f("name", EQUALS, TaskStatus.RUNNING))))
                  .retrieveRows()
                  .stream()
                  .map(
                      row -> {
                        row.set("status", TaskStatus.ERROR);
                        row.set(
                            "result",
                            String.format(
                                "{'description':'%s failed because of restart'}",
                                row.getString("description")));
                        return row;
                      })
                  .collect(Collectors.toList());
          jobsTable.save(faultyJobRows);

          schema
              .getMetadata()
              .setSetting(
                  "menu",
"""
[{"label":"Tasks","href":"tasks","key":"t1yefr","submenu":[],"role":"Manager"},{"label":"Tables","href":"tables","role":"Editor","key":"eq1fcr","submenu":[]},{"label":"Up/Download","href":"updownload","role":"Editor","key":"eq0fcp","submenu":[]},{"label":"Graphql","href":"graphql-playground","role":"Viewer","key":"bifta5","submenu":[]},{"label":"Settings","href":"settings","role":"Manager","key":"7rh3b8","submenu":[]},{"label":"Help","href":"docs","role":"Viewer","key":"gq6ixb","submenu":[]}]
""");
        });
  }

  public Table getScriptTable() {
    return database.getSchema(systemSchemaName).getTable("Scripts");
  }

  public Table getJobTable() {
    return database.getSchema(systemSchemaName).getTable("Jobs");
  }

  @Override
  public Set<String> getJobIds() {
    return getJobTable().retrieveRows().stream()
        .map(row -> row.getString("id"))
        .collect(Collectors.toSet());
  }
}
