package org.molgenis.emx2.web;

import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.graphql.GraphqlTableFieldFactory.convertMapToFilterArray;
import static org.molgenis.emx2.io.emx2.Emx2.getHeaders;
import static org.molgenis.emx2.web.Constants.ACCEPT_CSV;
import static org.molgenis.emx2.web.DownloadApiUtils.includeSystemColumns;
import static org.molgenis.emx2.web.DownloadApiUtils.requestedColumns;
import static org.molgenis.emx2.web.MolgenisWebservice.SCHEMA;
import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.StreamSupport;
import org.molgenis.emx2.*;
import org.molgenis.emx2.graphql.GraphqlConstants;
import org.molgenis.emx2.io.ImportTableTask;
import org.molgenis.emx2.io.emx2.DownloadColumns;
import org.molgenis.emx2.io.emx2.Emx2;
import org.molgenis.emx2.io.emx2.Emx2Changelog;
import org.molgenis.emx2.io.emx2.Emx2Members;
import org.molgenis.emx2.io.emx2.Emx2Settings;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.io.readers.CsvTableWriter;
import org.molgenis.emx2.io.tablestore.TableStore;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvInMemory;
import org.molgenis.emx2.io.tablestore.processor.HeaderMapper;
import org.molgenis.emx2.sql.row.resolvers.ResolveComputedValue;
import org.molgenis.emx2.tasks.Task;

public final class CsvApi {

  private static final int DEFAULT_CHANGELOG_LIMIT = 100;
  private static final int DEFAULT_CHANGELOG_OFFSET = 0;
  private static final String MODE_PARAM = "mode";

  private CsvApi() {
    // hide constructor
  }

  public static void create(Javalin app) {
    // schema level operations
    final String schemaPath = "/{schema}/api/csv";
    app.get(schemaPath, CsvApi::getMetadata);
    app.post(schemaPath, CsvApi::mergeMetadata);
    app.delete(schemaPath, CsvApi::discardMetadata);

    app.get("/{schema}/api/csv/members", CsvApi::getMembers);
    app.get("/{schema}/api/csv/settings", CsvApi::getSettings);
    app.get("/{schema}/api/csv/changelog", CsvApi::getChangelog);

    // table level operations
    final String tablePath = "/{schema}/api/csv/{table}";
    app.get(tablePath, CsvApi::tableRetrieve);
    app.post(tablePath, CsvApi::tableUpdate);
    app.delete(tablePath, CsvApi::tableDelete);
  }

  private static void getChangelog(Context ctx) throws IOException {
    Schema schema = getSchema(ctx);
    if (schema == null || !PermissionEvaluator.canManage(schema)) {
      throw new MolgenisException(
          "Schema '"
              + ctx.pathParam(SCHEMA)
              + "' unknown. Might you need to sign in or ask permission?");
    }

    int limit = parseIntParam(ctx, "limit").orElse(DEFAULT_CHANGELOG_LIMIT);
    int offset = parseIntParam(ctx, "offset").orElse(DEFAULT_CHANGELOG_OFFSET);

    StringWriter writer = new StringWriter();
    Character separator = getSeparator(ctx);
    TableStore store = new TableStoreForCsvInMemory();

    Emx2Changelog.outputChangelog(store, schema, limit, offset);

    CsvTableWriter.write(
        store.readTable(CHANGELOG_TABLE),
        List.of(
            CHANGELOG_OPERATION,
            CHANGELOG_STAMP,
            CHANGELOG_USERID,
            CHANGELOG_TABLENAME,
            CHANGELOG_OLD,
            CHANGELOG_NEW),
        writer,
        separator);

    String date = new SimpleDateFormat("yyyyMMddHHmm").format(new Date());
    ctx.header(
        "Content-Disposition",
        "attachment; filename=\"" + schema.getName() + "_changelog_" + date + ".csv\"");
    ctx.contentType(ACCEPT_CSV);
    ctx.status(200);
    ctx.result(writer.toString());
  }

  private static Optional<Integer> parseIntParam(Context ctx, String param) {
    return Optional.ofNullable(ctx.queryParam(param))
        .map(
            arg -> {
              try {
                return Integer.valueOf(arg);
              } catch (NumberFormatException e) {
                throw new MolgenisException(
                    "Invalid " + param + " provided, should be a number", e);
              }
            });
  }

  private static void discardMetadata(Context ctx) {
    SchemaMetadata schemaMetadata = Emx2.fromRowList(getRowList(ctx));
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema " + ctx.pathParam(SCHEMA) + " unknown");
    }

    schema.discard(schemaMetadata);
    ctx.status(200);
    ctx.result("remove metadata items success");
  }

  static void mergeMetadata(Context ctx) {
    String fileName = ctx.header("fileName");
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema " + ctx.pathParam(SCHEMA) + " unknown");
    }

    boolean fileNameMatchesTable = schema.hasTableWithNameOrIdCaseInsensitive(fileName);

    if (fileNameMatchesTable) { // so we assume it isn't metadata
      Table table = MolgenisWebservice.getTableByIdOrName(ctx, fileName);
      if (ctx.queryParam("async") != null) {
        TableStoreForCsvInMemory tableStore = new TableStoreForCsvInMemory();
        tableStore.setCsvString(table.getName(), ctx.body());
        Task task = new ImportTableTask(tableStore, table, false);
        String parentTaskId = ctx.queryParam("parentJob");
        String id = TaskApi.submit(task, parentTaskId);
        ctx.result(new TaskReference(id, table.getSchema()).toString());
      } else {
        int count = table.save(mapHeaders(table, getRowList(ctx)));
        ctx.status(200);
        ctx.contentType(ACCEPT_CSV);
        ctx.result("{ \"message\": \"imported number of rows: \" + " + count + " }");
      }
    } else {
      SchemaMetadata schemaMetadata = Emx2.fromRowList(getRowList(ctx));
      schema.migrate(schemaMetadata);
      ctx.status(200);
      ctx.result("{ \"message\": \"add/update metadata success\" }");
    }
  }

  static void getMetadata(Context ctx) throws IOException {
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema " + ctx.pathParam(SCHEMA) + " unknown");
    }

    StringWriter writer = new StringWriter();
    CsvTableWriter.write(
        Emx2.toRowList(schema.getMetadata()),
        getHeaders(schema.getMetadata()),
        writer,
        getSeparator(ctx));
    ctx.contentType(ACCEPT_CSV);
    String date = new SimpleDateFormat("yyyyMMddHHmm").format(new Date());
    ctx.header(
        "Content-Disposition",
        "attachment; filename=\"" + schema.getName() + "_ " + date + ".csv\"");
    ctx.status(200);
    ctx.result(writer.toString());
  }

  private static void getMembers(Context ctx) throws IOException {
    Schema schema = getSchema(ctx);
    if (schema == null || !PermissionEvaluator.canManage(schema)) {
      throw new MolgenisException("Unauthorized to get schema members");
    }

    StringWriter writer = new StringWriter();
    Character separator = getSeparator(ctx);
    TableStore tableStore = new TableStoreForCsvInMemory(separator);

    Emx2Members.outputMembers(tableStore, schema);

    CsvTableWriter.write(
        tableStore.readTable(Emx2Members.MEMBERS_TABLE),
        List.of(Emx2Members.USER, Emx2Members.ROLE),
        writer,
        separator);

    String date = new SimpleDateFormat("yyyyMMddHHmm").format(new Date());
    ctx.header(
        "Content-Disposition",
        "attachment; filename=\"" + schema.getName() + "_members_" + date + ".csv\"");
    ctx.contentType(ACCEPT_CSV);
    ctx.status(200);
    ctx.result(writer.toString());
  }

  private static void getSettings(Context ctx) throws IOException {
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema " + ctx.pathParam(SCHEMA) + " unknown");
    }

    StringWriter writer = new StringWriter();
    Character separator = getSeparator(ctx);
    TableStore tableStore = new TableStoreForCsvInMemory(separator);

    Emx2Settings.outputSettings(tableStore, schema);

    CsvTableWriter.write(
        tableStore.readTable(SETTINGS_TABLE),
        List.of(TABLE, SETTINGS_NAME, SETTINGS_VALUE),
        writer,
        separator);
    String date = new SimpleDateFormat("yyyyMMddHHmm").format(new Date());
    ctx.header(
        "Content-Disposition",
        "attachment; filename=\"" + schema.getName() + "_settings_" + date + ".csv\"");
    ctx.contentType(ACCEPT_CSV);
    ctx.status(200);
    ctx.result(writer.toString());
  }

  private static void tableRetrieve(Context ctx) throws IOException {
    Table table = MolgenisWebservice.getTableByIdOrName(ctx);
    List<String> columnNames = getDownloadColumns(ctx, table);
    List<Column> columns = table.getMetadata().getColumns();
    Database database = table.getSchema().getDatabase();
    Query query = getDownloadQuery(ctx, table);

    // The cursor's transaction holds an ACCESS SHARE lock that blocks ALTER TABLE, so it is
    // closed before the client, whose speed we do not control, is written to.
    // the enclosing directory is created private to this user, the temp file alone would not be
    Path tempDir = Files.createTempDirectory(MolgenisWebservice.TEMPFILES_DELETE_ON_EXIT);
    Path csv = tempDir.resolve("download.csv");
    try {
      try (Writer writer = Files.newBufferedWriter(csv, StandardCharsets.UTF_8)) {
        Consumer<Row> rowWriter =
            CsvTableWriter.newRowWriter(columnNames, writer, getSeparator(ctx));
        query.streamRows(
            row -> {
              ResolveComputedValue.apply(database, columns, List.of(row));
              rowWriter.accept(row);
            });
      }

      ctx.contentType(ACCEPT_CSV);
      ctx.header("Content-Disposition", "attachment; filename=\"" + table.getName() + ".csv\"");
      ctx.status(200);
      ctx.res().setCharacterEncoding("UTF-8");
      try (InputStream in = Files.newInputStream(csv);
          OutputStream out = ctx.outputStream()) {
        in.transferTo(out);
      }
    } finally {
      // nested: a failure to delete the file must not skip the directory
      try {
        Files.deleteIfExists(csv);
      } finally {
        Files.deleteIfExists(tempDir);
      }
    }
  }

  public static List<String> getDownloadColumns(Context ctx, Table table) {
    return DownloadColumns.headerWithoutHiddenLinks(
        table,
        DownloadColumns.resolve(
            table.getMetadata(), requestedColumns(ctx), includeSystemColumns(ctx)));
  }

  static Query getDownloadQuery(Context ctx, Table table) throws JsonProcessingException {
    Query query = table.query();
    // extract filter argument if exists
    if (ctx.queryParam(GraphqlConstants.FILTER_ARGUMENT) != null) {
      // gonna use the graphql filter parser so we can easily reuse graphql table level filter
      // expressions
      query.where(
          convertMapToFilterArray(
              table.getMetadata(),
              new ObjectMapper()
                  .readValue(ctx.queryParam(GraphqlConstants.FILTER_ARGUMENT), Map.class)));
    }
    return query;
  }

  private static void tableUpdate(Context ctx) {
    Table table = MolgenisWebservice.getTableByIdOrName(ctx);
    TableStoreForCsvInMemory tableStore = new TableStoreForCsvInMemory();

    String modeParam = ctx.queryParam(MODE_PARAM);

    UpdateMode updateMode = UpdateMode.DEFAULT_MODE;

    try {
      if (modeParam != null) {
        String normalizedMode = modeParam.trim().toUpperCase(java.util.Locale.ROOT);
        if ("OVERRIDE".equals(normalizedMode)) {
          normalizedMode = UpdateMode.OVERWRITE.name();
        }
        updateMode = UpdateMode.valueOf(normalizedMode);
      }
    } catch (IllegalArgumentException e) {
      throw new BadRequestResponse("Invalid mode: " + modeParam);
    }

    tableStore.setCsvString(table.getName(), ctx.body());
    Task task = new ImportTableTask(tableStore, table, false, updateMode);
    task.run();
    ctx.status(200);
    ctx.contentType(ACCEPT_CSV);
    ctx.result(String.valueOf(task.getProgress()));
  }

  private static List<Row> mapHeaders(Table table, Iterable<Row> rows) {
    HeaderMapper headerMapper = new HeaderMapper(table.getMetadata());
    return StreamSupport.stream(rows.spliterator(), false).map(headerMapper::map).toList();
  }

  private static Iterable<Row> getRowList(Context ctx) {
    return CsvTableReader.read(new StringReader(ctx.body()));
  }

  private static void tableDelete(Context ctx) {
    Table table = MolgenisWebservice.getTableByIdOrName(ctx);
    int count = table.delete(mapHeaders(table, getRowList(ctx)));
    ctx.contentType(ACCEPT_CSV);
    ctx.status(200);
    ctx.result(String.valueOf(count));
  }

  private static Character getSeparator(Context ctx) {
    char separator = ',';
    if ("TAB".equals(ctx.queryParam("separator"))) {
      separator = '\t';
    }
    return separator;
  }
}
