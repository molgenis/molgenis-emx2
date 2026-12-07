package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.*;

class TestChangelogPermissions {

  private static final String SCHEMA_NAME = TestChangelogPermissions.class.getSimpleName();
  private static final String NURSE_ROLE = "Nurse";
  private static final Username NURSE = new Username("changelog_nurse");

  private static Database database;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    if (!database.hasUser(NURSE)) {
      database.addUser(NURSE);
    }
  }

  @BeforeEach
  void setUp() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(table("Hospital").add(column("name").setPkey()).add(column("city")));
    schema.create(
        table("Patient")
            .add(column("id").setPkey())
            .add(column("name"))
            .add(column("hospital").setType(REF).setRefTable("Hospital")));
    schema.getMetadata().setSetting(Constants.IS_CHANGELOG_ENABLED, Boolean.TRUE.toString());
  }

  @AfterEach
  void becomeAdmin() {
    database.becomeAdmin();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void customRoleUserWithoutViewerRightsCanWriteWhenChangelogEnabled(boolean isRowLevel) {
    Schema adminSchema = database.getSchema(SCHEMA_NAME);
    adminSchema.createRole(NURSE_ROLE);
    for (String tableName : List.of("Hospital", "Patient")) {
      adminSchema.grant(
          NURSE_ROLE,
          new TablePermission(tableName)
              .select(true)
              .insert(true)
              .update(true)
              .delete(true)
              .rowLevel(isRowLevel));
    }
    adminSchema.addMember(NURSE, NURSE_ROLE);

    database.setActiveUser(NURSE);
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.getTable("Hospital").insert(new Row().set("name", "UMCG").set("city", "Groningen"));
    schema
        .getTable("Patient")
        .insert(new Row().set("id", "p1").set("name", "Ann").set("hospital", "UMCG"));
    schema.getTable("Patient").update(new Row().set("id", "p1").set("name", "Anne"));

    database.becomeAdmin();
    List<Change> changes = database.getSchema(SCHEMA_NAME).getChanges(10);
    assertEquals(3, changes.size());
    assertEquals(
        List.of("MG_USER_" + NURSE.value()),
        changes.stream().map(Change::userId).distinct().toList());
  }
}
