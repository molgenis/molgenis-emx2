package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.DATETIME;
import static org.molgenis.emx2.ColumnType.DECIMAL;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.LONG;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class CubeBinsTest {

  private static final String SCHEMA_NAME = CubeBinsTest.class.getSimpleName();
  private static final String PEOPLE = "People";
  private static final String COUNT = "_count";
  private static final String NAME = "name";
  private static final String DISEASE = "disease";
  private static final String DISEASES = "diseases";
  private static final String CUBE = "{\"People_cube\":[";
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

  private static String cube(SelectColumn... columns) {
    return database.getSchema(SCHEMA_NAME).cube(PEOPLE).select(columns).retrieveJSON();
  }

  static Stream<Arguments> binForms() {
    return Stream.of(
        Arguments.of(
            "number boundaries: outer bins open, a boundary opens the bin it starts",
            "age",
            "[{\"_count\":1,\"age\":{\"from\":null,\"to\":18}},"
                + "{\"_count\":2,\"age\":{\"from\":18,\"to\":65}},"
                + "{\"_count\":1,\"age\":{\"from\":65,\"to\":null}},"
                + "{\"_count\":2,\"age\":null}]"),
        Arguments.of(
            "decimal boundaries, typed as decimals",
            "weight",
            "[{\"_count\":1,\"weight\":{\"from\":null,\"to\":50.5}},"
                + "{\"_count\":1,\"weight\":{\"from\":50.5,\"to\":80.0}},"
                + "{\"_count\":1,\"weight\":{\"from\":80.0,\"to\":null}},"
                + "{\"_count\":3,\"weight\":null}]"),
        Arguments.of(
            "long boundaries beyond the int range",
            "big",
            "[{\"_count\":1,\"big\":{\"from\":null,\"to\":10000000000}},"
                + "{\"_count\":2,\"big\":{\"from\":10000000000,\"to\":null}},"
                + "{\"_count\":3,\"big\":null}]"),
        Arguments.of(
            "date boundaries",
            "seen",
            "[{\"_count\":1,\"seen\":{\"from\":null,\"to\":\"2000-01-01\"}},"
                + "{\"_count\":1,\"seen\":{\"from\":\"2000-01-01\",\"to\":\"2010-01-01\"}},"
                + "{\"_count\":1,\"seen\":{\"from\":\"2010-01-01\",\"to\":null}},"
                + "{\"_count\":3,\"seen\":null}]"),
        Arguments.of(
            "datetime boundaries keep the time part",
            "stamp",
            "[{\"_count\":1,\"stamp\":{\"from\":null,\"to\":\"2000-01-01T00:00:00\"}},"
                + "{\"_count\":2,\"stamp\":{\"from\":\"2000-01-01T00:00:00\",\"to\":null}},"
                + "{\"_count\":3,\"stamp\":null}]"),
        Arguments.of(
            "date period of five years",
            "born",
            "[{\"_count\":2,\"born\":{\"from\":\"2000-01-01\",\"to\":\"2005-01-01\"}},"
                + "{\"_count\":1,\"born\":{\"from\":\"2005-01-01\",\"to\":\"2010-01-01\"}},"
                + "{\"_count\":3,\"born\":null}]"),
        Arguments.of(
            "datetime without bins stays per year and keeps the time part",
            "logged",
            "[{\"_count\":1,\"logged\":{\"from\":\"2001-01-01T00:00:00\",\"to\":\"2002-01-01T00:00:00\"}},"
                + "{\"_count\":5,\"logged\":null}]"),
        Arguments.of(
            "date without bins stays per year",
            "collected",
            "[{\"_count\":1,\"collected\":{\"from\":\"2001-01-01\",\"to\":\"2002-01-01\"}},"
                + "{\"_count\":5,\"collected\":null}]"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("binForms")
  void binnedColumn_groupsByItsBinAndReturnsFromAndTo(String name, String column, String groups) {
    assertEquals("{\"People_cube\":" + groups + "}", cube(s(COUNT), s(column)));
  }

  @Test
  void numberColumnWithoutBins_cannotBeADimension() {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> cube(s(COUNT), s("visits")));
    assertTrue(exception.getMessage().contains("cannot be a dimension"));
  }

  @Test
  void levelTwo_rollsATermUpToItsAncestorAndKeepsATermAboveThatDepth() {
    assertEquals(
        CUBE
            + "{\"_count\":1,\"disease\":{\"name\":\"cardio\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"heart\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"loop\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"vessel\"}},"
            + "{\"_count\":1,\"disease\":null}]}",
        cube(s(COUNT), s(DISEASE, s(NAME)).level(2)));
  }

  @Test
  void levelOne_rollsEveryTermUpToItsTopTerm() {
    assertEquals(
        CUBE
            + "{\"_count\":3,\"disease\":{\"name\":\"cardio\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"loop\"}},"
            + "{\"_count\":1,\"disease\":null}]}",
        cube(s(COUNT), s(DISEASE, s(NAME)).level(1)));
  }

  @Test
  void levelDeeperThanAnyTerm_leavesEveryTermAsItIsAndATermWithoutATopTermToo() {
    assertEquals(
        CUBE
            + "{\"_count\":1,\"disease\":{\"name\":\"arrhythmia\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"cardio\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"loop\"}},"
            + "{\"_count\":1,\"disease\":{\"name\":\"vessel\"}},"
            + "{\"_count\":1,\"disease\":null}]}",
        cube(s(COUNT), s(DISEASE, s(NAME)).level(9)));
  }

  @Test
  void levelOnAnArray_countsARootOncePerAncestorEvenWithTwoTermsUnderIt() {
    assertEquals(
        CUBE
            + "{\"_count\":1,\"diseases\":{\"name\":\"cardio\"}},"
            + "{\"_count\":1,\"diseases\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":1,\"diseases\":{\"name\":\"heart\"}},"
            + "{\"_count\":1,\"diseases\":{\"name\":\"vessel\"}},"
            + "{\"_count\":3,\"diseases\":null}]}",
        cube(s(COUNT), s(DISEASES, s(NAME)).level(2)));
  }

  @Test
  void levelOnAnOntologyColumnWhoseTableHasNoParent_isRejected() {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> cube(s(COUNT), s("odd", s(NAME)).level(2)));
    assertTrue(exception.getMessage().contains("to have a parent column"), exception.getMessage());
  }

  @Test
  void levelBelowOne_isRejected() {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> cube(s(COUNT), s(DISEASE, s(NAME)).level(0)));
    assertTrue(exception.getMessage().contains("level"));
  }

  @Test
  void levelOnAColumnThatIsNoOntology_isRejected() {
    Schema schema = database.getSchema(SCHEMA_NAME);
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () -> schema.cube(PEOPLE).select(s(COUNT), s("age").level(2)).retrieveJSON());
    assertTrue(exception.getMessage().contains("level"));
  }

  static Stream<Arguments> invalidBins() {
    return Stream.of(
        Arguments.of("boundaries that do not ascend", column("x").setType(INT), "65,18"),
        Arguments.of("a boundary twice", column("x").setType(INT), "18,18"),
        Arguments.of("a boundary that is no number", column("x").setType(INT), "18,old"),
        Arguments.of("a decimal on an int column", column("x").setType(INT), "18.5"),
        Arguments.of("a period on a number", column("x").setType(INT), "5 years"),
        Arguments.of("a boundary that is no date", column("x").setType(DATE), "2000-13-01"),
        Arguments.of("a period that is no number of years", column("x").setType(DATE), "x years"),
        Arguments.of("a period of zero years", column("x").setType(DATE), "0 years"),
        Arguments.of("an empty break", column("x").setType(INT), " "),
        Arguments.of("an empty break between two others", column("x").setType(INT), "18, ,65"),
        Arguments.of("bins on a string", column("x").setType(STRING), "1,2"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidBins")
  void invalidGroupBreaks_areRejectedWhenTheColumnIsSaved(String name, Column column, String bins) {
    database.dropSchemaIfExists(VALIDATION_SCHEMA);
    Schema schema = database.createSchema(VALIDATION_SCHEMA);
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () ->
                schema.create(
                    table("T", column("id").setPkey(), column.setGroupBreaks(bins.split(",")))));
    assertTrue(exception.getMessage().contains("groupBreaks"), exception.getMessage());
  }
}
