package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.AggregateLevel.COUNT;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.PERIOD;
import static org.molgenis.emx2.ColumnType.PERIOD_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.not;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.FilterBean.referencedBy;
import static org.molgenis.emx2.FilterBean.yearsBetween;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;

class TestYearsBetween {
  private static final String SCHEMA_NAME = TestYearsBetween.class.getSimpleName();
  private static final String PERSONS = "Persons";
  private static final String VISITS = "Visits";
  private static final String VISITS_COLUMN = "visits";
  private static final String PERSON = "person";
  private static final String ID = "id";
  private static final String AGE = "age";
  private static final String AGES = "ages";
  private static final String BORN = "born";

  private static Schema schema;

  @BeforeAll
  static void setUp() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME);
    schema = database.createSchema(SCHEMA_NAME);
    schema.create(
        table(
            PERSONS,
            column(ID).setPkey(),
            column(AGES).setType(PERIOD_ARRAY),
            column(BORN).setType(DATE)));
    schema.create(
        table(
            VISITS,
            column(ID).setPkey(),
            column(PERSON).setType(REF).setRefTable(PERSONS),
            column(AGE).setType(PERIOD)));
    schema
        .getTable(PERSONS)
        .getMetadata()
        .add(column(VISITS_COLUMN).setType(REFBACK).setRefTable(VISITS).setRefBack(PERSON));
    schema
        .getTable(PERSONS)
        .insert(row(ID, "p1", AGES, "P10Y,P50Y"), row(ID, "p2", AGES, "P30Y11M30D"), row(ID, "p3"));
    schema
        .getTable(VISITS)
        .insert(
            row(ID, "v1", PERSON, "p1", AGE, "P40Y11M30D"),
            row(ID, "v2", PERSON, "p2", AGE, "P41Y"),
            row(ID, "v3", PERSON, "p3"));
  }

  private static Query query(String tableName, Filter filter) {
    return schema.query(tableName).select(s(ID)).where(filter);
  }

  private static void assertFinds(String tableName, Filter filter, String... ids) {
    List<String> expected = List.of(ids);
    assertEquals(
        expected,
        query(tableName, filter).retrieveRows().stream()
            .map(found -> found.getString(ID))
            .sorted()
            .toList());
    assertEquals(expected.size(), query(tableName, filter).countDistinct(COUNT));
    String json = query(tableName, filter).retrieveJSON();
    for (String id : List.of("p1", "p2", "p3", "v1", "v2", "v3")) {
      assertEquals(expected.contains(id), json.contains('"' + id + '"'), json);
    }
  }

  @Test
  void comparesCompletedYearsAndIncludesBothEnds() {
    assertFinds(VISITS, yearsBetween(AGE, null, 40), "v1");
    assertFinds(VISITS, yearsBetween(AGE, 41, null), "v2");
    assertFinds(VISITS, yearsBetween(AGE, 40, 41), "v1", "v2");
    assertFinds(VISITS, yearsBetween(AGE, 41, 40));
  }

  @Test
  void anEmptyPeriodNeverMatchesAlsoWithoutEnds() {
    assertFinds(VISITS, yearsBetween(AGE, null, null), "v1", "v2");
    assertFinds(PERSONS, yearsBetween(AGES, null, null), "p1", "p2");
  }

  @Test
  void matchesAnArrayWhenOneElementIsInTheRange() {
    assertFinds(PERSONS, yearsBetween(AGES, null, 10), "p1");
    assertFinds(PERSONS, yearsBetween(AGES, 20, 30), "p2");
    assertFinds(PERSONS, yearsBetween(AGES, 11, 29));
    assertFinds(PERSONS, or(yearsBetween(AGES, null, 9), yearsBetween(AGES, 50, null)), "p1");
  }

  @Test
  void filtersThroughReferencesInBothDirections() {
    assertFinds(PERSONS, f(VISITS_COLUMN, yearsBetween(AGE, 41, null)), "p2");
    assertFinds(VISITS, f(PERSON, yearsBetween(AGES, 50, null)), "v1");
    assertFinds(PERSONS, referencedBy(VISITS, PERSON, yearsBetween(AGE, null, 40)), "p1");
  }

  @Test
  void worksInsideNot() {
    assertFinds(VISITS, not(yearsBetween(AGE, null, 40)), "v2", "v3");
    assertFinds(PERSONS, not(f(VISITS_COLUMN, yearsBetween(AGE, 41, null))), "p1", "p3");
  }

  @ParameterizedTest
  @CsvSource({"born, period", "id, period", "visits, period", "shoe, unknown"})
  void refusesAColumnThatIsNoPeriod(String columnName, String named) {
    Query query = query(PERSONS, yearsBetween(columnName, 1, 2));
    for (Runnable run :
        List.<Runnable>of(
            query::retrieveRows, query::retrieveJSON, () -> query.countDistinct(COUNT))) {
      MolgenisException refused = assertThrows(MolgenisException.class, run::run);
      assertTrue(
          refused.getMessage().contains(named) && refused.getMessage().contains(columnName),
          refused.getMessage());
    }
  }
}
