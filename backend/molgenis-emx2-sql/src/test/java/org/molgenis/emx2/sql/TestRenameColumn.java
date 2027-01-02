package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.STRING_ARRAY;
import static org.molgenis.emx2.ColumnType.TEXT;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;

class TestRenameColumn {
  private static final String SCHEMA_NAME = TestRenameColumn.class.getSimpleName();

  private static Schema schema;

  @BeforeEach
  void setUp() {
    Database database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table("Patient")
            .add(column("id").setPkey())
            .add(column("name"))
            .add(column("notes").setType(TEXT))
            .add(column("aliases").setType(STRING_ARRAY)));
    schema.create(table("Inpatient").setInheritName("Patient").add(column("ward")));
    schema.getTable("Patient").insert(new Row().set("id", "p1").set("name", "Ann"));
  }

  @Test
  void rowsCanBeChangedAfterRenamingAColumn() {
    Table patient = schema.getTable("Patient");
    patient.getMetadata().alterColumn("aliases", new Column("also_known_as").setType(STRING_ARRAY));

    patient.update(new Row().set("id", "p1").set("also_known_as", List.of("Annie")));
    patient.insert(new Row().set("id", "p2").set("also_known_as", List.of("Bob")));

    assertEquals(2, patient.retrieveRows().size());
  }

  @Test
  void rowsCanBeFoundByTheirNewValueAfterRenamingAColumn() {
    Table patient = schema.getTable("Patient");
    patient.getMetadata().alterColumn("notes", new Column("remarks").setType(TEXT));

    patient.update(new Row().set("id", "p1").set("remarks", "allergic to penicillin"));

    assertEquals(1, patient.search("penicillin").retrieveRows().size());
  }

  @Test
  void subclassRowsCanBeAddedAfterRenamingThePrimaryKey() {
    schema.getTable("Patient").getMetadata().alterColumn("id", column("patientId").setPkey());

    Table inpatient = schema.getTable("Inpatient");
    inpatient.insert(new Row().set("patientId", "p3").set("ward", "A"));

    assertEquals(1, inpatient.retrieveRows().size());
  }
}
