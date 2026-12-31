package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;

class JavascriptContextBuilderTest {

  private static Schema schema;
  private static Database database;

  @BeforeAll
  static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(JavascriptContextBuilderTest.class.getSimpleName());
    schema.create(table("Category", column("id", ColumnType.INT).setPkey()));
    schema.create(
        table(
            "Item",
            column("id").setPkey(),
            column("category").setType(ColumnType.REF).setRefTable("Category"),
            column("tags").setType(ColumnType.REF_ARRAY).setRefTable("Category")));
  }

  @Test
  void testArrayConversionToMap() {
    List<Column> columns = List.of(column("STRING array", ColumnType.STRING_ARRAY));
    Row row = row("STRING array", "aa,bb");

    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, columns, row);

    assertAll(
        () -> assertEquals(Set.of("sTRINGArray", "mg_form"), context.keySet()),
        () ->
            assertEquals(
                List.of("aa", "bb"), Arrays.asList((String[]) context.get("sTRINGArray"))));
  }

  @Test
  void testEmptyPlainArrayMapsToEmptyArray() {
    List<Column> columns = List.of(column("STRING array", ColumnType.STRING_ARRAY));
    Row row = row();

    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, columns, row);

    assertAll(
        () -> assertNotNull(context.get("sTRINGArray")),
        () -> assertEquals(0, ((Object[]) context.get("sTRINGArray")).length));
  }

  @Test
  void testScalarColumnMapsToIdentifier() {
    List<Column> columns = List.of(column("first name", ColumnType.STRING));
    Row row = row("first name", "Alice");

    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, columns, row);

    assertEquals("Alice", context.get("firstName"));
  }

  @Test
  void testFileColumnIsExcludedFromContext() {
    List<Column> columns = List.of(column("profile image", ColumnType.FILE));
    Row row = row();

    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, columns, row);

    assertFalse(context.containsKey("profileImage"));
  }

  @Test
  void testNullValueIsPresentInContext() {
    List<Column> columns = List.of(column("count", ColumnType.INT));
    Row row = row();

    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, columns, row);

    assertTrue(context.containsKey("count"));
    assertNull(context.get("count"));
  }

  @Test
  void testEmptyColumnListYieldsOnlyMgForm() {
    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, List.of(), row());

    assertEquals(Map.of("mg_form", false), context);
  }

  @Test
  void testRefColumnProducesNestedMap() {
    Column column = schema.getTable("Item").getMetadata().getColumn("category");
    Row row = row("category", 42);

    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, List.of(column), row);

    assertInstanceOf(Map.class, context.get("category"));
    assertEquals(42, ((Map<?, ?>) context.get("category")).get("id"));
  }

  @Test
  void testRefArrayColumnProducesListOfMaps() {
    Column column = schema.getTable("Item").getMetadata().getColumn("tags");
    Row row = row("tags", "1,2,3");

    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, List.of(column), row);

    assertInstanceOf(List.class, context.get("tags"));
    List<?> list = (List<?>) context.get("tags");
    assertAll(
        () -> assertEquals(3, list.size()),
        () -> assertEquals(1, ((Map<?, ?>) list.get(0)).get("id")),
        () -> assertEquals(2, ((Map<?, ?>) list.get(1)).get("id")),
        () -> assertEquals(3, ((Map<?, ?>) list.get(2)).get("id")));
  }

  @Test
  void testEmptyStringMapsToNull() {
    Column column = schema.getTable("Item").getMetadata().getColumn("tags");
    Row row = row("tags", "");

    Map<String, Object> context = JavascriptContextBuilder.fromRow(database, List.of(column), row);
    Map<String, Object> tags = new HashMap<>();
    tags.put("tags", new ArrayList<>());
    tags.put("mg_form", false);
    assertEquals(tags, context);
  }
}
