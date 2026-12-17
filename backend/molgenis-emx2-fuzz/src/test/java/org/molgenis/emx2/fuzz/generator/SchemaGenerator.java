package org.molgenis.emx2.fuzz.generator;

import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.STRING;

import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.fuzz.model.FuzzColumn;
import org.molgenis.emx2.fuzz.model.FuzzTable;

/** Generates a single table whose first column is the primary key. */
public final class SchemaGenerator {

  private static final List<ColumnType> COLUMN_TYPES = List.of(STRING, INT, BOOL, DATE);
  private static final String TABLE_NAME = "Fuzz";
  private static final int MAX_COLUMNS = 8;

  private SchemaGenerator() {}

  public static Arbitrary<FuzzTable> tables() {
    return columnTypes().list().ofMinSize(1).ofMaxSize(MAX_COLUMNS).map(SchemaGenerator::table);
  }

  static Arbitrary<ColumnType> columnTypes() {
    return Arbitraries.of(COLUMN_TYPES);
  }

  /** A list of up to seven columns to put next to the key column, for at most eight in total. */
  static <T> Arbitrary<List<T>> nonKeyColumns(Arbitrary<T> column) {
    return column.list().ofMaxSize(MAX_COLUMNS - 1);
  }

  /**
   * A table with a column per type, named {@code col1}, {@code col2}, ...; the first is the key.
   */
  static FuzzTable table(List<ColumnType> types) {
    List<FuzzColumn> columns = new ArrayList<>();
    for (int i = 0; i < types.size(); i++) {
      columns.add(new FuzzColumn("col" + (i + 1), types.get(i), i == 0));
    }
    return new FuzzTable(TABLE_NAME, columns);
  }
}
