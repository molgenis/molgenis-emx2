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
 * Generates rows per column plus a row count, so each shrinks on its own (see {@link
 * FuzzCaseGenerator}). Key values are unique and never null.
 */
public final class DataRowGenerator {

  private static final int MAX_ROWS = 20;
  private static final int MAX_STRING_LENGTH = 50;
  private static final double NULL_PROBABILITY = 0.1;

  // PostgreSQL cannot store the NUL character in text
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

  /** Their number limits the number of rows. */
  static Arbitrary<List<Object>> keyValues(ColumnType type) {
    return nonNullValues(type, true).list().uniqueElements().ofMaxSize(maxRows(type));
  }

  /** One value per possible row, some of them null. */
  static Arbitrary<List<Object>> values(ColumnType type) {
    return nonNullValues(type, false).injectNull(NULL_PROBABILITY).list().ofSize(MAX_ROWS);
  }

  static Arbitrary<Integer> rowCounts() {
    return Arbitraries.integers().between(0, MAX_ROWS);
  }

  /** The key column's values come first. */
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
