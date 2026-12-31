package org.molgenis.emx2.web;

import static java.util.Objects.requireNonNull;
import static org.molgenis.emx2.Constants.FILE_CONTENTS;
import static org.molgenis.emx2.Constants.FILE_EXTENSION;
import static org.molgenis.emx2.Constants.FILE_FILENAME;
import static org.molgenis.emx2.Constants.FILE_MIMETYPE;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.web.MolgenisWebservice.SCHEMA;
import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;

import io.javalin.Javalin;
import io.javalin.http.Context;
import java.util.List;
import java.util.stream.Stream;
import org.molgenis.emx2.*;

public final class FileApi {

  private static final String DEFAULT_MIME_TYPE = "application/octet-stream";

  private FileApi() {
    // no instances
  }

  public static void create(Javalin app) {
    app.get("/{schema}/api/file/{table}/{column}/{id}", FileApi::serveFile);
  }

  public static void serveFile(Context ctx) {
    String tableName = ctx.pathParam("table");
    String columnName = ctx.pathParam("column");
    String id = ctx.pathParam("id");
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema " + ctx.pathParam(SCHEMA) + " unknown");
    }

    Table t = schema.getTable(tableName);
    if (t == null) {
      throw new MolgenisException(
          "Download failed: Table '" + tableName + "' not found in schema " + schema.getName());
    }
    List<Row> result =
        t.getMetadata().getColumnByNameIncludingSubclasses(columnName) != null
            ? retrieveFile(t, columnName, id)
            : retrieveModuleFile(schema.getDatabase(), t, columnName, id);
    if (result.size() != 1) {
      throw new MolgenisException(
          "Download failed: file id '" + id + "' not found in table " + tableName);
    }
    addFileColumnToResponse(ctx, columnName, result.get(0));
  }

  private static List<Row> retrieveFile(
      Table table, String columnName, String id, SelectColumn... extraColumns) {
    Stream<SelectColumn> keys =
        table.getMetadata().getPrimaryKeyFields().stream().map(field -> s(field.getName()));
    SelectColumn file = s(columnName, s("contents"), s("mimetype"), s("filename"), s("extension"));
    return table
        .query()
        .select(
            Stream.of(keys, Stream.of(file), Stream.of(extraColumns))
                .flatMap(columns -> columns)
                .toArray(SelectColumn[]::new))
        .where(f(columnName, f("id", EQUALS, id)))
        .retrieveRows();
  }

  // a module column can only be filtered on in its module table, which only shows the module data
  // of root rows the user can see
  private static List<Row> retrieveModuleFile(
      Database database, Table table, String columnName, String id) {
    Column column =
        table.getMetadata().getColumnsOfModules().stream()
            .filter(c -> c.getName().equals(columnName) && c.isFile())
            .findFirst()
            .orElseThrow(
                () ->
                    new MolgenisException(
                        "Download failed: Column '"
                            + columnName
                            + "' not found in table "
                            + table.getSchema().getName()
                            + "."
                            + table.getName()));
    Table module = database.getSchema(column.getSchemaName()).getTable(column.getTableName());
    if (table.getMetadata().getInheritNames().isEmpty()) {
      return retrieveFile(module, columnName, id);
    }
    return retrieveFile(module, columnName, id, s(MG_TABLECLASS)).stream()
        .filter(row -> isRowOf(database, row, table.getMetadata()))
        .toList();
  }

  private static boolean isRowOf(Database database, Row row, TableMetadata table) {
    String[] tableClass = requireNonNull(row.getString(MG_TABLECLASS)).split("\\.", 2);
    TableMetadata rowTable =
        database.getSchema(tableClass[0]).getTable(tableClass[1]).getMetadata();
    return Stream.concat(rowTable.getAncestorsRootFirst().stream(), Stream.of(rowTable))
        .anyMatch(
            candidate ->
                candidate.getTableName().equals(table.getTableName())
                    && candidate.getSchemaName().equals(table.getSchemaName()));
  }

  public static void addFileColumnToResponse(Context ctx, String columnName, Row row) {
    String fileName = row.getString(columnName + FILE_FILENAME);
    String extension = row.getString(columnName + FILE_EXTENSION);
    String mimetype = row.getString(columnName + FILE_MIMETYPE);
    byte[] contents = row.getBinary(columnName + FILE_CONTENTS);
    ctx.header(
        "Content-Disposition",
        "inline; filename=" + (fileName != null ? fileName : columnName + "." + extension));
    ctx.contentType(mimetype != null ? mimetype : DEFAULT_MIME_TYPE);
    ctx.result(contents);
  }
}
