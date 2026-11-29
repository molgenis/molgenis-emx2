package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;

class TestCaseOnlyIdentifierClash {

  private static Schema schema;

  @BeforeAll
  static void setup() {
    Database db = TestDatabaseFactory.getTestDatabase();
    schema = db.dropCreateSchema(TestCaseOnlyIdentifierClash.class.getSimpleName());
  }

  @Test
  void addColumnDifferingOnlyInCase_isRefused() {
    Table table = schema.create(table("addColumn", column("id").setPkey(), column("patientID")));

    assertThrows(MolgenisException.class, () -> table.getMetadata().add(column("patientId")));
  }

  @Test
  void renameColumnToNameDifferingOnlyInCase_isRefused() {
    Table table =
        schema.create(
            table("alterColumn", column("id").setPkey(), column("patientID"), column("other")));

    assertThrows(
        MolgenisException.class,
        () -> table.getMetadata().alterColumn("other", column("patientId")));
  }

  @Test
  void modelUploadWithColumnsDifferingOnlyInCase_isRefused() {
    SchemaMetadata model = new SchemaMetadata();
    model.create(
        table("uploadColumns", column("id").setPkey(), column("patientID"), column("patientId")));

    assertThrows(MolgenisException.class, () -> schema.migrate(model));
  }

  @Test
  void oneTableCreateWithColumnsDifferingOnlyInCase_isRefused() {
    assertThrows(
        MolgenisException.class,
        () ->
            schema.create(
                table(
                    "createColumns",
                    column("id").setPkey(),
                    column("patientID"),
                    column("patientId"))));
  }

  @Test
  void createTableDifferingOnlyInCase_isRefused() {
    schema.create(table("patientID", column("id").setPkey()));

    assertThrows(
        MolgenisException.class, () -> schema.create(table("patientId", column("id").setPkey())));
  }

  @Test
  void renameTableToNameDifferingOnlyInCase_isRefused() {
    schema.create(table("renameTarget", column("id").setPkey()));
    Table other = schema.create(table("renameSource", column("id").setPkey()));

    assertThrows(MolgenisException.class, () -> other.getMetadata().alterName("renametarget"));
  }

  @Test
  void modelUploadWithTablesDifferingOnlyInCase_isRefused() {
    SchemaMetadata model = new SchemaMetadata();
    model.create(table("uploadTableID", column("id").setPkey()));
    model.create(table("uploadTableId", column("id").setPkey()));

    assertThrows(MolgenisException.class, () -> schema.migrate(model));
  }

  @Test
  void oneTableCreateOfSubclassWithColumnDifferingOnlyInCaseFromInherited_isRefused() {
    schema.create(table("inheritParent", column("id").setPkey(), column("age")));

    assertThrows(
        MolgenisException.class,
        () -> schema.create(table("inheritChild", column("Age")).setInheritName("inheritParent")));
  }
}
