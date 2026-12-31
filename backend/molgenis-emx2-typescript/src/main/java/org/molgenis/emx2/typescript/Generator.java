package org.molgenis.emx2.typescript;

import static org.molgenis.emx2.utils.TypeUtils.convertToCamelCase;
import static org.molgenis.emx2.utils.TypeUtils.convertToPascalCase;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.molgenis.emx2.*;

public class Generator {

  private static final String MG_TABLECLASS_INTERFACE =
      """
                    export interface IMgTableClass {
                        mg_tableclass?: string;
                    }
                    """;

  private static final String FILE_TS_INTERFACE =
      """
                    export interface IFile {
                        id?: string;
                        size?: number;
                        extension?: string;
                        filename?: string;
                        url?: string;
                    }
                    """;

  private static final String ONTOLOGY_TS_INTERFACE =
      """
                    export interface ITreeNode {
                        name: string;
                        children?: ITreeNode[];
                        parent?: {
                            name: string;
                        };
                    }

                    export interface IOntologyNode extends ITreeNode {
                        code?: string;
                        definition?: string;
                        ontologyTermURI?: string;
                        order?: number;
                    }
                    """;

  public void generate(Schema schema, String fileLocation) {
    try (PrintWriter writer = new PrintWriter(fileLocation, StandardCharsets.UTF_8)) {
      generate(schema, writer, true);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  public void generate(Schema schema, PrintWriter writer, boolean includeHeader) {
    if (includeHeader) {
      writer.println(
          String.format(
              "// Generated (on: %s) from Generator.java for schema: %s",
              LocalDateTime.now(), schema.getName()));
      writer.println("");
    }

    writer.write(MG_TABLECLASS_INTERFACE);
    writer.println("");

    writer.write(FILE_TS_INTERFACE);
    writer.println("");

    writer.write(ONTOLOGY_TS_INTERFACE);
    writer.println("");

    SchemaMetadata metadata = schema.getMetadata();

    List<TableMetadata> tables = metadata.getTablesIncludingExternal();
    tables.sort(Comparator.comparing(TableMetadata::getTableName));

    for (TableMetadata table : tables) {

      String tableName =
          convertToPascalCase(
              schema.getName().equals(table.getSchemaName())
                  ? table.getTableName()
                  : table.getSchemaName() + '_' + table.getTableName());
      writer.println(String.format("export interface I%s extends IMgTableClass {", tableName));

      Set<String> seenColumns = new LinkedHashSet<>();
      for (Column column : table.getColumnsIncludingSubclasses()) {
        writeField(writer, schema, column, seenColumns, column.isRequired());
      }
      if (table.getInheritNames().isEmpty()) {
        for (Column column : table.getColumnsOfModules()) {
          writeField(writer, schema, column, seenColumns, false);
        }
      }
      writer.println("}");
      writer.println("");

      writer.println(String.format("export interface I%s_agg {", tableName));
      // todo do all agg
      writer.println("    count: number");
      writer.println("}");
      writer.println("");
    }

    writer.println("");
    writer.flush();
    writer.close();
  }

  private void writeField(
      PrintWriter writer, Schema schema, Column column, Set<String> seenColumns, boolean required) {
    String columnName = convertToCamelCase(column.getName());
    if (!shouldSkipColumn(column, seenColumns, columnName)) {
      String fieldValue = toTypeScriptInterfaceFieldValue(schema, column);
      String optional = required ? "" : "?";
      writer.println(String.format("    %s%s: %s;", columnName, optional, fieldValue));
    }
  }

  private boolean shouldSkipColumn(Column column, Set<String> seenColumns, String columnName) {
    return column.getColumnType().isHeading()
        || column.isSystemColumn()
        || !seenColumns.add(columnName);
  }

  private String toTypeScriptInterfaceFieldValue(Schema schema, Column column) {
    ColumnType columnType = column.getColumnType();

    return switch (columnType) {
      case BOOL -> "boolean";
      case BOOL_ARRAY -> "boolean[]";
      case EMAIL, STRING, TEXT, DATE, DATETIME, UUID, AUTO_ID, HYPERLINK, LONG, ENUM, MODULE ->
          "string";
      case EMAIL_ARRAY,
          STRING_ARRAY,
          TEXT_ARRAY,
          DATE_ARRAY,
          DATETIME_ARRAY,
          UUID_ARRAY,
          HYPERLINK_ARRAY,
          LONG_ARRAY,
          ENUM_ARRAY,
          MODULE_ARRAY ->
          "string[]";
      case INT, DECIMAL, NON_NEGATIVE_INT -> "number";
      case INT_ARRAY, DECIMAL_ARRAY, NON_NEGATIVE_INT_ARRAY -> "number[]";
      case REF ->
          "I"
              + convertToPascalCase(
                  column.getRefTable().getSchemaName().equals(schema.getName())
                      ? column.getRefTable().getTableName()
                      : column.getRefTable().getSchemaName()
                          + '_'
                          + column.getRefTable().getTableName());
      case REF_ARRAY, REFBACK ->
          "I"
              + convertToPascalCase(
                  column.getRefTable().getSchemaName().equals(schema.getName())
                      ? column.getRefTable().getTableName()
                      : column.getRefTable().getSchemaName()
                          + '_'
                          + column.getRefTable().getTableName())
              + "[]";
      case FILE -> "IFile";
      case ONTOLOGY -> "IOntologyNode";
      case ONTOLOGY_ARRAY -> "IOntologyNode[]";
      default -> "any";
    };
  }
}
