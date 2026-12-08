package org.molgenis.emx2.fairmapper.postprocessing;

import java.util.List;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.io.tablestore.InMemoryTableStore;

/**
 * Replaces an exact value in a column of a table. Values are compared as the column's type, e.g.
 * {@code "2"} matches {@code 2} in an INT column.
 */
public class ReplaceColumnValuePostProcessor implements PostProcessor {

  private final String table;
  private final String column;
  private final ColumnType columnType;
  private final Object oldValue;
  private final Object newValue;

  public ReplaceColumnValuePostProcessor(
      SchemaMetadata schema, String table, String column, Object oldValue, Object newValue) {
    this.table = table;
    this.column = column;
    this.columnType = valueType(schema);
    this.oldValue = oldValue;
    this.newValue = newValue;
  }

  @Override
  public void process(InMemoryTableStore tableStore) {
    for (Row row : tableStore.readTable(table)) {
      if (oldValue.equals(row.get(column, columnType))) {
        row.set(column, newValue);
      }
    }
  }

  private ColumnType valueType(SchemaMetadata schema) {
    TableMetadata tableMetadata = schema.getTableMetadata(table);
    if (tableMetadata == null) {
      throw new MolgenisException(
          "Table " + table + " does not exist in schema " + schema.getName());
    }

    Column metadata = tableMetadata.getColumn(column);
    if (metadata == null) {
      throw new MolgenisException("Column " + column + " does not exist in table " + table);
    }

    if (!metadata.isReference()) {
      return metadata.getColumnType();
    }

    List<Reference> references = metadata.getReferences();
    if (references.size() != 1) {
      throw new MolgenisException(
          "Cannot replace values of column " + column + " in table " + table + ": composite key");
    }
    return references.getFirst().getPrimitiveType();
  }
}
