package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_WORK_MEM_MB;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;

class SqlCubeQueryTest {

  private static final String SCHEMA_NAME = SqlCubeQueryTest.class.getSimpleName();
  private static final String COUNTER = "SqlCubeQueryTestCounter";
  private static final String ROOT_READER = "SqlCubeQueryTestRootReader";
  private static final String ROOT_ONLY_ROLE = "RootOnly";
  private static final String PATIENTS = "Patients";
  private static final String SAMPLES = "samples";
  private static final String COUNT = "_count";
  private static final String LINKED_SCHEMA = SCHEMA_NAME + "_linked";
  private static final String CROSS_USER = "SqlCubeQueryTestCrossUser";
  private static final String SAMPLES_ONLY_ROLE = "SamplesOnly";
  private static final String SAMPLES_READER = "SqlCubeQueryTestSamplesReader";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    for (String user : new String[] {COUNTER, ROOT_READER, CROSS_USER, SAMPLES_READER}) {
      if (!database.hasUser(new Username(user))) {
        database.addUser(new Username(user));
      }
    }
    database.dropSchemaIfExists(SCHEMA_NAME);
    database.dropSchemaIfExists(LINKED_SCHEMA);
    Schema linked = database.createSchema(LINKED_SCHEMA);
    linked.create(table("Colours", column("id").setPkey()));
    linked.getTable("Colours").insert(row("id", "red"));
    Schema schema = database.createSchema(SCHEMA_NAME);
    schema.create(
        table(
            "Paints",
            column("id").setPkey(),
            column("colour").setType(REF).setRefSchemaName(LINKED_SCHEMA).setRefTable("Colours")));
    schema.getTable("Paints").insert(row("id", "p1", "colour", "red"));
    linked.addMember(new Username(CROSS_USER), "Count");
    schema.addMember(new Username(CROSS_USER), "Viewer");
    schema.create(
        table(PATIENTS, column("id").setPkey(), column("age").setType(INT)),
        table(
            "Samples",
            column("id").setPkey(),
            column("patient").setType(REF).setRefTable(PATIENTS)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable("Samples").setRefBack("patient"));
    schema.getTable(PATIENTS).insert(row("id", "P1", "age", 3), row("id", "P2", "age", 4));
    schema.getTable("Samples").insert(row("id", "S1", "patient", "P1"));
    schema.create(
        table(
            "Events",
            column("id").setPkey(),
            column("born").setType(DATE),
            column("period").setType(DATE).setCubeBins("5 years"),
            column("era").setType(DATE).setCubeBins("2000-01-01,2010-01-01")));
    schema
        .getTable("Events")
        .insert(
            row("id", "E1", "born", "2001-01-01", "period", "2001-01-01", "era", "2001-01-01"),
            row("id", "E2", "born", "2020-01-01", "period", "2020-01-01", "era", "2010-01-01"));
    schema.addMember(new Username(COUNTER), "Count");
    schema.createRole(ROOT_ONLY_ROLE);
    schema.grant(ROOT_ONLY_ROLE, new TablePermission(PATIENTS).select(true));
    schema.addMember(new Username(ROOT_READER), ROOT_ONLY_ROLE);
    schema.createRole(SAMPLES_ONLY_ROLE);
    schema.grant(SAMPLES_ONLY_ROLE, new TablePermission("Samples").select(true));
    schema.addMember(new Username(SAMPLES_READER), SAMPLES_ONLY_ROLE);
  }

  @Test
  void cubeWithoutDimensions_returnsOneRowWithTheTotal() {
    Query query = database.getSchema(SCHEMA_NAME).cube(PATIENTS).select(s(COUNT));
    assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", query.retrieveJSON());
  }

  @Test
  void cubeWorkMem_comesFromTheEnvironmentSetting() {
    Query query = database.getSchema(SCHEMA_NAME).cube(PATIENTS).select(s(COUNT));
    System.setProperty(MOLGENIS_CUBE_WORK_MEM_MB, "64");
    try {
      assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", query.retrieveJSON());
      System.setProperty(MOLGENIS_CUBE_WORK_MEM_MB, "0");
      assertThrows(MolgenisException.class, query::retrieveJSON);
    } finally {
      System.clearProperty(MOLGENIS_CUBE_WORK_MEM_MB);
    }
  }

  @Test
  void cubeOnATableWithoutAnyLevel_isRejected() {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> cubeJsonAs(SAMPLES_READER, s(COUNT)));
    assertTrue(exception.getMessage().contains("EXISTS"));
  }

  @Test
  void cubeAtCount_countsExact() {
    assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", cubeJsonAs(COUNTER, s(COUNT)));
  }

  @Test
  void linkToATableWithoutAnyLevel_isRejected() {
    assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", cubeJsonAs(ROOT_READER, s(COUNT)));
    MolgenisException exception =
        assertThrows(
            MolgenisException.class, () -> cubeJsonAs(ROOT_READER, s(COUNT), s(SAMPLES, s(COUNT))));
    assertTrue(exception.getMessage().contains("Samples"));
  }

  @Test
  void linkedTableInAnotherSchema_followsTheUsersLevelInThatSchema() {
    try {
      database.setActiveUser(new Username(CROSS_USER));
      assertEquals(
          "{\"Paints_cube\":[{\"colour\":{\"id\":\"red\"}}]}",
          database
              .getSchema(SCHEMA_NAME)
              .cube("Paints")
              .select(s("colour", s("id")))
              .retrieveJSON());
      assertThrows(
          MolgenisException.class,
          () ->
              database
                  .getSchema(SCHEMA_NAME)
                  .cube("Paints")
                  .select(s("colour", s(COUNT)))
                  .retrieveJSON());
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void numberColumn_cannotBeADimension() {
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () -> database.getSchema(SCHEMA_NAME).cube(PATIENTS).select(s("age")).retrieveJSON());
    assertTrue(exception.getMessage().contains("cannot be a dimension"));
  }

  @Test
  void belowViewer_aDateRangeMustFallOnTheBinsOfTheColumn() {
    assertRangeAccepted("born", "2000-01-01", "2002-01-01");
    assertRangeAccepted("born", null, "2002-01-01");
    assertRangeRejected("born", "2000-03-01", "2001-01-01", "1 January of any year");
    assertRangeAccepted("period", "2000-01-01", "2005-01-01");
    assertRangeRejected("period", "2003-01-01", "2005-01-01", "multiple of 5");
    assertRangeAccepted("era", "2000-01-01", "2010-01-01");
    assertRangeRejected("era", "2000-01-01", "2005-01-01", "2000-01-01, 2010-01-01");
    assertRangeRejected("era", "2000-01-01", "2000-01-01", "2000-01-01, 2010-01-01");
  }

  @Test
  void belowViewer_aDateRangeIsHalfOpen_soAdjacentRangesNeverShareAValue() {
    assertEquals(1, eventsCount("era", null, "2010-01-01"));
    assertEquals(1, eventsCount("era", "2010-01-01", null));
    assertEquals(1, eventsCount("era", "2000-01-01", "2010-01-01"));
    assertRangeRejected("era", "2000-01-01", "2005-01-01", "half-open");
  }

  private static int eventsCount(String column, String from, String to) {
    Matcher matcher = Pattern.compile("\"_count\":(\\d+)").matcher(eventsCubeAs(column, from, to));
    assertTrue(matcher.find());
    return Integer.parseInt(matcher.group(1));
  }

  private static void assertRangeAccepted(String column, String from, String to) {
    String json = eventsCubeAs(column, from, to);
    assertTrue(json.contains("\"_count\":1"), json);
  }

  private static void assertRangeRejected(String column, String from, String to, String allowed) {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> eventsCubeAs(column, from, to));
    assertTrue(exception.getMessage().contains("bin boundary"), exception.getMessage());
    assertTrue(exception.getMessage().contains(allowed), exception.getMessage());
  }

  private static String eventsCubeAs(String column, String from, String to) {
    try {
      database.setActiveUser(new Username(COUNTER));
      return database
          .getSchema(SCHEMA_NAME)
          .cube("Events")
          .select(s(COUNT))
          .where(f(column, Operator.BETWEEN, from, to))
          .retrieveJSON();
    } finally {
      database.becomeAdmin();
    }
  }

  private static String cubeJsonAs(String user, SelectColumn... columns) {
    try {
      database.setActiveUser(new Username(user));
      return database.getSchema(SCHEMA_NAME).cube(PATIENTS).select(columns).retrieveJSON();
    } finally {
      database.becomeAdmin();
    }
  }
}
