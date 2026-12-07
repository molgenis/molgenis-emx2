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
  private final Object oldValue;
  private final Object newValue;

  public ReplaceColumnValuePostProcessor(
      String table, String column, Object oldValue, Object newValue) {
    this.table = table;
    this.column = column;
    this.oldValue = oldValue;
    this.newValue = newValue;
  }

  @Override
  public void process(InMemoryTableStore tableStore) {
    for (Row row : tableStore.readTable(table)) {
      if (oldValue.equals(row.getValueMap().get(column))) {
        row.set(column, newValue);
      }
    }
  }
}
