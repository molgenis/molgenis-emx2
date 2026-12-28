package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Schema;

/** The order holds the items (a,1) and (b,2), so no order holds (a,2) or (b,1) */
class TestRefBackToCompositeKey {
  private static final String SCHEMA_NAME = TestRefBackToCompositeKey.class.getSimpleName();
  private static final String ITEMS = "Items";
  private static final String ORDERS = "Orders";
  private static final Filter IN_THE_ORDER = f("orders", f("id", EQUALS, "o1"));

  private static Schema schema;

  @BeforeAll
  static void setUp() {
    Database database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(table(ITEMS, column("x").setPkey(), column("y").setPkey()));
    schema.create(
        table(
            ORDERS, column("id").setPkey(), column("items").setType(REF_ARRAY).setRefTable(ITEMS)));
    schema
        .getTable(ITEMS)
        .getMetadata()
        .add(column("orders").setType(REFBACK).setRefTable(ORDERS).setRefBack("items"));
    schema
        .getTable(ITEMS)
        .insert(
            row("x", "a", "y", "1"),
            row("x", "a", "y", "2"),
            row("x", "b", "y", "1"),
            row("x", "b", "y", "2"));
    schema.getTable(ORDERS).insert(row("id", "o1", "items.x", "a,b", "items.y", "1,2"));
  }

  @Test
  void selectedRefBackHoldsOnlyTheRowsWithTheWholeKey() {
    assertEquals(
        "{\"Items\": [{\"x\": \"a\", \"y\": \"1\", \"orders\": [{\"id\": \"o1\"}]},"
            + " {\"x\": \"a\", \"y\": \"2\", \"orders\": null},"
            + " {\"x\": \"b\", \"y\": \"1\", \"orders\": null},"
            + " {\"x\": \"b\", \"y\": \"2\", \"orders\": [{\"id\": \"o1\"}]}]}",
        schema.query(ITEMS).select(s("x"), s("y"), s("orders", s("id"))).retrieveJSON());
  }

  @Test
  void filterOnTheRefBackMatchesTheWholeKey() {
    assertEquals(
        "{\"Items\": [{\"x\": \"a\", \"y\": \"1\"}, {\"x\": \"b\", \"y\": \"2\"}]}",
        schema.query(ITEMS).select(s("x"), s("y")).where(IN_THE_ORDER).retrieveJSON());
  }

  @Test
  void cubeCountsTheWholeKey() {
    assertEquals(
        "{\"Items_cube\":[{\"_count\":2}]}",
        schema.cube(ITEMS).select(s("_count")).where(IN_THE_ORDER).retrieveJSON());
  }
}
