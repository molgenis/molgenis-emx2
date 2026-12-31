package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;

class VisibleMgFormTest {
  private static final String SCHEMA_NAME = VisibleMgFormTest.class.getSimpleName();
  private static Schema schema;

  @BeforeAll
  static void beforeAll() {
    Database database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
  }

  @Test
  void columnHiddenInFormKeepsValueOutsideForm() {
    Table patients =
        schema.create(
            table(
                "Patient",
                column("id").setPkey(),
                column("name"),
                column("registryCode").setVisible("!mg_form")));

    patients.insert(new Row().set("id", "p1").set("name", "Jan").set("registryCode", "R-001"));
    patients.update(
        new Row().set("id", "p1").set("name", "Jan Jansen").set("registryCode", "R-001"));

    Row patient = patients.query().retrieveRows().getFirst();
    assertEquals("Jan Jansen", patient.getString("name"));
    assertEquals("R-001", patient.getString("registryCode"));
  }

  @Test
  void columnShownOnlyInFormIsClearedOutsideForm() {
    Table doctors =
        schema.create(
            table(
                "Doctor",
                column("id").setPkey(),
                column("name"),
                column("formNote").setVisible("mg_form")));

    doctors.insert(new Row().set("id", "d1").set("name", "Smit").set("formNote", "note"));

    assertNull(doctors.query().retrieveRows().getFirst().getString("formNote"));
  }
}
