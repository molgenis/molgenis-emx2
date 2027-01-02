package org.molgenis.emx2.io.emx2;

import static org.molgenis.emx2.Constants.FILE_FILENAME;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.FilterBean.f;

import java.util.*;
import org.molgenis.emx2.*;
import org.molgenis.emx2.io.tablestore.TableAndFileStore;
import org.molgenis.emx2.io.tablestore.TableStore;

public final class Emx2Tables {
  private Emx2Tables() {
    // hidden
  }

  public static void outputTableWithSystemColumns(TableStore store, Table table) {
    outputTable(store, table, true);
  }

  public static void outputTable(TableStore store, Table table) {
    outputTable(store, table, false);
  }

  private static void outputTable(TableStore store, Table table, boolean includeSystemColumns) {
    TableMetadata metadata = table.getMetadata();
    DownloadColumns.requireDownloadable(metadata);
    List<String> downloadColumnNames =
        table.getMetadata().getDownloadColumnNames().stream()
            .filter(
                c ->
                    // note that refs have . in the name, these we also allow
                    c.getName().contains(".")
                        // we skip file output unless supported by the format, currently csv.zip and
                        // directory
                        // get original metadata because download columns are format string instead
                        // of file
                        || isFileType(c, metadata)
                        || store instanceof TableAndFileStore)
            .map(Column::getName)
            .filter(name -> DownloadColumns.isIncluded(name, includeSystemColumns))
            .toList();

    Query query = table.query();

    if (table.getMetadata().getColumnNames().contains(MG_TABLECLASS)) {
      query.where(
          f(MG_TABLECLASS, Operator.EQUALS, table.getSchema().getName() + "." + table.getName()));
    }
    store.writeTableStreaming(table.getName(), downloadColumnNames, query::streamRows);

    // in case of zip file we include the attached files
    if (store instanceof TableAndFileStore tableAndFileStore) {
      Emx2Files.outputFiles(tableAndFileStore, table);
    }
  }

  private static boolean isFileType(Column c, TableMetadata metadata) {
    Column metaDataColumn =
        metadata.getColumnsIncludingModules().stream()
            .filter(column -> column.getName().equals(c.getName()))
            .findFirst()
            .orElse(null);
    return (metaDataColumn == null && c.getName().endsWith(FILE_FILENAME))
        || (metaDataColumn != null && !metaDataColumn.isFile());
  }
}
