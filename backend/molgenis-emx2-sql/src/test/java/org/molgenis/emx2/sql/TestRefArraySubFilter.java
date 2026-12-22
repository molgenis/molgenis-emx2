package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.not;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;

class TestRefArraySubFilter {

  private static final String SCHEMA_NAME = TestRefArraySubFilter.class.getSimpleName();
  private static final String ITEMS = "Items";
  private static final String HOLDERS = "Holders";
  private static final String SPECIAL = "SpecialHolders";
  private static final Pattern ID = Pattern.compile("\"id\": \"([^\"]+)\"");
  private static Database database;

  @BeforeAll
  static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME);
    Schema schema = database.createSchema(SCHEMA_NAME);
    schema.create(table(ITEMS, column("id").setPkey(), column("group")));
    schema.create(
        table(
            HOLDERS,
            column("id").setPkey(),
            column("items").setType(REF_ARRAY).setRefTable(ITEMS)));
    schema.create(table(SPECIAL).setInheritName(HOLDERS));
    List<Row> items = new ArrayList<>();
    IntStream.range(0, 300)
        .forEach(i -> items.add(row("id", "i" + i, "group", i < 3 ? "few" : "many")));
    schema.getTable(ITEMS).insert(items);
    schema
        .getTable(HOLDERS)
        .insert(
            row("id", "none"),
            row("id", "empty", "items", new String[0]),
            row("id", "few", "items", "i0"),
            row("id", "many", "items", "i250"),
            row("id", "both", "items", "i1,i299"));
    schema.getTable(SPECIAL).insert(row("id", "special", "items", "i2,i200"));
  }

  private static Filter itemsIn(String group) {
    return f("items", f("group", EQUALS, group));
  }

  @ParameterizedTest
  @CsvSource({
    "few, 'both,few,special'",
    "many, 'both,many,special'",
    "nothing, ''",
  })
  void selectsTheRowsThatHoldOneOfTheMatchingItems(String group, String expected) {
    assertEquals(expected, ids(HOLDERS, itemsIn(group)));
  }

  @ParameterizedTest
  @CsvSource({"few, special", "many, special"})
  void selectsRowsOfASubclassThroughAColumnOfItsParent(String group, String expected) {
    assertEquals(expected, ids(SPECIAL, itemsIn(group)));
  }

  @ParameterizedTest
  @CsvSource({
    "AND, 'both,special'",
    "OR, 'both,few,many,special'",
    "NOT, 'empty,few,none'",
  })
  void combinesWithOtherFilters(String operator, String expected) {
    Filter filter =
        switch (operator) {
          case "AND" -> and(itemsIn("few"), itemsIn("many"));
          case "OR" -> or(itemsIn("few"), itemsIn("many"));
          default -> not(itemsIn("many"));
        };
    assertEquals(expected, ids(HOLDERS, filter));
  }

  private static String ids(String tableName, Filter filter) {
    String json =
        database
            .getSchema(SCHEMA_NAME)
            .query(tableName)
            .select(s("id"))
            .where(filter)
            .retrieveJSON();
    return String.join(
        ",", ID.matcher(json).results().map(found -> found.group(1)).sorted().toList());
  }
}
