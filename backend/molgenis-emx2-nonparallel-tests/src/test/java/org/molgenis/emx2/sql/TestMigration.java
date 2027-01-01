package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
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
  private static final String MIGRATION42_SCHEMA = TestMigration.class.getSimpleName() + "42";
  private static final List<String> REF_ARRAY_CHECKS =
      List.of(
          "C_" + MIGRATION42_SCHEMA + "_Patient_hospitals",
          "DEL_" + MIGRATION42_SCHEMA + "_Patient_hospitals");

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
    testSchemm.getMetadata().create(table("cat").setInheritName("pet"));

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

  @Test
  void migrationFrom40AddsTheLockToExistingRefArrayChecksAndStamps42() {
    SqlDatabase sqlDatabase = (SqlDatabase) database;
    Schema schema = sqlDatabase.dropCreateSchema(MIGRATION42_SCHEMA);
    schema.create(table("Hospital", column("name").setPkey()));
    schema.create(
        table(
            "Patient",
            column("id").setPkey(),
            column("hospitals").setType(REF_ARRAY).setRefTable("Hospital")));
    for (String check : REF_ARRAY_CHECKS) {
      sqlDatabase
          .getJooq()
          .execute(
              "CREATE OR REPLACE FUNCTION {0}() RETURNS trigger AS $BODY$ BEGIN RETURN NEW; END; $BODY$ LANGUAGE plpgsql",
              name(MIGRATION42_SCHEMA, check));
      assertFalse(checkSource(check).contains("pg_advisory_xact_lock"), check);
    }

    MetadataUtils.setVersion(sqlDatabase.getJooq(), 40);
    Migrations.initOrMigrate(sqlDatabase);

    for (String check : REF_ARRAY_CHECKS) {
      assertTrue(checkSource(check).contains("pg_advisory_xact_lock"), check);
    }
    MetadataUtils.resetVersion();
    assertEquals(42, MetadataUtils.getVersion(sqlDatabase.getJooq()));
  }

  @Test
  void migration42KeepsVersion41UntilEveryRefArrayCheckIsRebuilt() {
    SqlDatabase sqlDatabase = (SqlDatabase) database;
    String brokenSchema = MIGRATION42_SCHEMA + "_broken";
    Schema schema = sqlDatabase.dropCreateSchema(brokenSchema);
    schema.create(table("Hospital", column("name").setPkey()));
    schema.create(
        table(
            "Patient",
            column("id").setPkey(),
            column("hospitals").setType(REF_ARRAY).setRefTable("Hospital")));
    DSLContext jooq = sqlDatabase.getJooq();
    jooq.execute("ALTER TABLE {0} RENAME TO {1}", name(brokenSchema, "Hospital"), name("Gone"));
    try {
      MetadataUtils.setVersion(jooq, 40);
      Migrations.initOrMigrate(sqlDatabase);
      MetadataUtils.resetVersion();
      assertEquals(41, MetadataUtils.getVersion(jooq));
    } finally {
      jooq.execute("ALTER TABLE {0} RENAME TO {1}", name(brokenSchema, "Gone"), name("Hospital"));
    }

    Migrations.initOrMigrate(sqlDatabase);
    MetadataUtils.resetVersion();
    assertEquals(42, MetadataUtils.getVersion(sqlDatabase.getJooq()));
  }

  private static String checkSource(String functionName) {
    return ((SqlDatabase) database)
        .getJooq()
        .fetchOne(
            "SELECT p.prosrc FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace"
                + " WHERE n.nspname = ? AND p.proname = ?",
            MIGRATION42_SCHEMA,
            functionName)
        .get(0, String.class);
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
}
