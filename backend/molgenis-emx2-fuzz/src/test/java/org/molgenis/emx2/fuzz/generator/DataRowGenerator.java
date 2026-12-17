package org.molgenis.emx2.fuzz.generator;

import static org.molgenis.emx2.ColumnType.BOOL;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.time.api.Dates;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.fuzz.model.FuzzColumn;
import org.molgenis.emx2.fuzz.model.FuzzTable;

/** Generates rows that fit a table, with a unique, non-null value in the key column. */
public final class DataRowGenerator {

  private static final int MAX_ROWS = 20;
  private static final int MAX_STRING_LENGTH = 50;
  private static final double NULL_PROBABILITY = 0.1;

  // Strings leave out the NUL character, which PostgresSQL cannot store in text
  public static final char FORBIDDEN_CHAR = '\u0000';

  private DataRowGenerator() {}

  public static Arbitrary<List<Map<String, Object>>> rows(FuzzTable table) {
    List<Arbitrary<Object>> columnValues =
        table.columns().stream().map(DataRowGenerator::values).toList();

    Arbitrary<Map<String, Object>> row =
        Combinators.combine(columnValues).as(values -> toRow(table, values));
    FuzzColumn keyColumn = table.keyColumn();

    return row.list()
        .ofMaxSize(maxRows(keyColumn))
        .uniqueElements(generatedRow -> generatedRow.get(keyColumn.name()));
  }

  private static int maxRows(FuzzColumn keyColumn) {
    // A boolean key has only two possible values, so it allows at most two rows
    if (keyColumn.type() == BOOL) {
      return 2;
    }

    return MAX_ROWS;
  }

  private static Arbitrary<Object> values(FuzzColumn column) {
    Arbitrary<Object> values = nonNullValues(column).map(Object.class::cast);
    if (column.key()) {
      return values;
    }

    return values.injectNull(NULL_PROBABILITY);
  }

  private static Arbitrary<?> nonNullValues(FuzzColumn column) {
    return switch (column.type()) {
      case STRING -> strings(column);
      case INT -> Arbitraries.integers();
      case BOOL -> Arbitraries.of(true, false);
      case DATE -> Dates.dates();
      default -> throw new MolgenisException("No value generator for column type " + column.type());
    };
  }

  private static Arbitrary<String> strings(FuzzColumn column) {
    Arbitrary<String> strings =
        Arbitraries.strings().excludeChars(FORBIDDEN_CHAR).ofMaxLength(MAX_STRING_LENGTH);

    if (column.key()) {
      // EMX2 trims strings and stores a blank string as null, which a key does not allow
      return strings.filter(text -> !text.trim().isEmpty());
    }
    return strings;
  }

  private static Map<String, Object> toRow(FuzzTable table, List<Object> values) {
    Map<String, Object> row = new LinkedHashMap<>();
    for (int i = 0; i < values.size(); i++) {
      row.put(table.columns().get(i).name(), values.get(i));
    }
    return row;
  }
}
