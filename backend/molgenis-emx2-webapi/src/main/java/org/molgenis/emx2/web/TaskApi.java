package org.molgenis.emx2.web;

import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.web.FileApi.addFileColumnToResponse;
import static org.molgenis.emx2.web.MolgenisWebservice.SCHEMA;
import static org.molgenis.emx2.web.MolgenisWebservice.hostUrl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.molgenis.emx2.*;
import org.molgenis.emx2.tasks.*;

public final class TaskApi {

  public static final TaskService taskService =
      TaskServiceInDatabase.withHostUrl(SYSTEM_SCHEMA, () -> hostUrl);
  private static final ApplicationCachePerUser APPLICATION_CACHE =
      ApplicationCachePerUser.getInstance();

  // to schedule jobs, see MolgenisSessionManager how we keep this in sync with Database using a
  // TableListener
  public static final TaskServiceScheduler taskSchedulerService =
      new TaskServiceScheduler(taskService);

  private TaskApi() {
    // no instances
  }

  public static void create(Javalin app) {
    app.get("/api/tasks", TaskApi::listTasks);
    app.post("/api/tasks/clear", TaskApi::clearTasks);
    app.get("/api/tasks/scheduled", TaskApi::viewScheduledTasks);
    app.get("/api/scripts/{name}", TaskApi::getScript); // run synchronously, with parameters on url
    app.post(
        "/api/scripts/{name}",
        TaskApi::postScript); // run async, using parameters as body and returning task status
    app.get("/api/tasks/{id}", TaskApi::getTask);
    app.get("/api/tasks/{id}/output", TaskApi::getTaskOutput);

    app.post("/api/tasks/{id}/cancel", TaskApi::cancelTask); // cancel a running task

    // convenient delete
    app.delete("/api/tasks/{id}", TaskApi::deleteTask);
    app.get("/api/tasks/{id}/delete", TaskApi::deleteTask);

    // also works in context schema
    app.get("/{schema}/api/tasks", TaskApi::listTasks);
    app.post("/{schema}/api/tasks/clear", TaskApi::clearTasks);
    app.get("/{schema}/api/tasks/{id}", TaskApi::getTask);
    app.get(
        "/{schema}/api/scripts/{name}",
        TaskApi::getScript); // run synchronously, with parameters on url
    app.post(
        "/{schema}/api/scripts/{name}",
        TaskApi::postScript); // run async, using parameters as body and returning task status
    app.get("/{schema}/api/tasks/{id}/output", TaskApi::getTaskOutput);
    app.post("/{schema}/api/tasks/{id}/cancel", TaskApi::cancelTask); // cancel a running task

    // convenient delete
    app.delete("/{schema}/{app}/api/tasks/{id}", TaskApi::deleteTask);
    app.get("/{schema}/{app}/api/tasks/{id}/delete", TaskApi::deleteTask);

    // also in app
    app.get("/{schema}/{app}/api/tasks", TaskApi::listTasks);
    app.post("/{schema}/{app}/api/tasks/clear", TaskApi::clearTasks);
    app.get("/{schema}/{app}/api/tasks/{id}", TaskApi::getTask);
    app.post("/{schema}/{app}/api/tasks/{id}/cancel", TaskApi::cancelTask); // cancel a running task
  }

  private static void viewScheduledTasks(Context ctx) throws JsonProcessingException {
    if (!isAdminRequest(ctx)) {
      throw new MolgenisException("Unable to view scheduled tasks: can only be done by admin");
    }

    // mainly for testing/verification purposes
    ctx.json(new ObjectMapper().writeValueAsString(taskSchedulerService.scheduledTaskNames()));
  }

  private static void postScript(Context ctx) {
    Database database = APPLICATION_CACHE.getDatabaseForUser(ctx);
    if (!database.isAdmin()) {
      throw new MolgenisException("Submit task failed: can only be done by admin");
    }
    String name = URLDecoder.decode(ctx.pathParam("name"), StandardCharsets.UTF_8);
    String parameters = ctx.body();

    ScriptTask scriptTask = taskService.getScript(name);
    String id =
        taskService.submit(
            scriptTask.parameters(parameters).submitUser(database.getActiveUsername().value()));
    ctx.json(new TaskReference(id, ctx.contextPath()));
  }

  private static void getScript(Context ctx) throws InterruptedException {
    Database database = APPLICATION_CACHE.getDatabaseForUser(ctx);
    if (!database.isAdmin()) {
      throw new MolgenisException("Retrieve task failed: can only be done by admin");
    }

    String name = URLDecoder.decode(ctx.pathParam("name"), StandardCharsets.UTF_8);
    String parameters =
        ctx.queryParam("parameters") != null
            ? URLDecoder.decode(ctx.queryParam("parameters"), StandardCharsets.UTF_8)
            : null;

    ScriptTask scriptTask = taskService.getScript(name);
    String id =
        taskService.submit(
            scriptTask.parameters(parameters).submitUser(database.getActiveUsername().value()));
    // wait until done or timeout
    Task task = taskService.getTask(id);
    int maxTimeout = 120;
    int stepSizeInMs = 500;
    int timeout = 0;
    while (task.isRunning() && timeout < maxTimeout) {
      task = taskService.getTask(id);
      timeout++;
      Thread.sleep(stepSizeInMs);
    }
    if (task.isRunning()) {
      throw new MolgenisException(
          "Task timed out after " + (maxTimeout * stepSizeInMs / 1000) + "s");
    }
    if (!task.getStatus().equals(TaskStatus.COMPLETED)) {
      throw new MolgenisException("Task failed with status " + task.getStatus());
    }
    byte[] outputFileBytes = ((ScriptTask) task).getOutput();
    if (outputFileBytes != null) {
      ctx.result(outputFileBytes);
    } else {
      ctx.result("Task succeeded with no output file");
    }
  }

  private static void getTaskOutput(Context ctx) {
    if (!isAdminRequest(ctx)) {
      throw new MolgenisException("Retrieve task output failed: can only be done by admin");
    }

    Database database = APPLICATION_CACHE.getDatabaseForUser(ctx);
    Schema adminSchema = database.getSchema(SYSTEM_SCHEMA);
    String jobId = ctx.pathParam("id");
    Row jobMetadata =
        adminSchema
            .getTable("Jobs")
            .query()
            // make sure we include all file metadata
            .select(s("output", s("contents"), s("mimetype"), s("filename"), s("extension")))
            .where(f("id", Operator.EQUALS, jobId))
            .retrieveRows()
            .getFirst();

    if (jobMetadata == null) {
      throw new MolgenisException(
          "Get output for task failed: couldn't find task with id " + jobId);
    }
    // reuse implementation from FileApi
    addFileColumnToResponse(ctx, "output", jobMetadata);
  }

  private static void clearTasks(Context ctx) {
    if (!isAdminRequest(ctx)) {
      throw new MolgenisException("Unable to clear tasks: can only be done by admin");
    }

    taskService.clear();
    ctx.result("{status: 'SUCCESS'}");
  }

  private static void deleteTask(Context ctx) {
    if (!isAdminRequest(ctx)) {
      throw new MolgenisException("Unable to delete task: can only be done by admin");
    }

    taskService.removeTask(ctx.pathParam("id"));
    ctx.result("{status: 'SUCCESS'}");
  }

  private static boolean isAdminRequest(Context ctx) {
    Database database = APPLICATION_CACHE.getDatabaseForUser(ctx);
    return database.isAdmin();
  }

  private static void listTasks(Context ctx) {
    if (!isAdminRequest(ctx)) {
      throw new MolgenisException("Unable to list tasks: can only be done by admin");
    }

    String schema = ctx.pathParamMap().get(SCHEMA);
    String urlRoot = schema == null ? "api/tasks/" : schema + "/api/tasks/";
    String clearUrl = urlRoot + "clear";

    Map<String, Object> response = new HashMap<>();
    response.put("clearUrl", clearUrl);

    List<Map<String, Object>> tasks =
        taskService.getJobIds().stream()
            .map(
                id -> {
                  Task task = taskService.getTask(id);
                  Map<String, Object> map = new HashMap<>();
                  map.put("id", id);
                  map.put("description", task.getDescription());
                  map.put("status", task.getStatus());
                  map.put("url", urlRoot + id);
                  map.put("deleteUrl", urlRoot + id + "/delete");
                  return map;
                })
            .collect(Collectors.toList());

    response.put("tasks", tasks);

    ctx.json(response);
  }

  private static void getTask(Context ctx) {
    if (!isAdminRequest(ctx)) {
      throw new MolgenisException("Unable to get task: can only be done by admin");
    }

    Task step = taskService.getTask(ctx.pathParam("id"));
    if (step == null) {
      step = new Task("Task unknown").setStatus(TaskStatus.UNKNOWN);
    }
    ctx.result(step.toString());
  }

  public static String submit(Task task) {
    return taskService.submit(task);
  }

  private static void cancelTask(Context ctx) {
    if (!isAdminRequest(ctx)) {
      throw new MolgenisException("Unable to cancel task: can only be done by admin");
    }
    Task task;
    try {
      task = taskService.getTask(ctx.pathParam("id"));
    } catch (MolgenisException e) {
      throw new MolgenisException("Task with id '" + ctx.pathParam("id") + "' not found");
    }

    taskService.cancel(task.getId());

    ctx.result("cancelled task " + task.getId());
  }

  public static String submit(Task task, String parentTaskId) {
    if (parentTaskId != null) {
      Task parentTask = taskService.getTask(parentTaskId);
      task.setParentTask(parentTask);
    }
    return submit(task);
  }
}
