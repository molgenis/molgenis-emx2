package org.molgenis.emx2.sql.groupby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.DATETIME;
import static org.molgenis.emx2.ColumnType.DECIMAL;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.INT_ARRAY;
import static org.molgenis.emx2.ColumnType.LONG;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.PERIOD;
import static org.molgenis.emx2.ColumnType.PERIOD_ARRAY;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.IN_BIN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class GroupBreaksTest {

  private static final String SCHEMA_NAME = GroupBreaksTest.class.getSimpleName();
  private static final String PEOPLE = "People";
  private static final String COUNT = "_count";
  private static final String NAME = "name";
  private static final String DISEASE = "disease";
  private static final String DISEASES = "diseases";
  private static final String GROUP_BY = "{\"People_groupBy\":[";
  private static final String VALIDATION_SCHEMA = SCHEMA_NAME + "_validation";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME);
    Schema schema = database.createSchema(SCHEMA_NAME);
    schema.create(
        table("Diseases").setTableType(TableType.ONTOLOGIES),
        table("Plain", column("name").setPkey()));
    schema
        .getTable("Diseases")
        .insert(
            row(NAME, "cardio"),
            row(NAME, "diabetes"),
            row(NAME, "tumour"),
            row(NAME, "loop", "parent", "loop"));
    schema
        .getTable("Diseases")
        .insert(row(NAME, "heart", "parent", "cardio"), row(NAME, "vessel", "parent", "cardio"));
    schema
        .getTable("Diseases")
        .insert(
            row(NAME, "arrhythmia", "parent", "heart"),
            row(NAME, "hypertension", "parent", "heart"));
    schema.create(
        table(
            PEOPLE,
            column("id").setPkey(),
            column("age").setType(INT).setGroupBreaks("18", "65"),
            column("weight").setType(DECIMAL).setGroupBreaks("50.5", "80"),
            column("big").setType(LONG).setGroupBreaks("10000000000"),
            column("visits").setType(INT),
            column("born").setType(DATE).setGroupBreaks("5 years"),
            column("seen").setType(DATE).setGroupBreaks("2000-01-01", "2010-01-01"),
            column("stamp").setType(DATETIME).setGroupBreaks("2000-01-01"),
            column("collected").setType(DATE),
            column("logged").setType(DATETIME),
            column("odd").setType(ONTOLOGY).setRefTable("Plain"),
            column(DISEASE).setType(ONTOLOGY).setRefTable("Diseases"),
            column(DISEASES).setType(ONTOLOGY_ARRAY).setRefTable("Diseases")));
    schema
        .getTable(PEOPLE)
        .insert(
            row(
                "id",
                "p1",
                "age",
                10,
                "weight",
                50.0,
                "big",
                5,
                "born",
                "2001-05-05",
                "seen",
                "1999-12-31",
                "stamp",
                "1999-12-31T23:00:00",
                "collected",
                "2001-05-05",
                "logged",
                "2001-02-03T04:05:06",
                DISEASE,
                "arrhythmia",
                DISEASES,
                "arrhythmia,hypertension"),
            row(
                "id",
                "p2",
                "age",
                18,
                "weight",
                50.5,
                "big",
                10000000000L,
                "born",
                "2004-12-31",
                "seen",
                "2000-01-01",
                "stamp",
                "2000-01-01T00:00:00",
                DISEASE,
                "cardio",
                DISEASES,
                "cardio"),
            row(
                "id",
                "p3",
                "age",
                64,
                "weight",
                80,
                "big",
                10000000001L,
                "born",
                "2005-01-01",
                "seen",
                "2010-01-01",
                "stamp",
                "2009-12-31T23:59:59",
                DISEASE,
                "vessel",
                DISEASES,
                "vessel,diabetes"),
            row("id", "p4", "age", 65, DISEASE, "diabetes"),
            row("id", "p5", DISEASE, "loop"),
            row("id", "p6"));
  }

  private static String groupBy(SelectColumn... columns) {
    return database.getSchema(SCHEMA_NAME).groupBy(PEOPLE).select(columns).retrieveJSON();
  }

  static Stream<Arguments> binForms() {
    return Stream.of(
        Arguments.of(
            "number breaks: outer bins open, a break opens the bin it starts",
            "age",
            "[{\"_count\":1,\"age\":{\"name\":\",18\",\"label\":\"under 18\"}},"
                + "{\"_count\":2,\"age\":{\"name\":\"18,65\",\"label\":\"18 to 65\"}},"
                + "{\"_count\":1,\"age\":{\"name\":\"65,\",\"label\":\"65 and over\"}},"
                + "{\"_count\":2,\"age\":null}]"),
        Arguments.of(
            "decimal breaks, typed as decimals",
            "weight",
            "[{\"_count\":1,\"weight\":{\"name\":\",50.5\",\"label\":\"under 50.5\"}},"
                + "{\"_count\":1,\"weight\":{\"name\":\"50.5,80\",\"label\":\"50.5 to 80\"}},"
                + "{\"_count\":1,\"weight\":{\"name\":\"80,\",\"label\":\"80 and over\"}},"
                + "{\"_count\":3,\"weight\":null}]"),
        Arguments.of(
            "long breaks beyond the int range",
            "big",
            "[{\"_count\":1,\"big\":{\"name\":\",10000000000\",\"label\":\"under 10,000,000,000\"}},"
                + "{\"_count\":2,\"big\":{\"name\":\"10000000000,\",\"label\":\"10,000,000,000 and over\"}},"
                + "{\"_count\":3,\"big\":null}]"),
        Arguments.of(
            "date breaks",
            "seen",
            "[{\"_count\":1,\"seen\":{\"name\":\",2000-01-01\",\"label\":\"before 2000-01-01\"}},"
                + "{\"_count\":1,\"seen\":{\"name\":\"2000-01-01,2010-01-01\",\"label\":\"2000-01-01 to 2010-01-01\"}},"
                + "{\"_count\":1,\"seen\":{\"name\":\"2010-01-01,\",\"label\":\"from 2010-01-01\"}},"
                + "{\"_count\":3,\"seen\":null}]"),
        Arguments.of(
            "datetime breaks keep the time part",
            "stamp",
            "[{\"_count\":1,\"stamp\":{\"name\":\",2000-01-01T00:00:00\",\"label\":\"before 2000-01-01T00:00:00\"}},"
                + "{\"_count\":2,\"stamp\":{\"name\":\"2000-01-01T00:00:00,\",\"label\":\"from 2000-01-01T00:00:00\"}},"
                + "{\"_count\":3,\"stamp\":null}]"),
        Arguments.of(
            "date period of five years",
            "born",
            "[{\"_count\":2,\"born\":{\"name\":\"2000-01-01,2005-01-01\",\"label\":\"2000-01-01 to 2005-01-01\"}},"
                + "{\"_count\":1,\"born\":{\"name\":\"2005-01-01,2010-01-01\",\"label\":\"2005-01-01 to 2010-01-01\"}},"
                + "{\"_count\":3,\"born\":null}]"),
        Arguments.of(
            "datetime without breaks stays per year and keeps the time part",
            "logged",
            "[{\"_count\":1,\"logged\":{\"name\":\"2001-01-01T00:00:00,2002-01-01T00:00:00\",\"label\":\"2001\"}},"
                + "{\"_count\":5,\"logged\":null}]"),
        Arguments.of(
            "date without breaks stays per year",
            "collected",
            "[{\"_count\":1,\"collected\":{\"name\":\"2001-01-01,2002-01-01\",\"label\":\"2001\"}},"
                + "{\"_count\":5,\"collected\":null}]"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("binForms")
  void binnedColumn_groupsByItsBin_andAnswersNameAndLabel(
      String name, String column, String groups) {
    assertEquals("{\"People_groupBy\":" + groups + "}", groupBy(s(COUNT), s(column)));
  }

  @Test
  void levelTwo_rollsATermUpToItsAncestorAndKeepsATermAboveThatDepth() {
    assertEquals(
        GROUP_BY
            + "{\"_count\":1,\"disease\":{\"name\":\"cardio\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"heart\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"loop\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"vessel\"}},"
            + "{\"_count\":1,\"disease\":null}]}",
        groupBy(s(COUNT), s(DISEASE, s(NAME)).level(2)));
  }

  @Test
  void levelOne_rollsEveryTermUpToItsTopTerm() {
    assertEquals(
        GROUP_BY
            + "{\"_count\":3,\"disease\":{\"name\":\"cardio\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"loop\"}},"
            + "{\"_count\":1,\"disease\":null}]}",
        groupBy(s(COUNT), s(DISEASE, s(NAME)).level(1)));
  }

  @Test
  void levelDeeperThanAnyTerm_leavesEveryTermAsItIsAndATermWithoutATopTermToo() {
    assertEquals(
        GROUP_BY
            + "{\"_count\":1,\"disease\":{\"name\":\"arrhythmia\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"cardio\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"loop\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"vessel\"}},"
            + "{\"_count\":1,\"disease\":null}]}",
        groupBy(s(COUNT), s(DISEASE, s(NAME)).level(9)));
  }

  @Test
  void levelOnAnArray_countsABaseRowOncePerAncestorEvenWithTwoTermsUnderIt() {
    assertEquals(
        GROUP_BY
            + "{\"_count\":1,\"diseases\":{\"name\":\"cardio\"}},"
            + "{\"_count\":1,\"diseases\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":1,\"diseases\":{\"name\":\"heart\"}},"
            + "{\"_count\":1,\"diseases\":{\"name\":\"vessel\"}},"
            + "{\"_count\":3,\"diseases\":null}]}",
        groupBy(s(COUNT), s(DISEASES, s(NAME)).level(2)));
  }

  @Test
  void levelOnAnOntologyColumnWhoseTableHasNoParent_isRejected() {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> groupBy(s(COUNT), s("odd", s(NAME)).level(2)));
    assertTrue(exception.getMessage().contains("to have a parent column"), exception.getMessage());
  }

  @Test
  void levelBelowOne_isRejected() {
    MolgenisException exception =
        assertThrows(
            MolgenisException.class, () -> groupBy(s(COUNT), s(DISEASE, s(NAME)).level(0)));
    assertTrue(exception.getMessage().contains("level"));
  }

  @Test
  void levelOnAColumnThatIsNoOntology_isRejected() {
    Schema schema = database.getSchema(SCHEMA_NAME);
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () -> schema.groupBy(PEOPLE).select(s(COUNT), s("age").level(2)).retrieveJSON());
    assertTrue(exception.getMessage().contains("level"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"age", "weight", "big", "born", "seen", "stamp", "collected", "logged"})
  void theNameOfABin_filtersOnTheRowsOfThatBin(String column) throws JsonProcessingException {
    for (JsonNode group :
        new ObjectMapper().readTree(groupBy(s(COUNT), s(column))).get("People_groupBy")) {
      if (!group.get(column).isNull()) {
        String bin = group.get(column).get(NAME).asText();
        Query inBin = database.getSchema(SCHEMA_NAME).query(PEOPLE).where(f(column, IN_BIN, bin));
        assertEquals(group.get(COUNT).asInt(), inBin.retrieveRows().size(), bin);
      }
    }
  }

  @Test
  void severalBins_giveTheRowsOfEachBin_andAnArrayNeedsOneElement() {
    Schema schema = database.dropCreateSchema(SCHEMA_NAME + "_inBin");
    schema.create(
        table(
            PEOPLE,
            column("id").setPkey(),
            column("numbers").setType(INT_ARRAY),
            column("until").setType(DATE),
            column("age").setType(PERIOD).setGroupBreaks("P18Y", "P65Y")));
    schema
        .getTable(PEOPLE)
        .insert(
            row("id", "a", "numbers", "1,70", "until", "9999-12-31"),
            row("id", "b", "numbers", "18", "age", "P17Y11M"),
            row("id", "c", "numbers", "65", "until", "2020-01-01", "age", "P18Y"),
            row("id", "d"));
    assertEquals("a", idsInBin(schema, "numbers", ",18"));
    assertEquals("b", idsInBin(schema, "numbers", "18,65"));
    assertEquals("a,b", idsInBin(schema, "numbers", ",2", "18,19"));
    assertEquals("a", idsInBin(schema, "until", "9999-01-01,+10000-01-01"));
    assertEquals("b", idsInBin(schema, "age", ",P18Y"));
    assertEquals("c", idsInBin(schema, "age", "P18Y,P65Y"));
  }

  private static String idsInBin(Schema schema, String column, Object... bins) {
    return schema.query(PEOPLE).where(f(column, IN_BIN, bins)).retrieveRows().stream()
        .map(row -> row.getString("id"))
        .sorted()
        .collect(Collectors.joining(","));
  }

  @ParameterizedTest
  @ValueSource(strings = {"18", "18,65,80", ",", "65,18", "18,18", "old,65", "18.5,65", "18..65"})
  void aBinThatIsNoRange_isRefused(String bin) {
    Query query = database.getSchema(SCHEMA_NAME).query(PEOPLE).where(f("age", IN_BIN, bin));
    MolgenisException exception = assertThrows(MolgenisException.class, query::retrieveRows);
    assertTrue(exception.getMessage().contains("such as '18,65'"), exception.getMessage());
  }

  @Test
  void aPeriod_countsInWholeYears_withoutItsDays() {
    Schema schema = database.dropCreateSchema(SCHEMA_NAME + "_period");
    schema.create(
        table(
            PEOPLE,
            column("id").setPkey(),
            column("age").setType(PERIOD).setGroupBreaks("P0Y", "P1Y", "P40Y"),
            column("ages").setType(PERIOD_ARRAY).setGroupBreaks("P40Y"),
            column("noBreaks").setType(PERIOD)));
    schema
        .getTable(PEOPLE)
        .insert(
            row("id", "400 days", "age", "P400D", "ages", "P39Y,P40Y,P41Y"),
            row("id", "12 months", "age", "P12M"),
            row("id", "almost 40", "age", "P39Y11M30D"),
            row("id", "40", "age", "P40Y"),
            row("id", "no age"));
    assertEquals(
        GROUP_BY
            + "{\"_count\":1,\"age\":{\"name\":\"P0Y,P1Y\",\"label\":\"0 to 1\"}},"
            + "{\"_count\":2,\"age\":{\"name\":\"P1Y,P40Y\",\"label\":\"1 to 40\"}},"
            + "{\"_count\":1,\"age\":{\"name\":\"P40Y,\",\"label\":\"40 and over\"}},"
            + "{\"_count\":1,\"age\":null}]}",
        schema.groupBy(PEOPLE).select(s(COUNT), s("age")).retrieveJSON());
    assertEquals(
        GROUP_BY
            + "{\"_count\":1,\"ages\":{\"name\":\",P40Y\",\"label\":\"under 40\"}},"
            + "{\"_count\":1,\"ages\":{\"name\":\"P40Y,\",\"label\":\"40 and over\"}},"
            + "{\"_count\":4,\"ages\":null}]}",
        schema.groupBy(PEOPLE).select(s(COUNT), s("ages")).retrieveJSON());
    assertEquals("400 days", idsInBin(schema, "age", ",P1Y"));
    assertEquals("12 months,almost 40", idsInBin(schema, "age", "P1Y,P40Y"));
    assertEquals("almost 40", idsInBin(schema, "age", "P30Y,P40Y"));
    assertEquals("400 days", idsInBin(schema, "ages", "P41Y,"));
    Query withoutBreaks = schema.groupBy(PEOPLE).select(s(COUNT), s("noBreaks"));
    MolgenisException exception =
        assertThrows(MolgenisException.class, withoutBreaks::retrieveJSON);
    assertTrue(
        exception.getMessage().contains("cannot be a dimension without 'groupBreaks'"),
        exception.getMessage());
  }

  static Stream<Arguments> invalidGroupBreaks() {
    return Stream.of(
        Arguments.of("breaks that do not ascend", column("x").setType(INT), "65,18"),
        Arguments.of("a break twice", column("x").setType(INT), "18,18"),
        Arguments.of("a break that is no number", column("x").setType(INT), "18,old"),
        Arguments.of("a decimal on an int column", column("x").setType(INT), "18.5"),
        Arguments.of("a period on a number", column("x").setType(INT), "5 years"),
        Arguments.of("a break that is no date", column("x").setType(DATE), "2000-13-01"),
        Arguments.of("a period that is no number of years", column("x").setType(DATE), "x years"),
        Arguments.of("a period of zero years", column("x").setType(DATE), "0 years"),
        Arguments.of("an empty break", column("x").setType(INT), " "),
        Arguments.of("an empty break between two others", column("x").setType(INT), "18, ,65"),
        Arguments.of("breaks on a string", column("x").setType(STRING), "1,2"),
        Arguments.of("a period with months", column("x").setType(PERIOD), "P0Y,P18Y6M"),
        Arguments.of("a period of months", column("x").setType(PERIOD), "P12M"),
        Arguments.of("a period with days", column("x").setType(PERIOD), "P18Y1D"),
        Arguments.of("periods that do not ascend", column("x").setType(PERIOD), "P65Y,P18Y"),
        Arguments.of("a number on a period", column("x").setType(PERIOD), "18,65"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidGroupBreaks")
  void invalidGroupBreaks_areRejectedWhenTheColumnIsSaved(
      String name, Column column, String breaks) {
    database.dropSchemaIfExists(VALIDATION_SCHEMA);
    Schema schema = database.createSchema(VALIDATION_SCHEMA);
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () ->
                schema.create(
                    table("T", column("id").setPkey(), column.setGroupBreaks(breaks.split(",")))));
    assertTrue(exception.getMessage().contains("groupBreaks"), exception.getMessage());
  }
}
