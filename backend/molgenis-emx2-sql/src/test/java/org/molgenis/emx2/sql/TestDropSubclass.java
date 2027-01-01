package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.*;

/** Amphibian extends Swimmer and Runner, which both extend Animal. */
class TestDropSubclass {
  private static final String SCHEMA_NAME = TestDropSubclass.class.getSimpleName();
  private static final String API = "api";

  private static Database database;
  private Schema schema;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  @BeforeEach
  void beforeEach() {
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(table("Animal", column("name").setPkey()));
    schema.create(table("Swimmer", column("depth")).setInheritNames("Animal"));
    schema.create(table("Runner", column("speed")).setInheritNames("Animal"));
    schema.create(table("Amphibian").setInheritNames("Swimmer", "Runner"));
  }

  private void drop(String path, String... tableNames) {
    if (API.equals(path)) {
      List.of(tableNames).forEach(schema::dropTable);
      return;
    }
    SchemaMetadata change = new SchemaMetadata();
    for (String tableName : tableNames) {
      TableMetadata dropped = table(tableName);
      dropped.setInheritNames(
          schema
              .getMetadata()
              .getTableMetadata(tableName)
              .getInheritNames()
              .toArray(String[]::new));
      dropped.drop();
      change.create(dropped);
    }
    schema.migrate(change);
  }

  private static List<String> tableNames() {
    return List.copyOf(database.getSchema(SCHEMA_NAME).getTableNames());
  }

  @ParameterizedTest
  @ValueSource(strings = {API, "migrate"})
  void dropOfASubclassThatHoldsRowsIsRefused(String path) {
    schema.getTable("Amphibian").insert(row("name", "frog"));

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> drop(path, "Amphibian"));

    assertTrue(
        refused.getMessage().contains("Cannot drop table 'Amphibian'"), refused.getMessage());
    assertTrue(tableNames().contains("Amphibian"));
    assertEquals(1, database.getSchema(SCHEMA_NAME).getTable("Amphibian").retrieveRows().size());
  }

  @ParameterizedTest
  @ValueSource(strings = {API, "migrate"})
  void aSubclassWithoutRowsCanBeDroppedWhileItsParentsHoldRows(String path) {
    schema.getTable("Animal").insert(row("name", "snail"));
    schema.getTable("Swimmer").insert(row("name", "trout"));

    drop(path, "Amphibian");

    assertFalse(tableNames().contains("Amphibian"));
  }

  @Test
  void oneMigrationCanDropARootWithItsSubclassesAndTheirRows() {
    schema.getTable("Amphibian").insert(row("name", "frog"));

    drop("migrate", "Animal", "Swimmer", "Runner", "Amphibian");

    assertEquals(List.of(), tableNames());
  }

  @Test
  void droppingParentAndSubclassIsRefusedWhenTheRowsStayInTheRoot() {
    schema.getTable("Amphibian").insert(row("name", "frog"));

    assertThrows(MolgenisException.class, () -> drop("migrate", "Swimmer", "Runner", "Amphibian"));

    assertEquals(4, tableNames().size(), Arrays.toString(tableNames().toArray()));
  }
}
