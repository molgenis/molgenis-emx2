package org.molgenis.emx2.fairmapper.postprocessing;

import java.util.List;
import java.util.Objects;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.io.tablestore.InMemoryTableStore;

/**
 * Replaces an exact value in a column of a table. Values are compared as the column's type, e.g.
 * {@code "2"} matches {@code 2} in an INT column.
 */
public class ReplaceColumnValuePostProcessor implements PostProcessor {

  private final TableMetadata table;
  private final Column column;
  private final ColumnType columnType;
  private final Object oldValue;
  private final Object newValue;

  public ReplaceColumnValuePostProcessor(
      TableMetadata table, Column column, Object oldValue, Object newValue) {
    this.table = Objects.requireNonNull(table);
    this.column = Objects.requireNonNull(column);
    this.oldValue = Objects.requireNonNull(oldValue);
    this.newValue = Objects.requireNonNull(newValue);

    if (!column.equals(table.getColumn(column.getName()))) {
      throw new MolgenisException(
          "Column " + column.getName() + " does not belong to table " + table.getTableName());
    }
    this.columnType = valueType();
  }

  @Override
  public void process(InMemoryTableStore tableStore) {
    for (Row row : tableStore.readTable(table.getTableName())) {
      if (oldValue.equals(row.get(column.getName(), columnType))) {
        row.set(column.getName(), newValue);
      }
    }
  }

  private ColumnType valueType() {
    if (!column.isReference()) {
      return column.getColumnType();
    }

    List<Reference> references = column.getReferences();
    if (references.size() != 1) {
      throw new MolgenisException(
          "Cannot replace values of column "
              + column.getName()
              + " in table "
              + table.getTableName()
              + ": composite key");
    }
    return references.getFirst().getPrimitiveType();
  }
}
