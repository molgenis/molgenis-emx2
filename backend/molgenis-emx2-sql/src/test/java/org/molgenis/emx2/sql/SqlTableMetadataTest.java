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
  void givenTitleDisplayOnFileColumn_whenCreatingTable_thenThrowNamingTableAndColumn() {
    Schema schema = TestDatabaseFactory.getTestDatabase().dropCreateSchema(SCHEMA_NAME);

    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () ->
                schema.create(
                    TableMetadata.table("fileTitle")
                        .add(
                            Column.column("attachment", ColumnType.FILE)
                                .setDisplay(ColumnDisplay.TITLE))));

    assertTrue(exception.getMessage().contains("fileTitle.attachment"), exception.getMessage());
    assertTrue(exception.getMessage().contains("FILE"), exception.getMessage());
    assertNull(schema.getTable("fileTitle"));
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

  @Test
  void givenRowPartDisplay_whenCreatingTable_thenAcceptedOnAnyColumnType() {
    Schema schema = TestDatabaseFactory.getTestDatabase().dropCreateSchema(SCHEMA_NAME);
    schema.create(TableMetadata.table("target").add(Column.column("id").setPkey()));
    schema.create(TableMetadata.table("terms").setTableType(TableType.ONTOLOGIES));

    Table table =
        schema.create(
            TableMetadata.table("rowParts")
                .add(Column.column("id").setPkey())
                .add(Column.column("text").setDisplay(ColumnDisplay.HIDDEN))
                .add(Column.column("count", ColumnType.INT).setDisplay(ColumnDisplay.TITLE))
                .add(
                    Column.column("term", ColumnType.ONTOLOGY)
                        .setRefTable("terms")
                        .setDisplay(ColumnDisplay.DETAIL))
                .add(
                    Column.column("link", ColumnType.REF)
                        .setRefTable("target")
                        .setDisplay(ColumnDisplay.HIDDEN)));

    assertEquals(ColumnDisplay.HIDDEN, table.getMetadata().getColumn("text").getDisplay());
    assertEquals(ColumnDisplay.TITLE, table.getMetadata().getColumn("count").getDisplay());
    assertEquals(ColumnDisplay.DETAIL, table.getMetadata().getColumn("term").getDisplay());
    assertEquals(ColumnDisplay.HIDDEN, table.getMetadata().getColumn("link").getDisplay());
  }

  private static Column flavour(String name, ColumnType type) {
    return Column.column(name, type).setRefTable("target").setDisplay(ColumnDisplay.LINKS);
  }
}
