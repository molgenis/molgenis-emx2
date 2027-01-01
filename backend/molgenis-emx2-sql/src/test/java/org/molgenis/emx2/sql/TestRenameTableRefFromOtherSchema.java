package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;

class TestRenameTableRefFromOtherSchema {
  private static final String SCHEMA_NAME = TestRenameTableRefFromOtherSchema.class.getSimpleName();
  private static final String REFERRING_SCHEMA_NAME = SCHEMA_NAME + "_from";

  private static Database database;

  @BeforeAll
  static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(REFERRING_SCHEMA_NAME);
    Schema target = database.dropCreateSchema(SCHEMA_NAME);
    target.create(table("Hospital").add(column("name").setPkey()));
    target.getTable("Hospital").insert(new Row().setString("name", "h1"));

    Schema referring = database.dropCreateSchema(REFERRING_SCHEMA_NAME);
    referring.create(
        table("Patient")
            .add(column("id").setPkey())
            .add(
                column("hospital")
                    .setType(REF)
                    .setRefSchemaName(SCHEMA_NAME)
                    .setRefTable("Hospital"))
            .add(
                column("hospitals")
                    .setType(REF_ARRAY)
                    .setRefSchemaName(SCHEMA_NAME)
                    .setRefTable("Hospital")));
  }

  @Test
  void renamingATableThatAnotherSchemaReferencesKeepsItsRefAndRefArrayWorking() {
    SchemaMetadata changes = new SchemaMetadata();
    changes.create(table("Clinic").setOldName("Hospital").add(column("name").setPkey()));
    database.getSchema(SCHEMA_NAME).migrate(changes);

    Schema referring = database.getSchema(REFERRING_SCHEMA_NAME);
    referring
        .getTable("Patient")
        .insert(new Row().setString("id", "p1").setString("hospital", "h1"));
    referring
        .getTable("Patient")
        .insert(new Row().setString("id", "p2").setStringArray("hospitals", "h1"));

    assertEquals(2, referring.getTable("Patient").retrieveRows().size());
  }
}
