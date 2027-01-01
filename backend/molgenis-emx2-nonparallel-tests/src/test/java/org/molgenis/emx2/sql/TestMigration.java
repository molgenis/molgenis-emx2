package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.sql.Migrations.executeMigrationFile;
import static org.molgenis.emx2.sql.Migrations.migration5addMgTableclassUpdateTrigger;

import java.util.Collections;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.Table;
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
import org.molgenis.emx2.TableType;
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
    testSchemm.getMetadata().create(table("cat").setInheritName("pet"));

    executeMigrationFile(
        database, "migration9.sql", "database migration: schema metadata visible for aggregator");

    executeMigrationFile(database, "migration10.sql", "add aggregator roles for all schemas");

    migration5addMgTableclassUpdateTrigger(database);

    executeMigrationFile(database, "migration22.sql", "test migration for deletion of refback");

    // migration9 brings back an old policy that hides schemas from users below Aggregator
    jooq.execute(
        "ALTER POLICY \"schema_metadata_POLICY\" ON \"MOLGENIS\".schema_metadata USING"
            + " (pg_has_role(concat('MG_ROLE_', table_schema, '/Member')::name, 'MEMBER'))");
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
  void migration41TakesTheKeysOfLinksOutOfTheSearchText() {
    database.dropSchemaIfExists("TestMigration41");
    Schema other = database.dropCreateSchema("TestMigration41_other");
    other.create(table("Animals", column("species").setPkey(), column("nr").setPkey()));
    Schema schema = database.createSchema("TestMigration41");
    schema.create(
        table("Owners", column("first name").setPkey(), column("last name").setPkey()),
        table("Colours").setTableType(TableType.ONTOLOGIES),
        table("Pets")
            .setImportSchema(other.getName())
            .setInheritName("Animals")
            .add(column("owner").setType(REF).setRefTable("Owners"))
            .add(column("friend").setType(REF).setRefTable("Pets"))
            .add(column("colours").setType(ONTOLOGY_ARRAY).setRefTable("Colours"))
            .add(column("note")));
    schema.getTable("Owners").insert(row("first name", "ann", "last name", "bell"));
    schema.getTable("Colours").insert(row("name", "dark"), row("name", "red", "parent", "dark"));
    schema.getTable("Pets").insert(row("species", "cat", "nr", "c1", "note", "shy"));
    schema
        .getTable("Pets")
        .insert(
            row("species", "dog", "nr", "d1", "note", "old", "colours", "red")
                .set("owner.first name", "ann")
                .set("owner.last name", "bell")
                .set("friend.species", "cat")
                .set("friend.nr", "c1"));
    DSLContext jooq = ((SqlDatabase) database).getJooq();
    jooq.execute(
        """
        CREATE OR REPLACE FUNCTION "TestMigration41"."Petssearch_vector_trigger"() RETURNS trigger AS $$
        begin new."Pets_TEXT_SEARCH_COLUMN" := new."owner.first name" || new.colours::text; return new; end
        $$ LANGUAGE plpgsql""");
    jooq.execute("UPDATE \"TestMigration41\".\"Pets\" SET note = note");
    assertEquals("ann{red}", searchText(jooq, "Pets", "nr", "d1"));

    executeMigrationFile(database, "migration41.sql", "take links out of the search text");
    assertEquals(" dog d1 cat c1 old ", searchText(jooq, "Pets", "nr", "d1"));
    assertEquals(" ann bell ", searchText(jooq, "Owners", "first name", "ann"));
    assertTrue(searchText(jooq, "Colours", "name", "red").contains(" dark "));
    schema.getTable("Pets").insert(row("species", "cat", "nr", "c2", "note", "new"));
    assertEquals(" cat c2   new ", searchText(jooq, "Pets", "nr", "c2"));

    writeSearchTextOfPetsWithoutTrigger(jooq);
    executeMigrationFile(database, "migration41.sql", "renew rows under a trigger that is right");
    assertEquals(" dog d1 cat c1 old ", searchText(jooq, "Pets", "nr", "d1"));
  }

  private static void writeSearchTextOfPetsWithoutTrigger(DSLContext jooq) {
    Table<?> pets = DSL.table(name("TestMigration41", "Pets"));
    jooq.execute("ALTER TABLE {0} DISABLE TRIGGER USER", pets);
    jooq.execute("UPDATE {0} SET {1} = 'red'", pets, name("Pets_TEXT_SEARCH_COLUMN"));
    jooq.execute("ALTER TABLE {0} ENABLE TRIGGER USER", pets);
  }

  private static String searchText(DSLContext jooq, String table, String key, String value) {
    return jooq.select(field(name(table + "_TEXT_SEARCH_COLUMN"), String.class))
        .from(DSL.table(name("TestMigration41", table)))
        .where(field(name(key), String.class).eq(value))
        .fetchSingle()
        .value1();
  }

  @Test
  void migration42AddsTheGroupedCountColumnsAndRerunIsHarmless() {
    SqlDatabase sqlDatabase = (SqlDatabase) TestDatabaseFactory.getTestDatabase();
    DSLContext jooq = sqlDatabase.getJooq();
    jooq.execute("ALTER TABLE \"MOLGENIS\".table_metadata DROP COLUMN table_indexes");
    jooq.execute("ALTER TABLE \"MOLGENIS\".column_metadata DROP COLUMN \"groupBreaks\"");
    assertEquals(List.of(), groupByColumns(jooq));

    executeMigrationFile(sqlDatabase, "migration42.sql", "add the grouped count columns");
    executeMigrationFile(sqlDatabase, "migration42.sql", "add the grouped count columns");

    assertEquals(
        List.of("column_metadata.groupBreaks", "table_metadata.table_indexes"),
        groupByColumns(jooq));
  }

  private static List<String> groupByColumns(DSLContext jooq) {
    return jooq.resultQuery(
            "SELECT table_name || '.' || column_name AS name FROM information_schema.columns"
                + " WHERE table_schema = 'MOLGENIS' AND udt_name = '_varchar'"
                + " AND ((table_name = 'column_metadata' AND column_name = 'groupBreaks')"
                + " OR (table_name = 'table_metadata' AND column_name = 'table_indexes'))"
                + " ORDER BY 1")
        .fetch()
        .getValues("name", String.class);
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
}
