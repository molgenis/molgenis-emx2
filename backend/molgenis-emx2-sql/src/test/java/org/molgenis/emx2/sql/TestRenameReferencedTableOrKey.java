package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.TableMetadata.table;

import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;

class TestRenameReferencedTableOrKey {
  private static final String SCHEMA_NAME = TestRenameReferencedTableOrKey.class.getSimpleName();

  private Database database;
  private Schema schema;

  @BeforeEach
  void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    SchemaMetadata initial = new SchemaMetadata();
    initial.create(table("Hospital").add(column("name").setPkey()));
    initial.create(patient("Hospital"));
    schema.migrate(initial);
    schema.getTable("Hospital").insert(new Row().setString("name", "h1"));
  }

  @Test
  void renamingTheReferencedTableInAWholeSchemaSaveKeepsTheRefArrayWorking() {
    SchemaMetadata whole = new SchemaMetadata();
    whole.create(table("Clinic").setOldName("Hospital").add(column("name").setPkey()));
    whole.create(patient("Clinic"));
    schema.migrate(whole);

    assertRefArrayWorks("Clinic", "name");
  }

  @Test
  void renamingTheReferencedTableAloneKeepsTheRefArrayWorking() {
    SchemaMetadata changes = new SchemaMetadata();
    changes.create(table("Clinic").setOldName("Hospital").add(column("name").setPkey()));
    schema.migrate(changes);

    assertRefArrayWorks("Clinic", "name");
  }

  @Test
  void renamingTheReferencedKeyInAWholeSchemaSaveKeepsTheRefArrayWorking() {
    SchemaMetadata whole = new SchemaMetadata();
    whole.create(table("Hospital").add(column("code").setOldName("name").setPkey()));
    whole.create(patient("Hospital"));
    schema.migrate(whole);

    assertRefArrayWorks("Hospital", "code");
  }

  @Test
  void renamingTheReferencedKeyAloneKeepsTheRefArrayWorking() {
    SchemaMetadata changes = new SchemaMetadata();
    changes.create(table("Hospital").add(column("code").setOldName("name").setPkey()));
    schema.migrate(changes);

    assertRefArrayWorks("Hospital", "code");
  }

  @Test
  void renamingTheReferencedKeyKeepsTheRefWorking() {
    SchemaMetadata withRef = new SchemaMetadata();
    withRef.create(
        table("Visit")
            .add(column("id").setPkey())
            .add(column("hospital").setType(REF).setRefTable("Hospital")));
    schema.migrate(withRef);
    SchemaMetadata rename = new SchemaMetadata();
    rename.create(table("Hospital").add(column("code").setOldName("name").setPkey()));
    schema.migrate(rename);

    Schema current = database.getSchema(SCHEMA_NAME);
    assertDoesNotThrow(
        () ->
            current
                .getTable("Visit")
                .insert(new Row().setString("id", "v1").setString("hospital", "h1")));
    assertForeignKeyRefusal(
        () ->
            current
                .getTable("Visit")
                .insert(new Row().setString("id", "v2").setString("hospital", "unknown")));
  }

  @Test
  void renamingTheReferencedTableKeepsTheRefConstraintNameCurrent() {
    SchemaMetadata withRef = new SchemaMetadata();
    withRef.create(
        table("Visit")
            .add(column("id").setPkey())
            .add(column("hospital").setType(REF).setRefTable("Hospital")));
    schema.migrate(withRef);
    SchemaMetadata rename = new SchemaMetadata();
    rename.create(table("Clinic").setOldName("Hospital").add(column("name").setPkey()));
    schema.migrate(rename);

    SchemaMetadata retype = new SchemaMetadata();
    retype.create(
        table("Visit")
            .add(column("id").setPkey())
            .add(column("hospital").setType(ColumnType.STRING)));
    schema.migrate(retype);

    assertDoesNotThrow(
        () ->
            database
                .getSchema(SCHEMA_NAME)
                .getTable("Visit")
                .insert(new Row().setString("id", "v1").setString("hospital", "not a key")));
  }

  @Test
  void renamingTheReferencedTableRepairsAForeignKeyStillNamedAfterAnOlderTableName() {
    SchemaMetadata withRef = new SchemaMetadata();
    withRef.create(
        table("Visit")
            .add(column("id").setPkey())
            .add(column("hospital").setType(REF).setRefTable("Hospital")));
    schema.migrate(withRef);
    ((SqlDatabase) database)
        .getJooq()
        .execute(
            "ALTER TABLE {0} RENAME CONSTRAINT {1} TO {2}",
            DSL.name(SCHEMA_NAME, "Visit"),
            DSL.name("Visit.hospital REFERENCES Hospital"),
            DSL.name("Visit.hospital REFERENCES Legacy"));

    SchemaMetadata rename = new SchemaMetadata();
    rename.create(table("Clinic").setOldName("Hospital").add(column("name").setPkey()));
    schema.migrate(rename);

    Schema current = database.getSchema(SCHEMA_NAME);
    assertForeignKeyRefusal(
        () ->
            current
                .getTable("Visit")
                .insert(new Row().setString("id", "v1").setString("hospital", "unknown")));
    SchemaMetadata retype = new SchemaMetadata();
    retype.create(
        table("Visit")
            .add(column("id").setPkey())
            .add(column("hospital").setType(ColumnType.STRING)));
    schema.migrate(retype);
    assertDoesNotThrow(
        () ->
            database
                .getSchema(SCHEMA_NAME)
                .getTable("Visit")
                .insert(new Row().setString("id", "v2").setString("hospital", "not a key")));
  }

  @Test
  void renamingTheKeyOfARootTableKeepsRefArraysToItsSubclassWorking() {
    Schema inherited = database.dropCreateSchema(SCHEMA_NAME + "_subclass");
    SchemaMetadata initial = new SchemaMetadata();
    initial.create(table("Organisation").add(column("name").setPkey()));
    initial.create(table("Hospital").setInheritName("Organisation"));
    initial.create(patient("Hospital"));
    inherited.migrate(initial);
    inherited.getTable("Hospital").insert(new Row().setString("name", "h1"));

    SchemaMetadata rename = new SchemaMetadata();
    rename.create(table("Organisation").add(column("code").setOldName("name").setPkey()));
    inherited.migrate(rename);

    Schema current = database.getSchema(SCHEMA_NAME + "_subclass");
    assertDoesNotThrow(
        () ->
            current
                .getTable("Patient")
                .insert(new Row().setString("id", "p1").setStringArray("hospitals", "h1")));
    assertForeignKeyRefusal(
        () ->
            current
                .getTable("Patient")
                .insert(new Row().setString("id", "p2").setStringArray("hospitals", "unknown")));
    assertForeignKeyRefusal(
        () -> current.getTable("Hospital").delete(new Row().setString("code", "h1")));
  }

  private static TableMetadata patient(String hospitalTable) {
    return table("Patient")
        .add(column("id").setPkey())
        .add(column("hospitals").setType(REF_ARRAY).setRefTable(hospitalTable));
  }

  private void assertRefArrayWorks(String hospitalTable, String hospitalKey) {
    Schema current = database.getSchema(SCHEMA_NAME);
    assertDoesNotThrow(
        () ->
            current
                .getTable("Patient")
                .insert(new Row().setString("id", "p1").setStringArray("hospitals", "h1")));
    assertForeignKeyRefusal(
        () ->
            current
                .getTable("Patient")
                .insert(new Row().setString("id", "p2").setStringArray("hospitals", "unknown")));
    assertForeignKeyRefusal(
        () -> current.getTable(hospitalTable).delete(new Row().setString(hospitalKey, "h1")));
  }

  private static void assertForeignKeyRefusal(Executable action) {
    MolgenisException refusal = assertThrows(MolgenisException.class, action);
    assertTrue(
        refusal.getMessage().contains("foreign key"),
        () -> "expected a foreign key refusal, got: " + refusal.getMessage());
  }
}
