package org.molgenis.emx2.io.emx2;

import static org.molgenis.emx2.Constants.FILE_CONTENTS;
import static org.molgenis.emx2.Constants.FILE_EXTENSION;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.SelectColumn.s;

import java.util.List;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.io.tablestore.TableAndFileStore;

public final class Emx2Files {

  private Emx2Files() {
    // prevent
  }

  public static void outputFiles(TableAndFileStore store, Table table) {
    for (Column c : table.getMetadata().getColumnsIncludingModules()) {
      if (c.isFile()) {
        // query the identifiers of this, and then retrieve (slow, but scalable) and write
        List<Row> rows = table.select(s(c.getName())).retrieveRows();
        Table holder = tableHolding(table, c);
        for (Row r : rows) {
          if (r.notEmpty(c.getName())) {

            // get the files one by one
            List<Row> fileRows =
                holder
                    .select(
                        s(
                            c.getName(),
                            s("id"),
                            s("contents"),
                            s("mimetype"),
                            s("filename"),
                            s("extension")))
                    .where(f(c.getName(), Operator.EQUALS, r.getString(c.getName())))
                    .retrieveRows();

            // only one row
            for (Row f : fileRows) {
              store.writeFile(
                  "_files/"
                      + f.getString(c.getName())
                      + "."
                      + f.getString(c.getName() + FILE_EXTENSION),
                  f.getBinary(c.getName() + FILE_CONTENTS));
            }
          }
        }
      }
    }
  }

  /** A module column can only be filtered on in its own table. */
  private static Table tableHolding(Table table, Column column) {
    if (column.getTable().getTableType() == TableType.MODULE) {
      return table.getSchema().getTable(column.getTableName());
    }
    return table;
  }
}
