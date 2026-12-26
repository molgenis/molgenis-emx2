package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Operator.MATCH_ALL;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Schema;

class TestRefBackToInheritedColumn {
  private static final String SCHEMA_NAME = TestRefBackToInheritedColumn.class.getSimpleName();
  private static final String PERSONS = "Persons";
  private static final String EVENTS = "Events";
  private static final String VISITS = "Visits";
  private static final String HOME_VISITS = "HomeVisits";
  private static final String ID = "id";
  private static final String PLACE = "place";

  private static final String ONLY_HOME = "{\"Persons\": [{\"id\": \"home\"}]}";
  private static final String ONLY_OFFICE = "{\"Persons\": [{\"id\": \"office\"}]}";
  private static final String NOBODY = "{\"Persons\": null}";

  private static Schema schema;

  @BeforeAll
  static void setUp() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME);
    schema = database.createSchema(SCHEMA_NAME);

    schema.create(table(PERSONS, column(ID).setPkey()));
    schema.create(table(EVENTS, column(ID).setPkey(), column(PLACE)));
    schema.create(
        table(
                VISITS,
                column("attendees").setType(REF_ARRAY).setRefTable(PERSONS),
                column("lead").setType(REF).setRefTable(PERSONS))
            .setInheritName(EVENTS));
    schema.create(table(HOME_VISITS).setInheritName(VISITS));
    schema
        .getTable(PERSONS)
        .getMetadata()
        .add(column("attended").setType(REFBACK).setRefTable(HOME_VISITS).setRefBack("attendees"))
        .add(column("led").setType(REFBACK).setRefTable(HOME_VISITS).setRefBack("lead"));

    schema.getTable(PERSONS).insert(row(ID, "home"), row(ID, "office"));
    schema
        .getTable(HOME_VISITS)
        .insert(row(ID, "h1", PLACE, "here", "attendees", "home", "lead", "home"));
    schema
        .getTable(VISITS)
        .insert(row(ID, "v1", PLACE, "here", "attendees", "office", "lead", "office"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"attended", "led"})
  void nestedRefBackFilterMatchesRowsOfTheTargetOnly(String refBack) {
    assertEquals(ONLY_HOME, personsWhere(f(refBack, f(PLACE, EQUALS, "here"))));
  }

  @ParameterizedTest
  @ValueSource(strings = {"attended", "led"})
  void matchesRefBackKeysOfTheSubclassOnly(String refBack) {
    assertEquals(ONLY_HOME, personsWhere(f(refBack, EQUALS, "h1")));
    assertEquals(NOBODY, personsWhere(f(refBack, EQUALS, "v1")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"attended", "led"})
  void matchAllOnRefBackMatchesKeysOfTheTargetOnly(String refBack) {
    assertAll(
        () -> assertEquals(ONLY_HOME, personsWhere(f(refBack, MATCH_ALL, "h1"))),
        () -> assertEquals(NOBODY, personsWhere(f(refBack, MATCH_ALL, "v1"))));
  }

  @ParameterizedTest
  @ValueSource(strings = {"attended", "led"})
  void isNullOnRefBackIgnoresRowsOutsideTheTarget(String refBack) {
    assertAll(
        () -> assertEquals(ONLY_HOME, personsWhere(f(refBack, IS_NULL, false))),
        () -> assertEquals(ONLY_OFFICE, personsWhere(f(refBack, IS_NULL, true))));
  }

  private static String personsWhere(Filter filter) {
    return schema.query(PERSONS).select(s(ID)).where(filter).retrieveJSON();
  }
}
