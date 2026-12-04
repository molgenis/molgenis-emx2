package org.molgenis.emx2.fairmapper.postprocessing;

import org.molgenis.emx2.Row;
import org.molgenis.emx2.io.tablestore.InMemoryTableStore;

/**
 * Replaces an exact value in a column of a table, e.g. {@code dateTime} in {@code Variables#format}
 * becomes {@code datetime}.
 */
public class ReplaceColumnValuePostProcessor implements PostProcessor {

  private final String table;
  private final String column;
  private final String oldValue;
  private final String newValue;

  public ReplaceColumnValuePostProcessor(
      String table, String column, String oldValue, String newValue) {
    this.table = table;
    this.column = column;
    this.oldValue = oldValue;
    this.newValue = newValue;
  }

  @Override
  public void process(InMemoryTableStore tableStore) {
    for (Row row : tableStore.readTable(table)) {
      if (oldValue.equals(row.getString(column))) {
        row.set(column, newValue);
      }
    }
  }
}
