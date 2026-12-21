package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;

class TestMigrateDropRefback {
  private static final String SCHEMA_NAME = TestMigrateDropRefback.class.getSimpleName();

  private static Schema schema;

  @BeforeEach
  void setUp() {
    Database database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    SchemaMetadata initial = new SchemaMetadata();
    initial.create(table("Hospital").add(column("name").setPkey()));
    initial.create(
        table("Doctor")
            .add(column("id").setPkey())
            .add(column("hospitals").setType(REF_ARRAY).setRefTable("Hospital")));
    initial
        .getTableMetadata("Hospital")
        .add(column("doctors").setType(REFBACK).setRefTable("Doctor").setRefBack("hospitals"));
    schema.migrate(initial);
  }

  @Test
  void dropsARefArrayTogetherWithItsRefback() {
    schema.migrate(change(hospitalDoctors().drop(), doctorHospitals().drop()));

    assertColumns("Hospital", "name");
    assertColumns("Doctor", "id");
  }

  @Test
  void dropsOnlyTheRefback() {
    schema.migrate(change(hospitalDoctors().drop(), doctorHospitals()));

    assertColumns("Hospital", "name");
    assertColumns("Doctor", "id", "hospitals");
  }

  @Test
  void dropsTheRefbackWithTheRefArrayItPointsTo() {
    schema.migrate(change(hospitalDoctors(), doctorHospitals().drop()));

    assertColumns("Hospital", "name");
    assertColumns("Doctor", "id");
  }

  private static Column hospitalDoctors() {
    return column("doctors")
        .setOldName("doctors")
        .setType(REFBACK)
        .setRefTable("Doctor")
        .setRefBack("hospitals");
  }

  private static Column doctorHospitals() {
    return column("hospitals").setOldName("hospitals").setType(REF_ARRAY).setRefTable("Hospital");
  }

  private static SchemaMetadata change(Column hospitalDoctors, Column doctorHospitals) {
    SchemaMetadata change = new SchemaMetadata();
    change.create(table("Hospital").add(column("name").setPkey()));
    change.create(table("Doctor").add(column("id").setPkey()).add(doctorHospitals));
    change.getTableMetadata("Hospital").add(hospitalDoctors);
    return change;
  }

  private static void assertColumns(String tableName, String... expected) {
    Database database = TestDatabaseFactory.getTestDatabase();
    List<String> names =
        database
            .getSchema(SCHEMA_NAME)
            .getTable(tableName)
            .getMetadata()
            .getNonInheritedColumns()
            .stream()
            .map(Column::getName)
            .filter(name -> !name.startsWith("mg_"))
            .toList();
    assertEquals(List.of(expected), names);
  }
}
