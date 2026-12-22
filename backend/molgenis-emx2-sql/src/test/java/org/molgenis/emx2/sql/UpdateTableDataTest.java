package org.molgenis.emx2.sql;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Query.Option.INCLUDE_FILE_CONTENTS;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.TestResourceLoader.getFile;

import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;

class UpdateTableDataTest {

  private static final int MOLGENIS_PNG_SIZE = 37458;

  @Test
  void testUpdateTableData() {
    Table persons = createPersonsTable();

    persons.insert(Row.row("id", "p1", "name", "Joop", "age", 30));

    // verify initial data
    assertEquals(1, persons.retrieveRows().size());
    assertEquals("p1", persons.retrieveRows().getFirst().getString("id"));
    assertEquals("Joop", persons.retrieveRows().getFirst().getString("name"));
    assertEquals(30, persons.retrieveRows().getFirst().getInteger("age"));

    // update data, no name value is passed, so it should remain the same
    persons.update(Row.row("id", "p1", "age", 31));

    // verify updated data
    assertEquals(1, persons.retrieveRows().size());
    assertEquals("p1", persons.retrieveRows().getFirst().getString("id"));
    assertEquals("Joop", persons.retrieveRows().getFirst().getString("name"));
    assertEquals(31, persons.retrieveRows().getFirst().getInteger("age"));
  }

  @Test
  void testSaveTableData() {
    Table persons = createPersonsTable();

    persons.insert(Row.row("id", "p1", "name", "Joop", "age", 30));

    // verify initial data
    assertEquals(1, persons.retrieveRows().size());
    assertEquals("p1", persons.retrieveRows().getFirst().getString("id"));
    assertEquals("Joop", persons.retrieveRows().getFirst().getString("name"));
    assertEquals(30, persons.retrieveRows().getFirst().getInteger("age"));

    // save data
    persons.save(Row.row("id", "p1", "age", 31));

    // verify inserted data
    assertEquals(1, persons.retrieveRows().size());
    assertEquals("p1", persons.retrieveRows().getFirst().getString("id"));
    assertNull(persons.retrieveRows().getFirst().getString("name"));
    assertEquals(31, persons.retrieveRows().getFirst().getInteger("age"));
  }

  @Test
  void testUpdateTableDataWithRefColumn() {
    Table personTable = createTableWithRefColumn();

    // verify initial data
    assertEquals(1, personTable.retrieveRows().size());

    // make a column update
    personTable.update(Row.row("id", "p1", "age", 31));

    // verify updated data
    assertEquals(1, personTable.retrieveRows().size());
    assertEquals("red", personTable.retrieveRows().getFirst().getString("favoriteColor"));
    assertEquals(31, personTable.retrieveRows().getFirst().getInteger("age"));
  }

  @Test
  void testUpdateTableDataWithoutFileColumnKeepsFile() {
    Table personTable = createTableWithFileColumn();

    // verify initial data
    assertEquals(1, personTable.retrieveRows().size());

    // make a column update that does not mention the file column
    personTable.update(Row.row("id", "p1", "name", "Joop"));

    // verify updated data, the file should be untouched
    assertEquals(1, personTable.retrieveRows().size());
    Row updated = personTable.retrieveRows(INCLUDE_FILE_CONTENTS).getFirst();
    assertEquals("Joop", updated.getString("name"));
    assertEquals("molgenis.png", updated.getString("foto_filename"));
    assertEquals("png", updated.getString("foto_extension"));
    assertEquals(MOLGENIS_PNG_SIZE, updated.getInteger("foto_size"));
    assertEquals(MOLGENIS_PNG_SIZE, updated.getBinary("foto_contents").length);
  }

  @Test
  void testUpdateTableDataWithFileColumnReplacesFile() {
    Table personTable = createTableWithFileColumn();

    byte[] contents = "a replacement".getBytes(UTF_8);
    personTable.update(
        Row.row("id", "p1")
            .setBinary("foto", new BinaryFileWrapper("text/plain", "replacement.txt", contents)));

    // verify updated data, the file should be replaced
    assertEquals(1, personTable.retrieveRows().size());
    Row updated = personTable.retrieveRows(INCLUDE_FILE_CONTENTS).getFirst();
    assertEquals("replacement.txt", updated.getString("foto_filename"));
    assertEquals("txt", updated.getString("foto_extension"));
    assertEquals(contents.length, updated.getInteger("foto_size"));
    assertArrayEquals(contents, updated.getBinary("foto_contents"));
  }

  @Test
  void testUpdateTableDataOnInheritedTableKeepsRequiredParentColumn() {
    // setup
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema("UpdatePartialInheritedTable");
    schema.create(
        table("Person").add(column("id").setPkey()).add(column("email").setRequired(true)));
    Table employee =
        schema.create(
            table("Employee")
                .setInheritName("Person")
                .add(column("salary").setType(ColumnType.INT)));

    employee.insert(Row.row("id", "p1", "email", "known@example.com", "salary", 100));

    // update data, no email value is passed, so it should remain the same
    employee.update(Row.row("id", "p1", "salary", 200));

    assertEquals(1, employee.retrieveRows().size());
    assertEquals(200, employee.retrieveRows().getFirst().getInteger("salary"));
    assertEquals("known@example.com", employee.retrieveRows().getFirst().getString("email"));
  }

  @Test
  void testUpdateTableDataWithRefToCompositeKeyAsPkey() {
    Table employeeTable = createTableWithRefToCompositeKeyAsPkey();

    // verify initial data
    assertEquals(1, employeeTable.retrieveRows().size());

    // update data, no department value is passed, so it should remain the same
    employeeTable.update(
        Row.row("person.firstName", "Donald", "person.lastName", "Duck", "salary", 200));

    // verify updated data
    assertEquals(1, employeeTable.retrieveRows().size());
    Row updated = employeeTable.retrieveRows().getFirst();
    assertEquals("Donald", updated.getString("person.firstName"));
    assertEquals("Duck", updated.getString("person.lastName"));
    assertEquals("Sales", updated.getString("department"));
    assertEquals(200, updated.getInteger("salary"));
  }

  @Test
  void testUpdateTableDataWithRefToCompositeKey() {
    Table projectTable = createTableWithRefToCompositeKey();

    // update the ref to a composite key, no name value is passed, so it should remain the same
    projectTable.update(Row.row("id", "pr1", "lead.firstName", "Mickey", "lead.lastName", "Mouse"));

    // verify updated data
    assertEquals(1, projectTable.retrieveRows().size());
    Row updated = projectTable.retrieveRows().getFirst();
    assertEquals("Mickey", updated.getString("lead.firstName"));
    assertEquals("Mouse", updated.getString("lead.lastName"));
    assertEquals("Moon landing", updated.getString("name"));
  }

  @Test
  void testUpdateTableDataWithRefArrayToCompositeKey() {
    Table projectTable = createTableWithRefToCompositeKey();

    // update the ref_array to a composite key, no other values are passed, so they should remain
    projectTable.update(
        Row.row("id", "pr1")
            .setStringArray("members.firstName", "Donald", "Mickey")
            .setStringArray("members.lastName", "Duck", "Mouse"));

    // verify updated data
    assertEquals(1, projectTable.retrieveRows().size());
    Row updated = projectTable.retrieveRows().getFirst();
    assertArrayEquals(
        new String[] {"Donald", "Mickey"}, updated.getStringArray("members.firstName"));
    assertArrayEquals(new String[] {"Duck", "Mouse"}, updated.getStringArray("members.lastName"));
    assertEquals("Donald", updated.getString("lead.firstName"));
    assertEquals("Moon landing", updated.getString("name"));
  }

  @Test
  void testUpdateTableDataWithRefLinkToCompositeKey() {
    Table contactsTable = createTableWithRefLinkToCompositeKey();

    // update the ref with refLink, its 'resource' part is shared with the contact's own key
    contactsTable.update(Row.row("resource", "r1", "name", "Joop", "organisation", "rug"));

    // verify updated data
    assertEquals(1, contactsTable.retrieveRows().size());
    Row updated = contactsTable.retrieveRows().getFirst();
    assertEquals("r1", updated.getString("resource"));
    assertEquals("rug", updated.getString("organisation"));
    assertArrayEquals(new String[] {"umcg"}, updated.getStringArray("previousOrganisations"));
    assertEquals("joop@example.com", updated.getString("email"));
  }

  @Test
  void testUpdateTableDataWithRefArrayWithRefLinkToCompositeKey() {
    Table contactsTable = createTableWithRefLinkToCompositeKey();

    // update the ref_array with refLink, no other values are passed, so they should remain
    contactsTable.update(
        Row.row("resource", "r1", "name", "Joop")
            .setStringArray("previousOrganisations", "umcg", "rug"));

    // verify updated data
    assertEquals(1, contactsTable.retrieveRows().size());
    Row updated = contactsTable.retrieveRows().getFirst();
    assertArrayEquals(
        new String[] {"umcg", "rug"}, updated.getStringArray("previousOrganisations"));
    assertEquals("umcg", updated.getString("organisation"));
    assertEquals("joop@example.com", updated.getString("email"));
  }

  @Test
  void testUpdateTableDataWithAllColumnsAndRefLinkToCompositeKey() {
    Table contactsTable = createTableWithRefLinkToCompositeKey();

    // update all columns at once, as a form save does
    contactsTable.update(
        Row.row(
                "resource",
                "r1",
                "name",
                "Joop",
                "organisation",
                "rug",
                "email",
                "joop@rug.example.com")
            .setStringArray("previousOrganisations", "umcg"));

    // verify updated data
    assertEquals(1, contactsTable.retrieveRows().size());
    Row updated = contactsTable.retrieveRows().getFirst();
    assertEquals("rug", updated.getString("organisation"));
    assertArrayEquals(new String[] {"umcg"}, updated.getStringArray("previousOrganisations"));
    assertEquals("joop@rug.example.com", updated.getString("email"));
  }

  private Table createPersonsTable() {
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(this.getClass().getSimpleName());
    return schema.create(
        table("Person")
            .add(column("id").setPkey())
            .add(column("name"))
            .add(column("age").setType(ColumnType.INT)));
  }

  private Table createTableWithFileColumn() {
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(this.getClass().getSimpleName());
    Table personTable =
        schema.create(
            table("Person")
                .add(column("id").setPkey())
                .add(column("name"))
                .add(column("foto").setType(ColumnType.FILE)));

    personTable.insert(
        Row.row("id", "p1", "name", "Henk", "foto", getFile("testfiles/molgenis.png")));

    return personTable;
  }

  private Table createTableWithRefColumn() {
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(this.getClass().getSimpleName());
    Table colorsTable = schema.create(table("Colors").add(column("name").setPkey()));
    colorsTable.insert(Row.row("name", "red"), Row.row("name", "green"), Row.row("name", "blue"));
    Table personTable =
        schema.create(
            table("Person")
                .add(column("id").setPkey())
                .add(column("name"))
                .add(column("age").setType(ColumnType.INT))
                .add(
                    column("favoriteColor")
                        .setType(ColumnType.RADIO)
                        .setRefTable("Colors")
                        .setRequired(true)));

    personTable.insert(Row.row("id", "p1", "age", 30, "name", "Joop", "favoriteColor", "red"));

    return personTable;
  }

  private Table createTableWithRefToCompositeKeyAsPkey() {
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(this.getClass().getSimpleName());
    Table personTable =
        schema.create(
            table("Person").add(column("firstName").setPkey()).add(column("lastName").setPkey()));
    personTable.insert(
        Row.row("firstName", "Donald", "lastName", "Duck"),
        Row.row("firstName", "Mickey", "lastName", "Mouse"));
    Table employeeTable =
        schema.create(
            table("Employee")
                .add(column("person").setType(ColumnType.REF).setRefTable("Person").setPkey())
                .add(column("department"))
                .add(column("salary").setType(ColumnType.INT)));

    employeeTable.insert(
        Row.row(
            "person.firstName",
            "Donald",
            "person.lastName",
            "Duck",
            "department",
            "Sales",
            "salary",
            100));

    return employeeTable;
  }

  private Table createTableWithRefToCompositeKey() {
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(this.getClass().getSimpleName());
    Table personTable =
        schema.create(
            table("Person").add(column("firstName").setPkey()).add(column("lastName").setPkey()));
    personTable.insert(
        Row.row("firstName", "Donald", "lastName", "Duck"),
        Row.row("firstName", "Mickey", "lastName", "Mouse"));
    Table projectTable =
        schema.create(
            table("Project")
                .add(column("id").setPkey())
                .add(column("name"))
                .add(column("lead").setType(ColumnType.REF).setRefTable("Person"))
                .add(column("members").setType(ColumnType.REF_ARRAY).setRefTable("Person")));

    projectTable.insert(
        Row.row(
                "id",
                "pr1",
                "name",
                "Moon landing",
                "lead.firstName",
                "Donald",
                "lead.lastName",
                "Duck")
            .setStringArray("members.firstName", "Donald")
            .setStringArray("members.lastName", "Duck"));

    return projectTable;
  }

  @Test
  void testDropSchemaWithRefLinkToNonKeyRef() {
    Database database = TestDatabaseFactory.getTestDatabase();
    String schemaName = this.getClass().getSimpleName() + "DropRefLink";
    Schema schema = database.dropCreateSchema(schemaName);
    schema.create(table("Individuals").add(column("id").setPkey()));
    schema.create(
        table("Observations")
            .add(column("individual").setType(ColumnType.REF).setRefTable("Individuals").setPkey())
            .add(column("id").setPkey()));
    schema.create(
        table("Interpretations")
            .add(column("id").setPkey())
            .add(column("individual").setType(ColumnType.REF).setRefTable("Individuals"))
            .add(
                column("observation")
                    .setType(ColumnType.REF)
                    .setRefTable("Observations")
                    .setRefLink("individual")));

    database.dropSchema(schemaName);

    assertNull(database.getSchema(schemaName));
  }

  @Test
  void testInsertRefLinkToCompositeKeyWithAnAutoIdPart() {
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(this.getClass().getSimpleName() + "AutoIdPart");
    schema.create(table("Individuals").add(column("id").setPkey()));
    schema.create(table("Variants").add(column("id").setPkey()));
    schema.create(table("Samples").add(column("id").setType(ColumnType.AUTO_ID).setPkey()));
    schema.create(
        table("Observations")
            .add(column("individual").setType(ColumnType.REF).setRefTable("Individuals").setPkey())
            .add(column("variant").setType(ColumnType.REF).setRefTable("Variants").setPkey())
            .add(column("sample").setType(ColumnType.REF).setRefTable("Samples").setPkey()));
    Table interpretations =
        schema.create(
            table("Interpretations")
                .add(column("id").setType(ColumnType.AUTO_ID).setPkey())
                .add(column("individual").setType(ColumnType.REF).setRefTable("Individuals"))
                .add(
                    column("observation")
                        .setType(ColumnType.REF)
                        .setRefTable("Observations")
                        .setRefLink("individual")));
    schema.getTable("Individuals").insert(Row.row("id", "p1"));
    schema.getTable("Variants").insert(Row.row("id", "v1"));
    schema.getTable("Samples").insert(Row.row("id", "s1"));
    schema
        .getTable("Observations")
        .insert(Row.row("individual", "p1", "variant", "v1", "sample", "s1"));

    interpretations.insert(
        Row.row(
            "id",
            "i1",
            "individual",
            "p1",
            "observation.variant",
            "v1",
            "observation.sample",
            "s1"));

    assertEquals("s1", interpretations.retrieveRows().getFirst().getString("observation.sample"));
  }

  private Table createTableWithRefLinkToCompositeKey() {
    Database database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(this.getClass().getSimpleName());
    Table resourcesTable = schema.create(table("Resources").add(column("id").setPkey()));
    resourcesTable.insert(Row.row("id", "r1"));
    Table organisationsTable =
        schema.create(
            table("Organisations")
                .add(column("resource").setType(ColumnType.REF).setRefTable("Resources").setPkey())
                .add(column("id").setPkey()));
    organisationsTable.insert(
        Row.row("resource", "r1", "id", "umcg"), Row.row("resource", "r1", "id", "rug"));
    // 'organisation' and 'previousOrganisations' share their 'resource' key part with the contact
    Table contactsTable =
        schema.create(
            table("Contacts")
                .add(column("resource").setType(ColumnType.REF).setRefTable("Resources").setPkey())
                .add(column("name").setPkey())
                .add(
                    column("organisation")
                        .setType(ColumnType.REF)
                        .setRefTable("Organisations")
                        .setRefLink("resource"))
                .add(
                    column("previousOrganisations")
                        .setType(ColumnType.REF_ARRAY)
                        .setRefTable("Organisations")
                        .setRefLink("resource"))
                .add(column("email")));

    contactsTable.insert(
        Row.row(
                "resource",
                "r1",
                "name",
                "Joop",
                "organisation",
                "umcg",
                "email",
                "joop@example.com")
            .setStringArray("previousOrganisations", "umcg"));

    return contactsTable;
  }
}
