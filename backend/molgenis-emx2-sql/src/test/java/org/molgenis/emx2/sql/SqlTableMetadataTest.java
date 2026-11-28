package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;

class SqlTableMetadataTest {

  public static final String SCHEMA_NAME = SqlTableMetadataTest.class.getSimpleName();

  @Test
  void givenNonExistingColumn_whenDroppingNonExistentColumn_thenThrow() {
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    SqlTableMetadata table =
        (SqlTableMetadata) schema.create(TableMetadata.table("dropColumn")).getMetadata();

    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> table.dropColumn("non-existent"));
    assertEquals("Drop column non-existent failed: column does not exist", exception.getMessage());
  }

  @Test
  void givenDisplayOnStringColumn_whenCreatingTable_thenThrowNamingTableAndColumn() {
    Schema schema = TestDatabaseFactory.getTestDatabase().dropCreateSchema(SCHEMA_NAME);

    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () ->
                schema.create(
                    TableMetadata.table("displayTable")
                        .add(Column.column("shown").setDisplay(ColumnDisplay.CARDS))));

    assertTrue(exception.getMessage().contains("displayTable.shown"), exception.getMessage());
    assertNull(schema.getTable("displayTable"));
  }

  @Test
  void givenDisplayOnEachReferenceFlavour_whenCreatingTable_thenAcceptedExceptOntology() {
    Schema schema = TestDatabaseFactory.getTestDatabase().dropCreateSchema(SCHEMA_NAME);
    schema.create(TableMetadata.table("target").add(Column.column("id").setPkey()));

    Table table =
        schema.create(
            TableMetadata.table("flavours")
                .add(Column.column("id").setPkey())
                .add(flavour("select", ColumnType.SELECT))
                .add(flavour("radio", ColumnType.RADIO))
                .add(flavour("multiselect", ColumnType.MULTISELECT))
                .add(flavour("checkbox", ColumnType.CHECKBOX)));
    for (String name : new String[] {"select", "radio", "multiselect", "checkbox"}) {
      assertEquals(ColumnDisplay.LINKS, table.getMetadata().getColumn(name).getDisplay(), name);
    }

    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () ->
                schema.create(
                    TableMetadata.table("ontologyDisplay")
                        .add(flavour("term", ColumnType.ONTOLOGY))));
    assertTrue(exception.getMessage().contains("ontologyDisplay.term"), exception.getMessage());
  }

  private static Column flavour(String name, ColumnType type) {
    return Column.column(name, type).setRefTable("target").setDisplay(ColumnDisplay.LINKS);
  }
}
