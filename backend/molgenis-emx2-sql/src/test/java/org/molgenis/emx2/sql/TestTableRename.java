package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.Constants.MG_UPDATEDBY;
import static org.molgenis.emx2.Constants.MG_UPDATEDON;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.Username;

class TestTableRename {

  private static Database db;

  @BeforeAll
  static void setUp() {
    db = TestDatabaseFactory.getTestDatabase();
  }

  @Test
  void renamedTableStillAcceptsInsertsAndReads() {
    String schemaName = TestTableRename.class.getSimpleName() + "_plain";
    Schema schema = db.dropCreateSchema(schemaName);
    schema.create(table("Plain", column("name").setPkey(), column("size").setType(INT)));
    schema.getTable("Plain").insert(row("name", "before", "size", 1));

    schema.getMetadata().getTableMetadata("Plain").alterName("PlainRenamed");

    db.clearCache();
    Schema reloaded = db.getSchema(schemaName);
    assertNotNull(reloaded.getMetadata().getTableMetadata("PlainRenamed"));
    reloaded.getTable("PlainRenamed").insert(row("name", "after", "size", 2));
    assertEquals(2, reloaded.getTable("PlainRenamed").retrieveRows().size());
  }

  @Test
  void renamedInheritingChildStillAcceptsInsertsAndReads() {
    String schemaName = TestTableRename.class.getSimpleName() + "_child";
    Schema schema = db.dropCreateSchema(schemaName);
    schema.create(table("Shape", column("name").setPkey()));
    schema.create(table("MyShape", column("size").setType(INT)).setInheritName("Shape"));
    schema.getTable("MyShape").insert(row("name", "before", "size", 1));

    schema.getMetadata().getTableMetadata("MyShape").alterName("MyRenamedShape");

    db.clearCache();
    Schema reloaded = db.getSchema(schemaName);
    assertNotNull(reloaded.getMetadata().getTableMetadata("MyRenamedShape"));
    reloaded.getTable("MyRenamedShape").insert(row("name", "after", "size", 2));
    assertEquals(2, reloaded.getTable("MyRenamedShape").retrieveRows().size());
  }

  @Test
  void renamedTableStillSearchable() {
    String schemaName = TestTableRename.class.getSimpleName() + "_search";
    Schema schema = db.dropCreateSchema(schemaName);
    schema.create(table("Plain", column("name").setPkey(), column("size").setType(INT)));

    schema.getMetadata().getTableMetadata("Plain").alterName("PlainRenamed");

    db.clearCache();
    Schema reloaded = db.getSchema(schemaName);
    reloaded.getTable("PlainRenamed").insert(row("name", "findme", "size", 1));
    assertEquals(
        1, reloaded.getTable("PlainRenamed").query().search("findme").retrieveRows().size());
  }

  @Test
  void searchIndexIsRenamedSoATableCanBeCreatedUnderTheOldName() {
    String schemaName = TestTableRename.class.getSimpleName() + "_reuseoldname";
    Schema schema = db.dropCreateSchema(schemaName);
    schema.create(table("Plain", column("name"), column("size").setType(INT)));

    schema.getMetadata().getTableMetadata("Plain").alterName("PlainRenamed");

    db.clearCache();
    Schema reloaded = db.getSchema(schemaName);
    reloaded.create(table("Plain", column("code").setPkey()));

    reloaded.getTable("Plain").insert(row("code", "findme"));
    assertEquals(1, reloaded.getTable("Plain").query().search("findme").retrieveRows().size());
  }

  @Test
  void renamedSubclassRowsCanBeSavedThroughTheParentAndKeepTheirClassLocked() {
    String schemaName = TestTableRename.class.getSimpleName() + "_tableclass";
    Schema schema = db.dropCreateSchema(schemaName);
    createPersonWithEmployee(schema);
    schema.create(table("Student", column("school")).setInheritName("Person"));
    schema.getTable("Employee").insert(row("name", "Bob", "salary", 1));
    schema.getTable("Student").insert(row("name", "Sue", "school", "RUG"));
    Row bobBefore = personRow(schema, "Bob");
    Row sueBefore = personRow(schema, "Sue");

    schema.getMetadata().getTableMetadata("Employee").alterName("Worker");

    db.clearCache();
    Schema reloaded = db.getSchema(schemaName);
    Row bob = personRow(reloaded, "Bob");
    assertEquals(schemaName + ".Worker", bob.getString(MG_TABLECLASS));
    assertEquals(bobBefore.getString(MG_UPDATEDON), bob.getString(MG_UPDATEDON));
    assertEquals(bobBefore.getString(MG_UPDATEDBY), bob.getString(MG_UPDATEDBY));
    Row sue = personRow(reloaded, "Sue");
    assertEquals(sueBefore.getString(MG_TABLECLASS), sue.getString(MG_TABLECLASS));
    assertEquals(sueBefore.getString(MG_UPDATEDON), sue.getString(MG_UPDATEDON));

    reloaded
        .getTable("Person")
        .save(row("name", "Bob", MG_TABLECLASS, schemaName + ".Worker", "salary", 2));
    assertEquals(2, reloaded.getTable("Worker").retrieveRows().get(0).getInteger("salary"));

    assertClassChangeRefused(reloaded, "Bob", schemaName + ".Student");
  }

  @Test
  void renamedSubclassWithTwoParentsMovesItsRowsToTheNewName() {
    String schemaName = TestTableRename.class.getSimpleName() + "_diamond";
    Schema schema = db.dropCreateSchema(schemaName);
    createPersonWithEmployee(schema);
    schema.create(table("Student", column("school")).setInheritName("Person"));
    schema.create(table("Trainee", column("mentor")).setInheritNames("Employee", "Student"));
    schema.getTable("Trainee").insert(row("name", "Bob", "mentor", "Sue"));

    schema.getMetadata().getTableMetadata("Trainee").alterName("Intern");

    db.clearCache();
    Schema reloaded = db.getSchema(schemaName);
    assertEquals(schemaName + ".Intern", personRow(reloaded, "Bob").getString(MG_TABLECLASS));
    assertClassChangeRefused(reloaded, "Bob", schemaName + ".Employee");
  }

  @Test
  void renameOfSubclassWithRootInOtherSchemaLeavesSameNamedTableAlone() {
    String rootSchemaName = TestTableRename.class.getSimpleName() + "_crossRoot";
    String childSchemaName = TestTableRename.class.getSimpleName() + "_crossChild";
    db.dropSchemaIfExists(childSchemaName);
    Schema rootSchema = db.dropCreateSchema(rootSchemaName);
    createPersonWithEmployee(rootSchema);
    Schema childSchema = db.createSchema(childSchemaName);
    createEmployeeExtending(childSchema, rootSchemaName);
    rootSchema.getTable("Employee").insert(row("name", "Ann", "salary", 1));
    childSchema.getTable("Employee").insert(row("name", "Bob", "salary", 1));

    childSchema.getMetadata().getTableMetadata("Employee").alterName("Worker");

    db.clearCache();
    Schema reloaded = db.getSchema(rootSchemaName);
    assertEquals(childSchemaName + ".Worker", personRow(reloaded, "Bob").getString(MG_TABLECLASS));
    assertEquals(rootSchemaName + ".Employee", personRow(reloaded, "Ann").getString(MG_TABLECLASS));
  }

  @Test
  void managerWhoOnlyEditsTheRootSchemaCanRenameASubclass() {
    String rootSchemaName = TestTableRename.class.getSimpleName() + "_permRoot";
    String childSchemaName = TestTableRename.class.getSimpleName() + "_permChild";
    Username user = new Username(TestTableRename.class.getSimpleName() + "Manager");
    db.dropSchemaIfExists(childSchemaName);
    Schema rootSchema = db.dropCreateSchema(rootSchemaName);
    createPersonWithEmployee(rootSchema);
    Schema childSchema = db.createSchema(childSchemaName);
    createEmployeeExtending(childSchema, rootSchemaName);
    childSchema.getTable("Employee").insert(row("name", "Bob", "salary", 1));
    rootSchema.addMember(user, Privileges.EDITOR.toString());
    childSchema.addMember(user, Privileges.MANAGER.toString());

    db.setActiveUser(user);
    try {
      db.getSchema(childSchemaName).getMetadata().getTableMetadata("Employee").alterName("Worker");
      assertEquals(user, db.getActiveUsername());
    } finally {
      db.becomeAdmin();
    }

    db.clearCache();
    Row bob = personRow(db.getSchema(rootSchemaName), "Bob");
    assertEquals(childSchemaName + ".Worker", bob.getString(MG_TABLECLASS));
  }

  private static void createPersonWithEmployee(Schema schema) {
    schema.create(table("Person", column("name").setPkey()));
    schema.create(table("Employee", column("salary").setType(INT)).setInheritName("Person"));
  }

  private static void createEmployeeExtending(Schema schema, String rootSchemaName) {
    schema.create(
        table("Employee", column("salary").setType(INT))
            .setImportSchema(rootSchemaName)
            .setInheritName("Person"));
  }

  private static Row personRow(Schema schema, String name) {
    return schema.getTable("Person").retrieveRows().stream()
        .filter(person -> name.equals(person.getString("name")))
        .findFirst()
        .orElseThrow();
  }

  private static void assertClassChangeRefused(Schema schema, String name, String otherClass) {
    Table person = schema.getTable("Person");
    Row changed = row("name", name, MG_TABLECLASS, otherClass);
    MolgenisException refused = assertThrows(MolgenisException.class, () -> person.save(changed));
    assertTrue(
        refused.getMessage().contains("already exists in inherited table"), refused.getMessage());
  }
}
