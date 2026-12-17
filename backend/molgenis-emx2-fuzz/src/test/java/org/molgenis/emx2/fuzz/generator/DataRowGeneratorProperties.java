package org.molgenis.emx2.fuzz.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.ColumnType.BOOL;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.fuzz.model.FuzzCase;
import org.molgenis.emx2.fuzz.model.FuzzColumn;
import org.molgenis.emx2.fuzz.model.FuzzTable;

class DataRowGeneratorProperties {

  private static final int MAX_STRING_LENGTH = 50;

  @Property
  void keyValuesAreUniqueAndNotNull(@ForAll("fuzzCases") FuzzCase fuzzCase) {
    String keyColumn = fuzzCase.table().keyColumn().name();
    Set<Object> keys = new HashSet<>();

    for (Map<String, Object> row : fuzzCase.rows()) {
      assertNotNull(row.get(keyColumn));
      keys.add(row.get(keyColumn));
    }

    assertEquals(fuzzCase.rows().size(), keys.size());
  }

  @Property
  void everyRowHasAValueOfTheRightTypeForEveryColumn(@ForAll("fuzzCases") FuzzCase fuzzCase) {
    for (Map<String, Object> row : fuzzCase.rows()) {
      assertEquals(fuzzCase.table().columns().size(), row.size());

      for (FuzzColumn column : fuzzCase.table().columns()) {
        assertTrue(row.containsKey(column.name()), column.name());

        Object value = row.get(column.name());
        if (value != null) {
          assertInstanceOf(javaType(column.type()), value);
        }
      }
    }
  }

  @Property
  void keyStringsAreNotBlankAfterTrimming(@ForAll("fuzzCases") FuzzCase fuzzCase) {
    FuzzColumn keyColumn = fuzzCase.table().keyColumn();
    if (keyColumn.type() != ColumnType.STRING) {
      return;
    }

    for (Map<String, Object> row : fuzzCase.rows()) {
      String key = (String) row.get(keyColumn.name());
      assertFalse(key.trim().isEmpty(), key);
    }
  }

  @Property
  void stringsHaveNoNulCharacterAndAtMostFiftyCharacters(@ForAll("fuzzCases") FuzzCase fuzzCase) {
    for (Map<String, Object> row : fuzzCase.rows()) {
      for (Object value : row.values()) {
        if (value instanceof String text) {
          assertFalse(text.contains("\u0000"), text);
          assertTrue(text.length() <= MAX_STRING_LENGTH, text);
        }
      }
    }
  }

  @Property
  void booleanKeyGivesAtMostTwoRows(@ForAll("rowsWithBooleanKey") List<Map<String, Object>> rows) {
    assertTrue(rows.size() <= 2, "row count " + rows.size());
  }

  @Provide
  Arbitrary<FuzzCase> fuzzCases() {
    return FuzzCaseGenerator.fuzzCases();
  }

  @Provide
  Arbitrary<List<Map<String, Object>>> rowsWithBooleanKey() {
    FuzzColumn booleanKey = new FuzzColumn("col1", BOOL, true);
    FuzzTable table = new FuzzTable("Fuzz", List.of(booleanKey));

    return DataRowGenerator.rows(table);
  }

  private static Class<?> javaType(ColumnType type) {
    return switch (type) {
      case STRING -> String.class;
      case INT -> Integer.class;
      case BOOL -> Boolean.class;
      case DATE -> LocalDate.class;
      default -> throw new IllegalArgumentException("Unexpected column type " + type);
    };
  }
}
