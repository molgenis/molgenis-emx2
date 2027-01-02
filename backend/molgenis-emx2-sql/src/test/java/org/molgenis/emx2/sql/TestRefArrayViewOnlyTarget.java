package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;

class TestRefArrayViewOnlyTarget {
  private static final String SCHEMA_NAME = TestRefArrayViewOnlyTarget.class.getSimpleName();
  private static final String HOSPITAL = "Hospital";
  private static final String PATIENT = "Patient";
  private static final String ROLE = "PatientEditor";
  private static final Username EDITOR = new Username("trvot_patient_editor");

  private static Database database;

  @BeforeAll
  static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    if (!database.hasUser(EDITOR)) {
      database.addUser(EDITOR);
    }
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(table(HOSPITAL).add(column("name").setPkey()));
    schema.create(
        table(PATIENT)
            .add(column("id").setPkey())
            .add(column("hospitals").setType(REF_ARRAY).setRefTable(HOSPITAL)));
    schema.getTable(HOSPITAL).insert(new Row().setString("name", "h1"));

    schema.createRole(ROLE);
    schema.grant(ROLE, new TablePermission(HOSPITAL).select(true));
    schema.grant(ROLE, new TablePermission(PATIENT).select(true).insert(true).update(true));
    schema.addMember(EDITOR, ROLE);
  }

  @Test
  void aUserWhoOnlyViewsTheTargetTableSavesARefArrayIntoIt() {
    database.setActiveUser(EDITOR);
    database
        .getSchema(SCHEMA_NAME)
        .getTable(PATIENT)
        .insert(new Row().setString("id", "p1").setStringArray("hospitals", "h1"));

    database.becomeAdmin();
    List<Row> patients = database.getSchema(SCHEMA_NAME).getTable(PATIENT).retrieveRows();
    assertEquals(1, patients.size());
    assertEquals(List.of("h1"), List.of(patients.get(0).getStringArray("hospitals")));
  }
}
