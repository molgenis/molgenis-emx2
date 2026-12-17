package org.molgenis.emx2.fuzz.driver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.STRING;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.fuzz.model.FuzzColumn;
import org.molgenis.emx2.fuzz.model.FuzzTable;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class GraphqlDriverTest {

  private static final String SCHEMA_NAME = GraphqlDriverTest.class.getSimpleName();

  private static final FuzzTable TABLE =
      new FuzzTable(
          "Fuzz",
          List.of(
              new FuzzColumn("col1", STRING, true),
              new FuzzColumn("col2", INT, false),
              new FuzzColumn("col3", BOOL, false),
              new FuzzColumn("col4", DATE, false)));

  private static Database database;

  @BeforeAll
  static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  @Test
  void readReturnsTheInsertedRowsWithTheirJavaTypes() {
    GraphqlDriver driver = new GraphqlDriver(database, SCHEMA_NAME);
    driver.createSchema(TABLE);

    Map<String, Object> rowWithValues = row("a", 1, true, LocalDate.of(2024, 2, 29));
    Map<String, Object> rowWithNulls = row("b", null, null, null);
    List<Map<String, Object>> rows = List.of(rowWithValues, rowWithNulls);

    GraphqlResponse insert = driver.insert(TABLE, rows);
    assertEquals(List.of(), insert.errors());

    GraphqlResponse read = driver.read(TABLE);
    assertEquals(List.of(), read.errors());
    assertEquals(rows, read.rows(TABLE));
  }

  @Test
  void duplicateKeyComesBackAsErrorInsteadOfException() {
    GraphqlDriver driver = new GraphqlDriver(database, SCHEMA_NAME);
    driver.createSchema(TABLE);

    Map<String, Object> first = row("a", 1, null, null);
    Map<String, Object> sameKey = row("a", 2, null, null);
    GraphqlResponse insert = driver.insert(TABLE, List.of(first, sameKey));

    assertFalse(insert.errors().isEmpty());
  }

  private static Map<String, Object> row(String col1, Integer col2, Boolean col3, LocalDate col4) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("col1", col1);
    row.put("col2", col2);
    row.put("col3", col3);
    row.put("col4", col4);
    return row;
  }
}
