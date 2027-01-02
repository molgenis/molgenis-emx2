package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Constants.MG_ROLES;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.*;

/** Sample has module Blood, selected in column 'kind'. Permissions are granted on Sample only. */
class TestModulePermissions {
  private static final String SCHEMA_NAME = TestModulePermissions.class.getSimpleName();
  private static final String SAMPLE = "Sample";
  private static final String OTHER = "Other";
  private static final String BLOOD = "Blood";
  private static final String TISSUE = "Tissue";
  private static final String TEAM_A = "TeamA";
  private static final String TEAM_B = "TeamB";
  private static final String OUTSIDERS = "Outsiders";
  private static final Username USER_A = new Username("modperm_user_a");
  private static final Username USER_B = new Username("modperm_user_b");
  private static final Username USER_OUTSIDE = new Username("modperm_user_outside");

  private static Database database;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    for (Username user : List.of(USER_A, USER_B, USER_OUTSIDE)) {
      if (!database.hasUser(user)) {
        database.addUser(user);
      }
    }
  }

  @AfterEach
  void asAdmin() {
    database.becomeAdmin();
  }

  private static Schema sampleSchema() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME);
    Schema schema = database.createSchema(SCHEMA_NAME);
    SchemaMetadata model = new SchemaMetadata();
    model.create(
        table(SAMPLE, column("id").setPkey(), column("name"), column("kind", MODULE_ARRAY)),
        table(OTHER, column("id").setPkey()),
        module(BLOOD, column("volume", INT)));
    schema.migrate(model);
    schema.createRole(TEAM_A);
    schema.createRole(TEAM_B);
    schema.createRole(OUTSIDERS);
    schema.grant(OUTSIDERS, all(OTHER));
    schema.addMember(USER_A, TEAM_A);
    schema.addMember(USER_B, TEAM_B);
    schema.addMember(USER_OUTSIDE, OUTSIDERS);
    return schema;
  }

  private static TableMetadata module(String name, Column... columns) {
    TableMetadata result = table(name, columns).setTableType(TableType.MODULE);
    result.setInheritNames(SAMPLE);
    return result;
  }

  private static TablePermission all(String tableName) {
    return new TablePermission(tableName).select(true).insert(true).update(true).delete(true);
  }

  private static Schema rowLevelSchema() {
    Schema schema = sampleSchema();
    schema.grant(TEAM_A, all(SAMPLE).rowLevel(true));
    schema.grant(TEAM_B, all(SAMPLE).rowLevel(true));
    schema
        .getTable(SAMPLE)
        .insert(
            row("id", "a1", "kind", BLOOD, "volume", 1, MG_ROLES, TEAM_A),
            row("id", "b1", "kind", BLOOD, "volume", 2, MG_ROLES, TEAM_B));
    return schema;
  }

  private static Table as(Username user, String tableName) {
    database.setActiveUser(user);
    return database.getSchema(SCHEMA_NAME).getTable(tableName);
  }

  private static List<Integer> volumes(Username user, String tableName) {
    return as(user, tableName).retrieveRows().stream()
        .map(r -> r.getInteger("volume"))
        .sorted()
        .toList();
  }

  private static List<Integer> volumesAsAdmin() {
    database.becomeAdmin();
    return database.getSchema(SCHEMA_NAME).getTable(BLOOD).retrieveRows().stream()
        .map(r -> r.getInteger("volume"))
        .sorted()
        .toList();
  }

  private static List<String> idsInModuleBySql(Username user) {
    database.setActiveUser(user);
    return ((SqlDatabase) database)
        .getJooq()
        .fetch("SELECT id FROM {0} ORDER BY id", name(SCHEMA_NAME, BLOOD))
        .getValues(0, String.class);
  }

  @Test
  void rightsOnTheRootReadAndWriteModuleData() {
    Schema schema = sampleSchema();
    schema.grant(TEAM_A, all(SAMPLE));

    as(USER_A, SAMPLE).insert(row("id", "s1", "kind", BLOOD, "volume", 1));
    as(USER_A, SAMPLE).update(row("id", "s1", "volume", 2));

    assertEquals(List.of(2), volumes(USER_A, SAMPLE));
    assertEquals(List.of(2), volumes(USER_A, BLOOD));
    as(USER_A, SAMPLE).update(row("id", "s1", "kind", ""));
    assertEquals(List.of(), volumesAsAdmin());
  }

  @Test
  void rightToChangeARootRowSwitchesModulesOnAndOff() {
    Schema schema = sampleSchema();
    schema.getTable(SAMPLE).insert(row("id", "s1"));
    schema.grant(TEAM_A, new TablePermission(SAMPLE).select(true).update(true));

    as(USER_A, SAMPLE).update(row("id", "s1", "kind", BLOOD, "volume", 3));
    assertEquals(List.of(3), volumesAsAdmin());

    as(USER_A, SAMPLE).update(row("id", "s1", "kind", ""));
    assertEquals(List.of(), volumesAsAdmin());
  }

  @Test
  void rightToReadTheRootDoesNotWriteModuleData() {
    Schema schema = sampleSchema();
    schema.getTable(SAMPLE).insert(row("id", "s1", "kind", BLOOD, "volume", 1));
    schema.grant(TEAM_A, new TablePermission(SAMPLE).select(true));

    assertEquals(List.of(1), volumes(USER_A, SAMPLE));
    Table samples = as(USER_A, SAMPLE);
    Row change = row("id", "s1", "volume", 9);
    assertThrows(MolgenisException.class, () -> samples.update(change));

    assertEquals(List.of(1), volumesAsAdmin());
  }

  @ParameterizedTest
  @ValueSource(strings = {SAMPLE, BLOOD})
  void rowLevelSecurityOfTheRootFiltersModuleData(String tableName) {
    rowLevelSchema();

    assertEquals(List.of(1), volumes(USER_A, tableName));
    assertEquals(List.of(2), volumes(USER_B, tableName));
  }

  @Test
  void rowLevelSecurityIsEnforcedByTheDatabaseOnTheModuleTable() {
    rowLevelSchema();

    assertEquals(List.of("a1"), idsInModuleBySql(USER_A));
    assertEquals(List.of("b1"), idsInModuleBySql(USER_B));
  }

  @Test
  void rowLevelSecurityFiltersAnAggregateOnTheModuleTable() {
    rowLevelSchema();
    database.setActiveUser(USER_A);

    String result =
        database.getSchema(SCHEMA_NAME).query(BLOOD + "_agg", s("count")).retrieveJSON();

    assertTrue(result.matches("(?s).*\"count\"\\s*:\\s*1\\b.*"), result);
  }

  @ParameterizedTest
  @ValueSource(strings = {"volume", "kind", "name"})
  void aRowThatRowLevelSecurityBlocksKeepsItsModuleData(String changed) {
    rowLevelSchema();
    Table samples = as(USER_B, SAMPLE);
    Row change =
        switch (changed) {
          case "volume" -> row("id", "a1", "volume", 9);
          case "kind" -> row("id", "a1", "kind", "");
          default -> row("id", "a1", "name", "taken", "kind", BLOOD, "volume", 9);
        };

    try {
      samples.update(change);
    } catch (MolgenisException refused) {
      assertNotNull(refused.getMessage());
    }

    assertEquals(List.of(1, 2), volumesAsAdmin());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void noRightsOnTheRootShowsNoModuleData(boolean rowLevel) {
    Schema schema = sampleSchema();
    if (rowLevel) {
      schema.grant(TEAM_A, all(SAMPLE).rowLevel(true));
    }
    schema.getTable(SAMPLE).insert(row("id", "s1", "kind", BLOOD, "volume", 1));

    Table module = as(USER_OUTSIDE, BLOOD);
    assertThrows(MolgenisException.class, module::retrieveRows);
    Schema outside = database.getSchema(SCHEMA_NAME);
    Query count = outside.query(BLOOD + "_agg", s("count"));
    assertThrows(MolgenisException.class, count::retrieveJSON);
    if (rowLevel) {
      assertEquals(List.of(), idsInModuleBySql(USER_OUTSIDE));
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aModuleAddedAfterTheGrantHasTheRootsRights(boolean rowLevel) {
    Schema schema = sampleSchema();
    schema.grant(TEAM_A, all(SAMPLE).rowLevel(rowLevel));
    schema.grant(TEAM_B, all(SAMPLE).rowLevel(rowLevel));
    schema.create(module(TISSUE, column("organ")));

    Row own = row("id", "s1", "kind", TISSUE, "organ", "skin");
    if (rowLevel) {
      own.set(MG_ROLES, TEAM_A);
    }
    as(USER_A, SAMPLE).insert(own);

    assertEquals("skin", as(USER_A, SAMPLE).retrieveRows().get(0).getString("organ"));
    assertEquals(rowLevel ? 0 : 1, as(USER_B, TISSUE).retrieveRows().size());
  }

  @Test
  void revokingTheRootAlsoRevokesModuleData() {
    Schema schema = sampleSchema();
    schema.grant(TEAM_A, all(SAMPLE));
    schema.getTable(SAMPLE).insert(row("id", "s1", "kind", BLOOD, "volume", 1));
    assertEquals(List.of(1), volumes(USER_A, BLOOD));
    database.becomeAdmin();

    schema.revoke(TEAM_A, SAMPLE);

    Table module = as(USER_A, BLOOD);
    assertThrows(MolgenisException.class, module::retrieveRows);
    Table samples = as(USER_A, SAMPLE);
    assertThrows(MolgenisException.class, samples::retrieveRows);
  }
}
