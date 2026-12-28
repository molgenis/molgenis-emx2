package org.molgenis.emx2.web.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import io.restassured.response.Response;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;

/** Ranges, ages and genomic positions, on values that the demo does not hold */
@Tag("slow")
class LensValueTest extends LensApiTestBase {

  private static final String SCHEMA = LensValueTest.class.getSimpleName();
  private static final String VIEWER = "LensValueViewer";
  private static final String RANGE = "LensValueRange";
  private static final String POSITION = "position";
  private static final String PERSONS_ONLY = "LensValuePersonsOnly";
  private static final String RANGE_AND_PERSONS = "LensValueRangeAndPersons";

  private static final String MAPPING =
      """
      subject:
        table: Persons
        filters:
          onset: { path: diagnoses.age }
          onsets: { path: onsets }
          seen: { path: seen }
          visits: { path: visits }
          age: { path: born, type: age }
          name: { path: id }
          height: { path: height }
          position:
            path: variants
            type: position
            columns: { build: build, chromosome: chromosome, start: start, stop: stop, ref: ref, alt: alt }
        stratifiers:
          age: { path: born, type: age, groupSize: 10 }
          years: { path: born, type: age }
          onset: { path: diagnoses.age }
          onset_group: { path: diagnoses.age, groupSize: 10 }
      """;

  private static final String[] TENS =
      IntStream.rangeClosed(1, 12).mapToObj(ten -> "P" + ten * 10 + "Y").toArray(String[]::new);
  private static final LocalDate TODAY = LocalDate.now();
  private static String viewer;

  @BeforeAll
  static void setUpValues() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA);
    Schema schema = database.createSchema(SCHEMA);
    createTables(schema);
    insertVariants(schema);
    insertPersons(schema);
    insertDiagnoses(schema);
    insertDurations(schema);
    addUser(VIEWER);
    addUser(RANGE);
    schema.addMember(new Username(VIEWER), Privileges.VIEWER.toString());
    schema.addMember(new Username(RANGE), Privileges.RANGE.toString());
    addUserWithSelectOnPersons(schema, PERSONS_ONLY);
    addUserWithSelectOnPersons(schema, RANGE_AND_PERSONS);
    schema.addMember(new Username(RANGE_AND_PERSONS), Privileges.RANGE.toString());
    viewer = signIn(VIEWER);
  }

  private static void addUserWithSelectOnPersons(Schema schema, String user) {
    addUser(user);
    schema.createRole(user);
    schema.grant(user, new TablePermission("Persons").select(true));
    schema.addMember(new Username(user), user);
  }

  @BeforeEach
  void mapSchema() {
    configure(SCHEMA, MAPPING);
  }

  private static void createTables(Schema schema) {
    schema.create(
        table(
            "Variants",
            column("id").setPkey(),
            column("build"),
            column("chromosome"),
            column("start").setType(INT),
            column("stop").setType(INT),
            column("ref").setType(TEXT),
            column("alt").setType(TEXT)));
    schema.create(
        table(
            "Persons",
            column("id").setPkey(),
            column("born").setType(DATE),
            column("height").setType(INT),
            column("seen").setType(DATE),
            column("visits").setType(DATE_ARRAY),
            column("onsets").setType(PERIOD_ARRAY),
            column("variants").setType(REF_ARRAY).setRefTable("Variants")));
    schema.create(
        table(
            "Diagnoses",
            column("id").setPkey(),
            column("person").setType(REF).setRefTable("Persons"),
            column("age").setType(PERIOD).setGroupBreaks(TENS)));
    schema
        .getTable("Persons")
        .getMetadata()
        .add(column("diagnoses").setType(REFBACK).setRefTable("Diagnoses").setRefBack("person"));
  }

  private static Row variant(
      String id, String build, String chromosome, int start, Integer stop, String ref, String alt) {
    return row(
        "id",
        id,
        "build",
        build,
        "chromosome",
        chromosome,
        "start",
        start,
        "stop",
        stop,
        "ref",
        ref,
        "alt",
        alt);
  }

  private static void insertVariants(Schema schema) {
    schema
        .getTable("Variants")
        .insert(
            variant("v1", "GRCh37", "20", 100, 200, "c", "g"),
            variant("v2", "GRCh37.p13", "chr2", 500, null, "C", "T"),
            variant("v3", "GRCh38", "17", 300, 300, "cg", "Ta"),
            variant("v4", "hg38", "X", 10, 20, "a", "g"),
            variant("v5", "hg19", "5", 1000, 1002, "cgg", "-"),
            variant("v6", "GRCh37", "7", 50, 60, "a", "t"),
            variant("v7", "GRCh37", "8", 700, 800, "a", "t"));
  }

  private static LocalDate yearsAgo(int years) {
    return TODAY.minusYears(years);
  }

  private static void insertPersons(Schema schema) {
    schema
        .getTable("Persons")
        .insert(
            row("id", "p01", "born", yearsAgo(41), "seen", "2020-01-01", "variants", "v1"),
            row("id", "p02", "born", yearsAgo(43), "seen", "2020-06-30", "variants", "v2"),
            row("id", "p03", "born", yearsAgo(47), "seen", "2021-01-01", "variants", "v3"),
            row("id", "p04", "born", yearsAgo(30), "variants", "v4"),
            row("id", "p05", "born", yearsAgo(30).plusDays(1), "variants", "v5"),
            row("id", "p06", "born", yearsAgo(31).plusDays(1), "variants", "v6,v7"),
            row("id", "p07", "born", yearsAgo(31)),
            row("id", "p08", "visits", "2019-01-01,2022-01-01", "onsets", "P10Y,P50Y"),
            row("id", "p09"),
            row("id", "p10"),
            row("id", "p11"),
            row("id", "p12"));
  }

  /** Periods of 40 years with more months or days, one in days only, and one of 41 years */
  private static void insertDurations(Schema schema) {
    schema.create(table("Durations", column("id").setPkey(), column("age").setType(PERIOD)));
    for (String period :
        List.of("P40Y11M29D", "P40Y11M30D", "P40Y52W", "P14965D", "P40Y360D", "P41Y")) {
      schema.getTable("Durations").insert(row("id", period, "age", period));
    }
    schema.getTable("Durations").insert(row("id", "none"));
  }

  private static void insertDiagnoses(Schema schema) {
    schema
        .getTable("Diagnoses")
        .insert(
            row("id", "d1", "person", "p01", "age", "P40Y11M"),
            row("id", "d2", "person", "p02", "age", "P41Y"),
            row("id", "d3", "person", "p03", "age", "P40Y"),
            row("id", "d4", "person", "p04", "age", "P39Y11M29D"));
  }

  private static void assertSubjects(Object query, int subjects) {
    assertEquals(Map.of("subject", subjects), answer(SCHEMA, viewer, query).get("totals"));
  }

  private static Map<?, ?> stratifiers(String user, Object query) {
    return (Map<?, ?>) answer(SCHEMA, signIn(user), query).get("stratifiers");
  }

  @Test
  void rangeOfAgesComparesPeriodsInCompletedYears() {
    assertSubjects(between("onset", null, 40), 3);
    assertSubjects(between("onset", 40, 40), 2);
    assertSubjects(between("onset", 41, null), 1);
    assertSubjects(between("onset", null, 39), 1);
    assertSubjects(between("onset", 41, 40), 0);
    assertSubjects(or(between("onset", null, 39), between("onset", 41, null)), 2);
  }

  @ParameterizedTest
  @CsvSource({
    "P40Y11M29D, 40",
    "P40Y11M30D, 40",
    "P40Y52W, 40",
    "P14965D, 0",
    "P40Y360D, 40",
    "P41Y, 41"
  })
  void filterAndStratifierPutAPeriodInTheSameYear(String period, int years) {
    configure(
        SCHEMA,
        """
        subject:
          table: Durations
          filters:
            age: { path: age }
            name: { path: id }
          stratifiers:
            age: { path: age }
        """);
    Object one = is("name", period);
    int young = years <= 40 ? 1 : 0;
    assertSubjects(and(one, between("age", null, 40)), young);
    assertSubjects(and(one, between("age", 41, null)), 1 - young);
    assertSubjects(and(one, between("age", years, years)), 1);
    assertEquals(Map.of(String.valueOf(years), 1), stratifiers(VIEWER, one).get("age"));
  }

  @Test
  void rangeOnAnArrayNeedsOneElementInTheRange() {
    assertSubjects(between("onsets", null, 10), 1);
    assertSubjects(between("onsets", 20, 30), 0);
    assertSubjects(between("visits", "2020-01-01", "2021-12-31"), 0);
    assertSubjects(between("visits", "2022-01-01", null), 1);
  }

  @Test
  void rangeOfDatesIncludesBothEnds() {
    assertSubjects(between("seen", "2020-01-01", "2020-06-30"), 2);
    assertSubjects(between("seen", "2020-01-02", null), 2);
    assertSubjects(between("seen", null, "2020-12-31"), 2);
  }

  @Test
  void ageTurnsOnTheBirthday() {
    assertSubjects(between("age", 30, 30), 2);
    assertSubjects(between("age", null, 29), 1);
    assertSubjects(between("age", 31, 31), 1);
    assertSubjects(between("age", 31, null), 4);
    assertSubjects(between("age", 0, null), 7);
  }

  @Test
  void stratifierCountsCompletedYears() {
    Map<?, ?> exact = stratifiers(VIEWER, or());
    assertEquals(Map.of("20", 1, "30", 3, "40", 3), exact.get("age"));
    assertEquals(Map.of("29", 1, "30", 2, "31", 1, "41", 1, "43", 1, "47", 1), exact.get("years"));
    assertEquals(Map.of("39", 1, "40", 2, "41", 1), exact.get("onset"));
    assertEquals(Map.of("30", 1, "40", 3), exact.get("onset_group"));
  }

  @Test
  void groupOfAgesIsCountedBeforeItIsRounded() {
    configure(
        SCHEMA,
        """
        subject:
          table: Persons
          stratifiers:
            onset_group: { path: diagnoses.age, groupSize: 10 }
        """);
    assertEquals(Map.of("30", 1, "40", 3), stratifiers(VIEWER, or()).get("onset_group"));
    assertEquals(Map.of("30", 10, "40", 10), stratifiers(RANGE, or()).get("onset_group"));
  }

  @Test
  void ageStratifierNeedsViewerOrTheGroupsOfTheSchema() {
    String range = signIn(RANGE);
    for (String stratifier :
        List.of("born, type: age, groupSize: 10", "diagnoses.age", "diagnoses.age, groupSize: 5")) {
      configure(
          SCHEMA, "subject: { table: Persons, stratifiers: { x: { path: " + stratifier + " } } }");
      assertRefused(post(SCHEMA, range, json(or())), 403, "VIEWER");
    }
  }

  @Test
  void highestAgeGroupIsOpen() {
    configure(
        SCHEMA,
        """
        subject:
          table: Persons
          stratifiers:
            onset: { path: diagnoses.age, groupSize: 41 }
            wide: { path: diagnoses.age, groupSize: 200 }
        """);
    assertEquals(
        Map.of("onset", Map.of("0", 3, "41", 1), "wide", Map.of("0", 4)),
        stratifiers(VIEWER, or()));
  }

  @ParameterizedTest
  @CsvSource({
    "20:150, 1",
    "20:100, 1",
    "20:200, 1",
    "20:99, 0",
    "20:201, 0",
    "20:50-100, 1",
    "20:200-900, 1",
    "20:1-99, 0",
    "chr20:150, 1",
    "CHR20:150, 1",
    "GRCh37:20:150, 1",
    "hg19:20:150, 1",
    "GRCh38:20:150, 0",
    "T2T-CHM13:20:150, 0",
    "hg18:20:150, 0",
    "2:500, 1",
    "2:499, 0",
    "2:501, 0",
    "2:400-600, 1",
    "GRCh37:2:500, 1",
    "GRCh37.p13:2:500, 1",
    "GRCh37.p12:2:500, 0",
    "hg38:17:300, 1",
    "hg38:x:15, 1",
    "GRCh38:chrX:15, 1",
    "GRCh37:5:1001, 1",
    "20:100:C:G, 1",
    "20:101:c:g, 0",
    "17:300:CG:ta, 1",
    "17:300:c:ta, 0",
    "17:300:g:ta, 0",
    "17:300:cg:t, 0",
    "17:300:cg:taa, 0",
    "5:1000:cgg:-, 1",
    "5:1000:cg:-, 0",
    "7:700, 0"
  })
  void positionMatchesOverlapOrExactAlleles(String position, int subjects) {
    assertSubjects(is(POSITION, position), subjects);
  }

  @Test
  void allPartsOfAPositionMatchOnOneVariant() {
    assertSubjects(is(POSITION, "7:55"), 1);
    assertSubjects(is(POSITION, "8:750"), 1);
    assertSubjects(is(POSITION, "7:750"), 0);
    assertSubjects(is(POSITION, "8:55"), 0);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "20",
        "20:",
        "20:abc",
        "20:0",
        "20:-5",
        "20:200-100",
        "20:1-2-3",
        "20:99999999999",
        "20:100:c",
        "20:100::g",
        "20:100:%:g",
        "20:100:_:g",
        "20:100-200:c:g",
        "hg19:20:100:c:g:x",
        "20 :100"
      })
  void positionInAnotherFormIsRefusedWithTheForms(String position) {
    assertRefused(post(SCHEMA, viewer, json(is(POSITION, position))), 400, POSITION, "chr:pos-end");
  }

  @ParameterizedTest
  @MethodSource("org.molgenis.emx2.web.lens.LensValueTest#wrongRanges")
  void rangeOfTheWrongShapeIsRefused(String key, Object value) {
    assertRefused(
        post(SCHEMA, viewer, json(Map.of("key", key, "type", "BETWEEN", "value", value))),
        400,
        "filter key '" + key + "'");
  }

  static List<Object[]> wrongRanges() {
    return List.of(
        new Object[] {"age", 5},
        new Object[] {"age", "5"},
        new Object[] {"age", List.of(1, 2)},
        new Object[] {"age", Map.of()},
        new Object[] {"age", Map.of("mni", 1)},
        new Object[] {"age", Map.of("min", 1, "mex", 2)},
        new Object[] {"age", Map.of("min", "1")},
        new Object[] {"age", Map.of("min", 1.5)},
        new Object[] {"age", Map.of("min", -1)},
        new Object[] {"onset", Map.of("max", 100000)},
        new Object[] {"onset", Map.of("max", "2020-01-01")},
        new Object[] {"seen", Map.of("min", 2020)},
        new Object[] {"seen", Map.of("min", "2020-13-01")},
        new Object[] {"seen", Map.of("min", "2020-1-1")},
        new Object[] {"seen", Map.of("min", "+10000-01-01")},
        new Object[] {"name", Map.of("min", 1)},
        new Object[] {"height", Map.of("min", 1)},
        new Object[] {"position", Map.of("min", 1)});
  }

  @Test
  void ageIsOnlyAskedAsARange() {
    assertRefused(post(SCHEMA, viewer, json(is("age", "30"))), 400, "EQUALS", "filter key 'age'");
  }

  @Test
  void periodIsOnlyAskedAsARangeUnlessTheCodeStandsForAnEmptyColumn() {
    configure(
        SCHEMA,
        """
        subject:
          table: Durations
          filters:
            age:
              path: age
              values: { unknown: [null], old: P41Y, either: [null, P41Y] }
        """);
    for (Object value : List.of("P41Y", "old", "either", List.of("unknown", "P41Y"), "40")) {
      assertRefused(
          post(SCHEMA, viewer, json(is("age", value))),
          400,
          "Unsupported type 'EQUALS' for filter key 'age'");
    }
    assertSubjects(is("age", "unknown"), 1);
  }

  @Test
  void positionQueryNeedsViewerOnTheTableOfVariants() {
    configure(
        SCHEMA,
        """
        subject:
          table: Persons
          filters:
            position:
              path: variants
              type: position
              columns: { build: build, chromosome: chromosome, start: start, stop: stop, ref: ref, alt: alt }
        """);
    Object query = is(POSITION, "20:150");
    String personsOnly = signIn(PERSONS_ONLY);
    assertRefused(post(SCHEMA, personsOnly, json(query)), 403, "Range");
    String rangeOnVariants = signIn(RANGE_AND_PERSONS);
    assertEquals(Map.of("subject", 12), answer(SCHEMA, rangeOnVariants, or()).get("totals"));
    assertRefused(post(SCHEMA, rangeOnVariants, json(query)), 403, "VIEWER", "Variants");
  }

  @Test
  void longTextIsShortenedInARefusal() {
    String text = "x".repeat(100_000);
    for (Object query :
        List.of(
            is(POSITION, text),
            is("seen", text),
            is(text, "1"),
            Map.of("key", "name", "type", text, "value", "1"),
            Map.of("operand", text, "children", List.of()))) {
      Response response = post(SCHEMA, viewer, json(query));
      assertRefused(response, 400, "xxxxxxxxxx...");
      assertTrue(response.asString().length() < 500, "length " + response.asString().length());
    }
  }
}
