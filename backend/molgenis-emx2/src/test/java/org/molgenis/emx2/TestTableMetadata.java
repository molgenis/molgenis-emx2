package org.molgenis.emx2;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.Test;

class TestTableMetadata {
  @Test
  void testGetColumnsFromSubclasses() {
    SchemaMetadata s =
        new SchemaMetadata()
            .create(
                table("Person", column("name")),
                table("Employee", column("details").setType(ColumnType.HEADING), column("salary"))
                    .setInheritNames("Person"));

    List<Column> result = s.getTableMetadata("Person").getColumnsIncludingSubclasses();
    assertEquals(3, result.size());

    Column salary = result.get(2);
    assertEquals("salary", salary.getName());
    assertEquals("Employee", salary.getTableName());

    result = s.getTableMetadata("Person").getColumnsIncludingSubclassesExcludingHeadings();
    assertEquals(2, result.size());
  }

  @Test
  void validTableMetadataName() {
    assertAll(
        // valid: 1 or more legal characters
        () -> assertDoesNotThrow(() -> new TableMetadata("a")),
        // valid: a space
        () -> assertDoesNotThrow(() -> new TableMetadata("first name")),
        // valid: space & underscore but not next to each other
        () -> assertDoesNotThrow(() -> new TableMetadata("yet_another name")),
        // invalid: # should fail
        () -> assertThrows(MolgenisException.class, () -> new TableMetadata("#first name")),
        // invalid: '_ ' should fail
        () -> assertThrows(MolgenisException.class, () -> new TableMetadata("first_  name")),
        // invalid: ' _' not allowed
        () -> assertThrows(MolgenisException.class, () -> new TableMetadata("first   _name")),
        // invalid: ' _' & '_ ' should fail
        () -> assertThrows(MolgenisException.class, () -> new TableMetadata("first  _  name")),
        // invalid: ' _' & '_ ' should fail
        () -> assertThrows(MolgenisException.class, () -> new TableMetadata("first  __   name")),
        // invalid: ' _' & '_ ' should fail
        () -> assertThrows(MolgenisException.class, () -> new TableMetadata("aa    ____      ")),
        // valid: max length (= 31 characters) -> so it fits in Excel sheet names
        () -> assertDoesNotThrow(() -> new TableMetadata("a234567890123456789012345678901")),
        // invalid: too long (> 31 characters)
        () ->
            assertThrows(
                MolgenisException.class,
                () -> new TableMetadata("a2345678901234567890123456789012")));
  }

  @Test
  void testColumnsAreSortedByPosition() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(
        table(
            "T",
            column("c").setPosition(2),
            column("a").setPosition(0),
            column("b").setPosition(1)));

    List<String> names =
        schema.getTableMetadata("T").getColumns().stream().map(Column::getName).toList();

    assertEquals(List.of("a", "b", "c"), names);
  }

  @Test
  void testEqualPositionsFallBackToAlphabeticalOrder() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(
        table(
            "T",
            column("z").setPosition(1),
            column("a").setPosition(1),
            column("m").setPosition(1)));

    List<String> names =
        schema.getTableMetadata("T").getColumns().stream().map(Column::getName).toList();

    assertEquals(List.of("a", "m", "z"), names);
  }

  @Test
  void testSystemColumnsAreReturnedLast() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(table("T", column("mg_system").setPosition(0), column("regular").setPosition(1)));

    List<String> names =
        schema.getTableMetadata("T").getColumns().stream().map(Column::getName).toList();

    assertEquals(List.of("regular", "mg_system"), names);
  }

  @Test
  void testInheritedColumnsAreMergedAndSortedByPosition() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(
        table("Parent", column("name").setPosition(0), column("age").setPosition(2)),
        table("Employee", column("salary").setPosition(1)).setInheritNames("Parent"));

    List<String> names =
        schema.getTableMetadata("Employee").getColumns().stream().map(Column::getName).toList();

    assertEquals(List.of("name", "salary", "age"), names);
  }

  @Test
  void setInheritNamesWithItsOwnCurrentListDoesNotWipeParents() {
    TableMetadata table = new TableMetadata("Child").setInheritNames("P1", "P2");

    // re-applying a table's own (possibly unmodifiable) list back into itself must not clear it
    // out from under the read
    table.setInheritNames(table.getInheritNames());

    assertEquals(List.of("P1", "P2"), table.getInheritNames());
  }

  @Test
  void danglingParentGivesActionableMessage() {
    SchemaMetadata schema = new SchemaMetadata("test1");
    schema.create(table("Employee", column("salary")).setInheritNames("Contact"));

    TableMetadata employee = schema.getTableMetadata("Employee");
    MolgenisException exception =
        assertThrows(MolgenisException.class, employee::getNonInheritedColumns);

    assertEquals(
        "Table 'test1.Employee' cannot inherit table 'Contact': not found or permission denied. If the table lives in another schema, provide refSchema.",
        exception.getMessage());
  }

  @Test
  void namelessSchemaOmitsChildQualifierInsteadOfRenderingNull() {
    SchemaMetadata schema = new SchemaMetadata();
    schema.create(table("Employee", column("salary")).setInheritNames("Contact"));

    TableMetadata employee = schema.getTableMetadata("Employee");
    MolgenisException exception =
        assertThrows(MolgenisException.class, employee::getNonInheritedColumns);

    assertEquals(
        "Table 'Employee' cannot inherit table 'Contact': not found or permission denied. If the table lives in another schema, provide refSchema.",
        exception.getMessage());
  }

  @Test
  void tableWithoutLocalColumnsHasNoNonInheritedColumnsEvenWithUnresolvedParent() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(table("Employee").setInheritNames("Person"));

    assertEquals(List.of(), schema.getTableMetadata("Employee").getNonInheritedColumns());
  }

  @Test
  void crossSchemaParentInDetachedSchemaIsUnresolvedInsteadOfError() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(table("MyShape").setImportSchema("Other").setInheritNames("Shape"));

    TableMetadata myShape = schema.getTableMetadata("MyShape");

    assertTrue(myShape.getInheritedTables().isEmpty());
    assertNull(myShape.getColumn("name"));
    assertDoesNotThrow(() -> myShape.add(column("size")));
  }

  @Test
  void detachedSchemaResolvesParentAddedAfterItsChild() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    TableMetadata child = schema.create(table("Child").setInheritNames("Parent"));

    assertDoesNotThrow(() -> child.add(column("x")));

    schema.create(table("Parent", column("id")));

    assertEquals("Parent", child.getInheritedTables().get(0).getTableName());
    assertEquals("id", child.getColumn("id").getName());
  }

  @Test
  void unresolvableParentSchemaInDetachedSchemaReportsSchemaNotFound() {
    SchemaMetadata schema = new SchemaMetadata();
    schema.create(
        table("Employee", column("salary"))
            .setInheritNames("Contact")
            .setImportSchema("HT_Parent"));

    TableMetadata employee = schema.getTableMetadata("Employee");
    MolgenisException exception =
        assertThrows(MolgenisException.class, employee::getNonInheritedColumns);

    assertEquals(
        "Table 'Employee' cannot inherit table 'HT_Parent.Contact': schema HT_Parent not found or permission denied.",
        exception.getMessage());
  }

  @Test
  void rowLabelTemplateForSingleColumnKey() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(table("Resources", column("id").setType(ColumnType.STRING).setKey(1)));

    assertEquals("${id}", schema.getTableMetadata("Resources").getRowLabelTemplate());
  }

  @Test
  void rowLabelTemplateForCompositeKeyIncludingReference() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(table("Resources", column("id").setType(ColumnType.STRING).setKey(1)));
    schema.create(
        table(
            "Contacts",
            column("resource").setType(ColumnType.REF).setRefTable("Resources").setKey(1),
            column("name").setType(ColumnType.STRING).setKey(1)));

    assertEquals(
        "${resource.id} ${name}", schema.getTableMetadata("Contacts").getRowLabelTemplate());
  }

  @Test
  void rowLabelTemplateForKeyReferenceInSchemaWithoutName() {
    SchemaMetadata schema = new SchemaMetadata();
    schema.create(table("Resources", column("id").setType(ColumnType.STRING).setKey(1)));
    schema.create(
        table(
            "Contacts",
            column("resource").setType(ColumnType.REF).setRefTable("Resources").setKey(1),
            column("name").setType(ColumnType.STRING).setKey(1)));

    assertEquals(
        "${resource.id} ${name}", schema.getTableMetadata("Contacts").getRowLabelTemplate());
  }

  @Test
  void rowLabelTemplateUsesColumnIdentifiersNotNames() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(table("Resources", column("first id").setType(ColumnType.STRING).setKey(1)));
    schema.create(
        table(
            "Contacts",
            column("the resource").setType(ColumnType.REF).setRefTable("Resources").setKey(1),
            column("first name").setType(ColumnType.STRING).setKey(1)));

    assertEquals(
        "${theResource.firstId} ${firstName}",
        schema.getTableMetadata("Contacts").getRowLabelTemplate());
  }

  @Test
  void rowLabelTemplateForKeyReferenceThatCannotBeResolvedThrows() {
    SchemaMetadata schema = new SchemaMetadata();
    schema.create(
        table(
            "Contacts",
            column("resource")
                .setType(ColumnType.REF)
                .setRefSchemaName("Other")
                .setRefTable("Resources")
                .setKey(1),
            column("name").setType(ColumnType.STRING).setKey(1)));

    TableMetadata contacts = schema.getTableMetadata("Contacts");

    assertThrows(MolgenisException.class, contacts::getRowLabelTemplate);
  }

  @Test
  void rowLabelTemplateForTableWithoutPrimaryKeyIsEmpty() {
    SchemaMetadata schema = new SchemaMetadata("Schema");
    schema.create(table("Notes", column("text")));

    assertEquals("", schema.getTableMetadata("Notes").getRowLabelTemplate());
  }

  @Test
  void detachedTableRequireInheritedTableThrowsMolgenisExceptionNotNpe() {
    TableMetadata detached = table("Employee").setInheritName("Contact");

    MolgenisException exception =
        assertThrows(MolgenisException.class, detached::requireInheritedTable);

    assertTrue(exception.getMessage().contains("cannot inherit"));
  }

  @Test
  void detachedTableGetSchemaNameThrowsMolgenisException() {
    TableMetadata detached = table("Employee");

    assertThrows(MolgenisException.class, detached::getSchemaName);
  }

  @Test
  void testRetrieveColumnByIdentifier() {
    SchemaMetadata schema = new SchemaMetadata("schema name");

    // Columns that would result in an identical identifier are not allowed so do not need to be
    // validated.
    Column c1 = new Column("a colname");
    Column c2 = new Column("a colName");
    Column c3 = new Column("parent column");

    schema.create(
        table("parent table", c3), table("table name", c1, c2).setInheritNames("parent table"));

    TableMetadata table = schema.getTableMetadata("table name");

    assertAll(
        () -> assertEquals(c2, table.getColumnByIdentifier("aColName")),
        () -> assertEquals(c3, table.getColumnByIdentifier("parentColumn")));
  }

  @Test
  void dropColumn_primaryKey_throws() {
    TableMetadata t = table("Person", column("id").setPkey(), column("name"));
    MolgenisException e = assertThrows(MolgenisException.class, () -> t.dropColumn("id"));
    assertEquals("Remove column failed: Column is primary key", e.getMessage());
    assertNotNull(t.getColumn("id"));
  }

  @Test
  void dropColumn_regularColumn_isRemoved() {
    TableMetadata t = table("Person", column("id").setPkey(), column("name"));
    t.dropColumn("name");
    assertNull(t.getColumn("name"));
  }
}
