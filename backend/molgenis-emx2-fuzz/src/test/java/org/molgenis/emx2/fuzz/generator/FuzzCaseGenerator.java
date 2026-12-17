package org.molgenis.emx2.fuzz.generator;

import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.fuzz.model.FuzzCase;
import org.molgenis.emx2.fuzz.model.FuzzTable;

/**
 * Generates fuzz cases: a table from {@link SchemaGenerator} with rows from {@link
 * DataRowGenerator}.
 *
 * <p>The key column, the other columns and the row count are generated separately and combined
 * afterwards, each column with its own values. Generating the table first and then rows for it
 * would make jqwik generate all rows anew whenever it removes a column while shrinking, so a
 * finding would keep far more rows than needed.
 */
public final class FuzzCaseGenerator {

  private FuzzCaseGenerator() {}

  public static Arbitrary<FuzzCase> fuzzCases() {
    Arbitrary<ColumnWithValues> keyColumn =
        SchemaGenerator.columnTypes()
            .flatMap(
                type ->
                    DataRowGenerator.keyValues(type)
                        .map(values -> new ColumnWithValues(type, values)));
    Arbitrary<ColumnWithValues> otherColumn =
        SchemaGenerator.columnTypes()
            .flatMap(
                type ->
                    DataRowGenerator.values(type)
                        .map(values -> new ColumnWithValues(type, values)));

    return Combinators.combine(
            keyColumn, SchemaGenerator.nonKeyColumns(otherColumn), DataRowGenerator.rowCounts())
        .as(FuzzCaseGenerator::toFuzzCase);
  }

  private static FuzzCase toFuzzCase(
      ColumnWithValues keyColumn, List<ColumnWithValues> otherColumns, int rowCount) {
    List<ColumnWithValues> columns = new ArrayList<>();
    columns.add(keyColumn);
    columns.addAll(otherColumns);

    List<ColumnType> types = columns.stream().map(ColumnWithValues::type).toList();
    List<List<Object>> values = columns.stream().map(ColumnWithValues::values).toList();
    FuzzTable table = SchemaGenerator.table(types);

    return new FuzzCase(table, DataRowGenerator.toRows(table, values, rowCount));
  }

  private record ColumnWithValues(ColumnType type, List<Object> values) {}
}
