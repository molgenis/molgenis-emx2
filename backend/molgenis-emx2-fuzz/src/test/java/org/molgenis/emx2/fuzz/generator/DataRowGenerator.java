package org.molgenis.emx2.fuzz.generator;

import static org.molgenis.emx2.ColumnType.BOOL;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.time.api.Dates;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.fuzz.model.FuzzColumn;
import org.molgenis.emx2.fuzz.model.FuzzTable;

/**
 * Generates rows that fit a table, with a unique, non-null value in the key column.
 *
 * <p>Values are generated per column, plus a separate row count, and only then turned into rows.
 * That way jqwik can shrink each column and the number of rows on their own: removing a column
 * keeps the values of the others, and fewer rows is just a smaller count.
 */
public final class DataRowGenerator {

  private static final int MAX_ROWS = 20;
  private static final int MAX_STRING_LENGTH = 50;
  private static final double NULL_PROBABILITY = 0.1;

  // Strings leave out the NUL character, which PostgresSQL cannot store in text
  public static final char FORBIDDEN_CHAR = '\u0000';

  private DataRowGenerator() {}

  public static Arbitrary<List<Map<String, Object>>> rows(FuzzTable table) {
    List<Arbitrary<List<Object>>> columns = new ArrayList<>();
    for (FuzzColumn column : table.columns()) {
      if (column.key()) {
        columns.add(keyValues(column.type()));
      } else {
        columns.add(values(column.type()));
      }
    }

    Arbitrary<List<List<Object>>> columnValues = Combinators.combine(columns).as(lists -> lists);
    return Combinators.combine(columnValues, rowCounts())
        .as((values, rowCount) -> toRows(table, values, rowCount));
  }

  /** Unique, non-null values for a key column; as many as rows can have. */
  static Arbitrary<List<Object>> keyValues(ColumnType type) {
    return nonNullValues(type, true).list().uniqueElements().ofMaxSize(maxRows(type));
  }

  /** Values for a non-key column, some of them null; one for every possible row. */
  static Arbitrary<List<Object>> values(ColumnType type) {
    return nonNullValues(type, false).injectNull(NULL_PROBABILITY).list().ofSize(MAX_ROWS);
  }

  static Arbitrary<Integer> rowCounts() {
    return Arbitraries.integers().between(0, MAX_ROWS);
  }

  /**
   * Turns per-column values into rows. The first list belongs to the key column and limits the
   * number of rows, because its values must be unique.
   */
  static List<Map<String, Object>> toRows(
      FuzzTable table, List<List<Object>> columnValues, int rowCount) {
    int rows = Math.min(rowCount, columnValues.getFirst().size());

    List<Map<String, Object>> result = new ArrayList<>();
    for (int rowIndex = 0; rowIndex < rows; rowIndex++) {
      Map<String, Object> row = new LinkedHashMap<>();
      for (int columnIndex = 0; columnIndex < table.columns().size(); columnIndex++) {
        String name = table.columns().get(columnIndex).name();
        row.put(name, columnValues.get(columnIndex).get(rowIndex));
      }

      result.add(row);
    }
    return result;
  }

  private static int maxRows(ColumnType keyType) {
    // A boolean key has only two possible values, so it allows at most two rows
    if (keyType == BOOL) {
      return 2;
    }

    return MAX_ROWS;
  }

  private static Arbitrary<Object> nonNullValues(ColumnType type, boolean key) {
    Arbitrary<?> values =
        switch (type) {
          case STRING -> strings(key);
          case INT -> Arbitraries.integers();
          case BOOL -> Arbitraries.of(true, false);
          case DATE -> Dates.dates();
          default -> throw new MolgenisException("No value generator for column type " + type);
        };
    return values.map(Object.class::cast);
  }

  private static Arbitrary<String> strings(boolean key) {
    Arbitrary<String> strings =
        Arbitraries.strings().excludeChars(FORBIDDEN_CHAR).ofMaxLength(MAX_STRING_LENGTH);

    if (key) {
      // EMX2 trims strings and stores a blank string as null, which a key does not allow
      return strings.filter(text -> !text.trim().isEmpty());
    }
    return strings;
  }
}
