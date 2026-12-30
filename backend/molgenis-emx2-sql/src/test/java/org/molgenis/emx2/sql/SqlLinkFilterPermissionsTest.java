package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Operator.LIKE;
import static org.molgenis.emx2.Operator.TEXT_SEARCH;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;

/** Patient p1 has an urgent visit to doctor d1. Patient p2 has no visit. */
class SqlLinkFilterPermissionsTest {

  private static final String SCHEMA_NAME = SqlLinkFilterPermissionsTest.class.getSimpleName();
  private static final String PATIENTS = "Patients";
  private static final String VISITS = "Visits";
  private static final String DOCTORS = "Doctors";
  private static final String ID = "id";
  private static final String NOTE = "note";
  private static final String URGENT = "urgent";
  private static final String PATIENT = "patient";
  private static final String DOCTOR = "doctor";
  private static final String VISITS_FIELD = "visits";
  private static final String NAMED_AS_AN_OPERATOR = EQUALS.getName();
  private static final String RESULTS = "Results";
  private static final String VISIT = "visit";
  private static final String NR = "nr";
  private static final String REPORTS = "Reports";
  private static final String RESULT = "result";
  private static final String REPORTS_FIELD = "reports";
  private static final String VIEWER = "Viewer";

  private static final String P1_IN_JSON = "{\"Patients\":[{\"id\":\"p1\"}]}";

  private static final Filter HAS_VISIT = f(VISITS_FIELD, IS_NULL, false);
  private static final Filter HAS_URGENT_VISIT = f(VISITS_FIELD, f(URGENT, EQUALS, true));
  private static final List<Filter> ON_THE_KEY_OF_A_REFBACK =
      List.of(f(VISITS_FIELD, EQUALS, "v1"), f(NAMED_AS_AN_OPERATOR, EQUALS, "v1"));
  private static final List<Filter> ON_A_TEXT_KEY_OR_SEARCH =
      List.of(
          f(VISITS_FIELD, f(NOTE, EQUALS, "secret")),
          f(VISITS_FIELD, f(NOTE, LIKE, "sec")),
          f(VISITS_FIELD, f(ID, EQUALS, "v1")),
          f(VISITS_FIELD, or(f(URGENT, EQUALS, true), f(ID, EQUALS, "v1"))),
          f(VISITS_FIELD, f(NOTE, TEXT_SEARCH, "secret")),
          f(VISITS_FIELD, f(DOCTOR, f(NOTE, EQUALS, "tall"))));

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(DOCTORS, column(ID).setPkey(), column(NOTE)),
        table(PATIENTS, column(ID).setPkey(), column(NOTE)),
        table(
            VISITS,
            column(ID).setPkey(),
            column(NOTE),
            column(URGENT).setType(BOOL),
            column(DOCTOR).setType(REF).setRefTable(DOCTORS),
            column(PATIENT).setType(REF).setRefTable(PATIENTS)),
        table(
            RESULTS,
            column(VISIT).setType(REF).setRefTable(VISITS).setPkey(),
            column(NR).setType(INT).setPkey()),
        table(REPORTS, column(ID).setPkey(), column(RESULT).setType(REF).setRefTable(RESULTS)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(
            column(VISITS_FIELD).setType(REFBACK).setRefTable(VISITS).setRefBack(PATIENT),
            column(NAMED_AS_AN_OPERATOR).setType(REFBACK).setRefTable(VISITS).setRefBack(PATIENT));
    schema
        .getTable(RESULTS)
        .getMetadata()
        .add(column(REPORTS_FIELD).setType(REFBACK).setRefTable(REPORTS).setRefBack(RESULT));
    schema.getTable(DOCTORS).insert(row(ID, "d1", NOTE, "tall"));
    schema.getTable(PATIENTS).insert(row(ID, "p1", NOTE, "first"), row(ID, "p2"));
    schema
        .getTable(VISITS)
        .insert(row(ID, "v1", NOTE, "secret", URGENT, true, DOCTOR, "d1", PATIENT, "p1"));
    schema.getTable(RESULTS).insert(row(VISIT, "v1", NR, 1));
    schema.getTable(REPORTS).insert(row(ID, "r1", "result.visit", "v1", "result.nr", 1));
    createReader(schema, REPORTS, REPORTS);
    createReader(schema, PATIENTS, PATIENTS);
    createReader(schema, VISITS, VISITS);
    createReader(schema, PATIENTS + VISITS, PATIENTS, VISITS);
    addMember(schema, VIEWER, VIEWER);
    for (String role : List.of("Count", "Aggregator", "Range", "Exists")) {
      addMember(schema, PATIENTS + role, "See" + PATIENTS, role);
    }
  }

  private static void createReader(Schema schema, String name, String... tables) {
    schema.createRole("See" + name);
    for (String table : tables) {
      schema.grant("See" + name, new TablePermission(table).select(true));
    }
    addMember(schema, name, "See" + name);
  }

  private static void addMember(Schema schema, String name, String... roles) {
    Username user = user(name);
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    for (String role : roles) {
      schema.addMember(user, role);
    }
  }

  private static Username user(String name) {
    return new Username(SCHEMA_NAME + "_" + name);
  }

  @Test
  void withoutARoleOnTheLinkedTable_everyFilterThroughItIsRefused() {
    List<Filter> filters = new ArrayList<>(ON_A_TEXT_KEY_OR_SEARCH);
    filters.addAll(ON_THE_KEY_OF_A_REFBACK);
    Filter searchWithANestedFilter = f(VISITS_FIELD, TEXT_SEARCH, "nothing");
    searchWithANestedFilter.addSubfilters(f(NOTE, LIKE, "sec"));
    MolgenisException notInAGroupedCount =
        assertThrows(
            MolgenisException.class,
            () -> as(PATIENTS, schema -> groupByCount(schema, PATIENTS, searchWithANestedFilter)));
    assertTrue(notInAGroupedCount.getMessage().contains("cannot hold a nested filter"));
    filters.add(searchWithANestedFilter);
    filters.addAll(List.of(HAS_VISIT, HAS_URGENT_VISIT, or(f(ID, EQUALS, "p2"), HAS_VISIT)));
    for (Filter filter : filters) {
      assertRowsRefused(PATIENTS, PATIENTS, filter, VISITS);
      assertRefused(PATIENTS, schema -> count(schema, PATIENTS, filter), VISITS);
    }
    filters.remove(searchWithANestedFilter);
    for (Filter filter : filters) {
      assertRefused(PATIENTS, schema -> groupByCount(schema, PATIENTS, filter), VISITS);
    }
    Filter onADoctor = f(DOCTOR, f(NOTE, EQUALS, "tall"));
    assertRowsRefused(PATIENTS + VISITS, VISITS, onADoctor, DOCTORS);
    assertRowsRefused(PATIENTS + VISITS, PATIENTS, f(VISITS_FIELD, onADoctor), DOCTORS);
    assertRefused(
        PATIENTS + VISITS, schema -> count(schema, PATIENTS, f(VISITS_FIELD, onADoctor)), DOCTORS);
    assertRefused(
        PATIENTS + VISITS,
        schema ->
            schema.query(PATIENTS, s(ID), s(VISITS_FIELD, s(ID)).where(onADoctor)).retrieveJSON(),
        DOCTORS);
  }

  @ParameterizedTest
  @ValueSource(strings = {"Count", "Aggregator", "Range", "Exists"})
  void belowViewerOnTheLinkedTable_rowsTakeNoFilterThroughTheLink_andAggTakesEach(String role) {
    String user = PATIENTS + role;
    List<Filter> filters = new ArrayList<>(ON_A_TEXT_KEY_OR_SEARCH);
    filters.addAll(ON_THE_KEY_OF_A_REFBACK);
    filters.addAll(List.of(HAS_VISIT, HAS_URGENT_VISIT));
    for (Filter filter : filters) {
      assertRowsRefused(user, PATIENTS, filter, VISITS);
      assertCountsAsViewer(user, PATIENTS, filter);
    }
  }

  @Test
  void aKeyThatTheAskedTableStores_needsViewerOnTheLinkedTableForRows_andNoRoleForAgg() {
    for (Filter filter :
        List.of(
            f(PATIENT, f(ID, EQUALS, "p1")),
            f(PATIENT, or(f(ID, EQUALS, "p1"), f(ID, EQUALS, "p2"))),
            f(PATIENT, EQUALS, "p1"),
            f(PATIENT, IS_NULL, false))) {
      assertRowsRefused(VISITS, VISITS, filter, PATIENTS);
      assertEquals(List.of("v1"), rowsInEachWay(PATIENTS + VISITS, VISITS, filter));
      assertCountsAsViewer(VISITS, VISITS, filter);
    }
    Filter onTheNote = f(NOTE, EQUALS, "first");
    assertRowsRefused(VISITS, VISITS, f(PATIENT, onTheNote), PATIENTS);
    assertRowsRefused(VISITS, VISITS, f(PATIENT, f(ID, EQUALS, "p1"), onTheNote), PATIENTS);
  }

  @Test
  void aFilterBehindTwoLinks_needsViewerOnTheFirstLinkedTable() {
    for (Filter behindTheKey : List.of(f(ID, EQUALS, "v1"), f(NOTE, EQUALS, "secret"))) {
      Filter filter = f(RESULT, f(VISIT, behindTheKey));
      assertRowsRefused(REPORTS, REPORTS, filter, RESULTS);
      assertEquals(List.of("r1"), rowsInEachWay(VIEWER, REPORTS, filter));
    }
  }

  @Test
  void aViewerOfAllTables_filtersOnEachColumn() {
    for (Filter filter : ON_A_TEXT_KEY_OR_SEARCH) {
      assertEquals(List.of("p1"), rowsInEachWay(VIEWER, PATIENTS, filter));
    }
    assertEquals(P1_IN_JSON, as(VIEWER, schema -> json(schema, PATIENTS, HAS_VISIT)));
    for (Filter filter : ON_THE_KEY_OF_A_REFBACK) {
      assertEquals(P1_IN_JSON, as(VIEWER, schema -> json(schema, PATIENTS, filter)));
    }
    Filter onPartOfAKey = f(REPORTS_FIELD, f("result.nr", EQUALS, 1));
    assertEquals(
        "{\"Results\": [{\"nr\": 1}]}",
        as(VIEWER, schema -> schema.query(RESULTS, s(NR)).where(onPartOfAKey).retrieveJSON()));
  }

  private static void assertRowsRefused(String user, String table, Filter filter, String hidden) {
    assertRefused(user, schema -> json(schema, table, filter), hidden);
    assertRefused(user, schema -> rows(schema, table, filter), hidden);
    assertRefused(user, schema -> stream(schema, table, filter), hidden);
  }

  private static void assertCountsAsViewer(String user, String table, Filter filter) {
    String expected = as(VIEWER, schema -> count(schema, table, filter));
    String actual = as(user, schema -> count(schema, table, filter));
    assertEquals(expected, actual);
  }

  private static void assertRefused(String user, Function<Schema, Object> query, String hidden) {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> as(user, query), user);
    assertTrue(exception.getMessage().contains("on table '" + hidden), exception.getMessage());
  }

  private static List<String> rowsInEachWay(String user, String table, Filter filter) {
    List<String> ids = as(user, schema -> rows(schema, table, filter));
    assertEquals(ids, as(user, schema -> stream(schema, table, filter)));
    String expected =
        ids.stream().map(id -> "{\"id\": \"" + id + "\"}").toList().toString().replace(" ", "");
    String json = as(user, schema -> json(schema, table, filter));
    assertEquals("{\"" + table + "\":" + expected + "}", json);
    return ids;
  }

  private static String json(Schema schema, String table, Filter filter) {
    return schema.query(table, s(ID)).where(filter).retrieveJSON().replace(" ", "");
  }

  private static List<String> rows(Schema schema, String table, Filter filter) {
    return schema.getTable(table).select(s(ID)).where(filter).retrieveRows().stream()
        .map(found -> found.getString(ID))
        .toList();
  }

  private static List<String> stream(Schema schema, String table, Filter filter) {
    List<Row> found = new ArrayList<>();
    schema.getTable(table).select(s(ID)).where(filter).streamRows(found::add);
    return found.stream().map(one -> one.getString(ID)).toList();
  }

  private static String count(Schema schema, String table, Filter filter) {
    return schema.query(table + "_agg", s("count")).where(filter).retrieveJSON();
  }

  private static String groupByCount(Schema schema, String table, Filter filter) {
    return schema.groupBy(table).select(s("_count")).where(filter).retrieveJSON();
  }

  private static <T> T as(String user, Function<Schema, T> query) {
    try {
      database.setActiveUser(user(user));
      return query.apply(database.getSchema(SCHEMA_NAME));
    } finally {
      database.becomeAdmin();
    }
  }
}
