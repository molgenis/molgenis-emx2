package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.sql.Migrations.executeMigrationFile;
import static org.molgenis.emx2.sql.Migrations.migration5addMgTableclassUpdateTrigger;

import java.util.Collections;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;

public class TestMigration {

  private static final String MIGRATION38_SCHEMA = TestMigration.class.getSimpleName() + "38";
  private static final Username MIGRATION38_USER = new Username("migration38_user");
  private static final Username MIGRATION38_MANAGER = new Username("migration38_manager");

  static Database database;

  @BeforeAll
  public static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  @Test
  @Tag("slow")
  @Tag("windowsFail")
  void testMigration2() {
    SqlDatabase database = (SqlDatabase) TestDatabaseFactory.getTestDatabase();
    database.dropCreateSchema("TestMigrations");

    DSLContext jooq = database.getJooq();

    // ensure no legacy roles exist from a previous test
    List<String> roles =
        jooq.selectFrom(name("pg_catalog", "pg_roles"))
            .where(field("rolname").like("MG_ROLE_TESTMIGRATIONS%"))
            .fetch()
            .getValues("rolname", String.class);
    Collections.reverse(roles);
    for (String role : roles) {
      jooq.execute("DROP ROLE {0}", name(role));
    }

    // in current MOLGENIS role would be MG_ROLE_TestMigrations
    assertEquals(
        1,
        jooq.selectFrom(name("pg_catalog", "pg_roles"))
            .where(field("rolname").eq("MG_ROLE_TestMigrations/Viewer"))
            .fetch()
            .size());

    // in previous MOLGENIS roles where uppercase, i.e. MG_ROLE_TEST_MIGRATIONS
    jooq.execute(
        "ALTER ROLE \"MG_ROLE_TestMigrations/Viewer\" RENAME TO \"MG_ROLE_TESTMIGRATIONS/Viewer\"");

    // verify
    assertEquals(
        0,
        jooq.selectFrom(name("pg_catalog", "pg_roles"))
            .where(field("rolname").eq("MG_ROLE_TestMigrations/Viewer"))
            .fetch()
            .size());
    assertEquals(
        1,
        jooq.selectFrom(name("pg_catalog", "pg_roles"))
            .where(field("rolname").eq("MG_ROLE_TESTMIGRATIONS/Viewer"))
            .fetch()
            .size());

    // run the migration
    executeMigrationFile(
        database,
        "migration2.sql",
        "database migration: role names are made case-sensitive matching schema names, to fix issue where roles where conflicting between schemas with same uppercase(name)");

    // should now be MG_ROLE_TestMigrations
    assertEquals(
        1,
        jooq.selectFrom(name("pg_catalog", "pg_roles"))
            .where(field("rolname").eq("MG_ROLE_TestMigrations/Viewer"))
            .fetch()
            .size());
    assertEquals(
        0,
        jooq.selectFrom(name("pg_catalog", "pg_roles"))
            .where(field("rolname").eq("MG_ROLE_TESTMIGRATIONS/Viewer"))
            .fetch()
            .size());

    // create test schema and run migration 5
    Schema testSchemm = database.dropCreateSchema(TestMigration.class.getSimpleName());
    testSchemm.getMetadata().create(table("pet", column("name").setPkey()));
    testSchemm.getMetadata().create(table("cat").setInheritNames("pet"));

    executeMigrationFile(
        database, "migration9.sql", "database migration: schema metadata visible for aggregator");

    executeMigrationFile(database, "migration10.sql", "add aggregator roles for all schemas");

    migration5addMgTableclassUpdateTrigger(database);

    executeMigrationFile(database, "migration22.sql", "test migration for deletion of refback");
  }

  @Test
  @Tag("slow")
  @Tag("windowsFail")
  void testMigration36AllowedValuesColumnIsVarcharArrayAndRerunIsHarmless() {
    SqlDatabase sqlDatabase = (SqlDatabase) TestDatabaseFactory.getTestDatabase();
    DSLContext jooq = sqlDatabase.getJooq();

    executeMigrationFile(sqlDatabase, "migration36.sql", "add column_metadata.allowedValues");

    assertEquals(
        "_varchar",
        jooq.resultQuery(
                "SELECT udt_name FROM information_schema.columns"
                    + " WHERE table_schema = 'MOLGENIS' AND table_name = 'column_metadata'"
                    + " AND column_name = 'allowedValues'")
            .fetch()
            .getValues("udt_name", String.class)
            .get(0));
  }

  @Test
  void migration37RestoresDroppedChangelogStampIndex() {
    Schema schema = database.dropCreateSchema("TestMigration37");
    schema.getMetadata().setSetting(Constants.IS_CHANGELOG_ENABLED, Boolean.TRUE.toString());
    DSLContext jooq = ((SqlDatabase) database).getJooq();
    jooq.execute("DROP INDEX \"TestMigration37\".mg_changelog_stamp_idx");
    String indexQuery =
        "SELECT 1 FROM pg_indexes WHERE schemaname = 'TestMigration37' AND indexname = 'mg_changelog_stamp_idx'";
    assertEquals(0, jooq.fetch(indexQuery).size());

    executeMigrationFile(database, "migration37.sql", "index mg_changelog on stamp");

    assertEquals(1, jooq.fetch(indexQuery).size());
  }

  @ParameterizedTest
  @ValueSource(strings = {"Exists", "Range", "Aggregator", "Count", "Viewer", "Editor"})
  void migration38RevokesChangelogReadFromSystemRolesBelowManager(String role) {
    Schema schema = createSchemaWithLoggedChange();
    schema.addMember(MIGRATION38_USER, role);

    assertMigration38RevokesChangelogRead();
  }

  @Test
  void migration38RevokesChangelogReadFromCustomRowLevelRole() {
    Schema schema = createSchemaWithLoggedChange();
    schema.createRole("Nurse");
    schema.grant("Nurse", new TablePermission("Patient").select(true).rowLevel(true));
    schema.addMember(MIGRATION38_USER, "Nurse");

    assertMigration38RevokesChangelogRead();
  }

  private static void assertMigration38RevokesChangelogRead() {
    grantChangelogReadLikeMigrations10And21And35();
    assertEquals(1, countChangesAs(MIGRATION38_USER));

    executeMigrationFile(database, "migration38.sql", "only Manager and up can read mg_changelog");

    assertThrows(DataAccessException.class, () -> countChangesAs(MIGRATION38_USER));
    assertEquals(1, countChangesAs(MIGRATION38_MANAGER));
  }

  /** The manager enables the changelog, so the table is owned by that user and not by admin. */
  private static Schema createSchemaWithLoggedChange() {
    database.becomeAdmin();
    for (Username user : List.of(MIGRATION38_USER, MIGRATION38_MANAGER)) {
      if (!database.hasUser(user)) {
        database.addUser(user);
      }
    }
    Schema schema = database.dropCreateSchema(MIGRATION38_SCHEMA);
    schema.create(table("Patient", column("id").setPkey()));
    schema.addMember(MIGRATION38_MANAGER, "Manager");
    try {
      database.setActiveUser(MIGRATION38_MANAGER);
      Schema managerSchema = database.getSchema(MIGRATION38_SCHEMA);
      managerSchema
          .getMetadata()
          .setSetting(Constants.IS_CHANGELOG_ENABLED, Boolean.TRUE.toString());
      managerSchema.getTable("Patient").insert(new Row().set("id", "p1"));
    } finally {
      database.becomeAdmin();
    }
    return database.getSchema(MIGRATION38_SCHEMA);
  }

  private static void grantChangelogReadLikeMigrations10And21And35() {
    for (String role : List.of("Aggregator", "Exists", "Member")) {
      ((SqlDatabase) database)
          .getJooq()
          .execute(
              "GRANT SELECT ON {0} TO {1}",
              name(MIGRATION38_SCHEMA, Constants.CHANGELOG_TABLE),
              name(Constants.MG_ROLE_PREFIX + MIGRATION38_SCHEMA + "/" + role));
    }
  }

  private static int countChangesAs(Username user) {
    try {
      database.setActiveUser(user);
      return ((SqlDatabase) database)
          .getJooq()
          .fetchCount(DSL.table(name(MIGRATION38_SCHEMA, Constants.CHANGELOG_TABLE)));
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void migration42GivesSubclassesTheRowPolicyOfANewDatabase() {
    Schema schema = database.dropCreateSchema("TestMigration42");
    schema.create(table("Sample", column("id").setPkey(), column("visit").setPkey()));
    schema.create(table("Biopsy").setInheritNames("Sample"));
    schema.create(table("SkinBiopsy").setInheritNames("Biopsy"));
    schema.createRole("Nurse");
    schema.grant("Nurse", new TablePermission("Sample").select(true).rowLevel(true));
    List<String> newPolicies = getRowPolicies("TestMigration42");
    assertEquals(3, newPolicies.size());

    for (String subclass : List.of("Biopsy", "SkinBiopsy")) {
      ((SqlDatabase) database)
          .getJooq()
          .execute(
              "ALTER POLICY mg_roles_row_match ON {0} USING ({1}) WITH CHECK ({1})",
              name("TestMigration42", subclass),
              DSL.condition(
                  "EXISTS (SELECT 1 FROM \"TestMigration42\".\"Sample\" AS root_row, unnest(root_row.mg_roles) AS role_name"
                      + " WHERE root_row.id = id AND root_row.visit = visit"
                      + " AND pg_has_role(current_user, 'MG_ROLE_TestMigration42/' || role_name, 'member'))"));
    }
    assertNotEquals(newPolicies, getRowPolicies("TestMigration42"));

    executeMigrationFile(
        database, "migration42.sql", "match row policies of subclasses on the key of the row");

    assertEquals(newPolicies, getRowPolicies("TestMigration42"));
  }

  private static List<String> getRowPolicies(String schemaName) {
    return ((SqlDatabase) database)
        .getJooq()
        .fetch(
            "SELECT concat_ws(' ', tablename, qual, with_check) AS policy FROM pg_policies"
                + " WHERE schemaname = {0} AND policyname = 'mg_roles_row_match' ORDER BY tablename",
            DSL.inline(schemaName))
        .getValues("policy", String.class);
  }

  @Test
  @Tag("slow")
  @Tag("windowsFail")
  void testMigration41ConvertsTableInheritsToArray() {
    SqlDatabase sqlDatabase = (SqlDatabase) TestDatabaseFactory.getTestDatabase();
    DSLContext jooq = sqlDatabase.getJooq();

    String migration41Schema = "TestMigration41";
    Schema schema = sqlDatabase.dropCreateSchema(migration41Schema);
    schema.getMetadata().create(table("pet", column("name").setPkey()));
    schema.getMetadata().create(table("cat").setInheritNames("pet"));

    // simulate the pre-migration41 physical layout: table_inherits is a scalar VARCHAR column
    jooq.execute(
        "DO $$ BEGIN"
            + " IF (SELECT data_type FROM information_schema.columns"
            + "     WHERE table_schema = 'MOLGENIS' AND table_name = 'table_metadata'"
            + "     AND column_name = 'table_inherits') = 'ARRAY'"
            + " THEN ALTER TABLE \"MOLGENIS\".table_metadata"
            + "      ALTER COLUMN table_inherits TYPE VARCHAR USING (table_inherits[1]);"
            + " END IF; END $$");

    assertEquals(
        "character varying",
        jooq.resultQuery(
                "SELECT data_type FROM information_schema.columns"
                    + " WHERE table_schema = 'MOLGENIS' AND table_name = 'table_metadata'"
                    + " AND column_name = 'table_inherits'")
            .fetch()
            .getValues("data_type", String.class)
            .get(0));

    executeMigrationFile(
        sqlDatabase, "migration41.sql", "convert table_metadata.table_inherits to VARCHAR[]");

    assertEquals(
        "ARRAY",
        jooq.resultQuery(
                "SELECT data_type FROM information_schema.columns"
                    + " WHERE table_schema = 'MOLGENIS' AND table_name = 'table_metadata'"
                    + " AND column_name = 'table_inherits'")
            .fetch()
            .getValues("data_type", String.class)
            .get(0));
    assertEquals(
        "_varchar",
        jooq.resultQuery(
                "SELECT udt_name FROM information_schema.columns"
                    + " WHERE table_schema = 'MOLGENIS' AND table_name = 'table_metadata'"
                    + " AND column_name = 'table_inherits'")
            .fetch()
            .getValues("udt_name", String.class)
            .get(0));

    // reload confirms the array values are still readable as inheritNames
    sqlDatabase.clearCache();
    assertEquals(
        List.of("pet"),
        sqlDatabase
            .getSchema(migration41Schema)
            .getMetadata()
            .getTableMetadata("cat")
            .getInheritNames());
  }
}
