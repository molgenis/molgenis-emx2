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
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.IN_BIN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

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
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class GroupBreaksTest {

  private static final String SCHEMA_NAME = GroupBreaksTest.class.getSimpleName();
  private static final String PEOPLE = "People";
  private static final String NAME = "name";
  private static final String DISEASE = "disease";
  private static final String DISEASES = "diseases";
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
