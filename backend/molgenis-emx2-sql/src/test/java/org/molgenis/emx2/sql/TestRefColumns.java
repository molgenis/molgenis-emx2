package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;

class TestRefColumns {

  private static final String SCHEMA_NAME = TestRefColumns.class.getSimpleName();
  private static final String PATIENT = "Patient";
  private static final String DOCTOR = "Doctor";
  private static final String VISIT = "Visit";

  private static Database db;

  @BeforeAll
  static void setup() {
    db = TestDatabaseFactory.getTestDatabase();
    Schema schema = db.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(PATIENT)
            .add(column("id").setPkey())
            .add(column("name"))
            .add(column("birthDate").setType(DATE)));
    schema.create(
        table(DOCTOR)
            .add(column("id").setPkey())
            .add(column("name"))
            .add(
                column("patient")
                    .setType(REF)
                    .setRefTable(PATIENT)
                    .setRefColumns("name", "birthDate")));
    schema.create(
        table(VISIT)
            .add(column("id").setPkey())
            .add(
                column("patient")
                    .setType(REF)
                    .setRefTable(PATIENT)
                    .setRefColumns("name", "birthDate")));
  }

  @Test
  void refColumnsSurviveReload() {
    db.clearCache();

    assertArrayEquals(
        new String[] {"name", "birthDate"}, meta(DOCTOR).getColumn("patient").getRefColumns());
    assertNull(meta(DOCTOR).getColumn("name").getRefColumns());
  }

  @Test
  void alterColumnChangesRefColumns() {
    meta(VISIT)
        .alterColumn(
            column("patient").setType(REF).setRefTable(PATIENT).setRefColumns("birthDate"));
    db.clearCache();

    assertArrayEquals(new String[] {"birthDate"}, meta(VISIT).getColumn("patient").getRefColumns());
  }

  private static TableMetadata meta(String tableName) {
    return db.getSchema(SCHEMA_NAME).getTable(tableName).getMetadata();
  }
}
