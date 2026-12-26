package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.AggregateLevel.COUNT;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.PERIOD;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.ColumnType.STRING_ARRAY;
import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.not;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.FilterBean.referencedBy;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.CountGroup;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;

class TestCountDistinct {
  private static final String SCHEMA_NAME = TestCountDistinct.class.getSimpleName();
  private static final String LATE_SUBCLASS_SCHEMA = SCHEMA_NAME + "_lateSubclass";
  private static final String ONTOLOGY_SCHEMA = SCHEMA_NAME + "_ontology";
  private static final String OTHER_SCHEMA = SCHEMA_NAME + "_other";
  private static final String PREFIX = SCHEMA_NAME + "_";

  private static final String TERMS = "Terms";
  private static final String PATIENTS = "Patients";
  private static final String EVENTS = "Events";
  private static final String OBSERVATIONS = "Observations";
  private static final String DIAGNOSES = "Diagnoses";
  private static final String MATERIALS = "Materials";
  private static final String SAMPLES = "Samples";
  private static final String SLIDES = "Slides";
  private static final String CASES = "Cases";
  private static final String CASE_VISITS = "CaseVisits";
  private static final String CASE_GROUPS = "CaseGroups";
  private static final String CLINICS = "Clinics";
  private static final String REFERRALS = "Referrals";
  private static final String DURATIONS = "Durations";

  private static final String ID = "id";
  private static final String GENDER = "gender";
  private static final String BIRTH_DATE = "date of birth";
  private static final String TAGS = "tags";
  private static final String PLACE = "place";
  private static final String SUBJECTS = "patients";
  private static final String OBSERVATION = "observation";
  private static final String CODE = "code";
  private static final String SYMPTOMS = "symptoms";
  private static final String AGE = "age at diagnosis";
  private static final String OBSERVATIONS_COLUMN = "observations";
  private static final String DIAGNOSES_COLUMN = "diagnoses";
  private static final String DONOR = "donor";
  private static final String DONORS = "donors";
  private static final String TYPE = "type";
  private static final String SITE = "site";
  private static final String NUMBER = "number";
  private static final String COLOR = "color";
  private static final String CASE = "case";
  private static final String CASES_COLUMN = "cases";
  private static final String OUTCOME = "outcome";
  private static final String VISITS_COLUMN = "visits";
  private static final String GROUPS_COLUMN = "groups";
  private static final String CLINIC = "clinic";
  private static final String CITY = "city";
  private static final String DURATION = "duration";
  private static final String VIEWER_THEN_AGGREGATOR = "ViewerThenAggregator";
  private static final String VIEWER_THEN_RANGE = "ViewerThenRange";

  private static final String FEMALE = "female";
  private static final String MALE = "male";
  private static final String FLU = "flu";
  private static final String COLD = "cold";
  private static final String COUGH = "cough";
  private static final String FEVER = "fever";
  private static final String SERUM = "serum";
  private static final String UNKNOWN = "unknown";
  private static final String QUOTED = "x' OR '1'='1\"; DROP TABLE \"Patients\"; --";

  private static final List<String> DIAGNOSIS_PATH =
      List.of(OBSERVATIONS_COLUMN, DIAGNOSES_COLUMN, CODE);
  private static final List<String> AGE_PATH = List.of(OBSERVATIONS_COLUMN, DIAGNOSES_COLUMN, AGE);

  private static Database database;

  @BeforeAll
  static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME);
    database.dropSchemaIfExists(ONTOLOGY_SCHEMA);
    database.dropSchemaIfExists(OTHER_SCHEMA);
    Schema ontologies = database.createSchema(ONTOLOGY_SCHEMA);
    ontologies.create(table(TERMS, column("name").setPkey()).setTableType(TableType.ONTOLOGIES));
    for (String term : List.of(FEMALE, MALE, FLU, COLD, COUGH, FEVER)) {
      ontologies.getTable(TERMS).insert(row("name", term));
    }

    Schema schema = database.createSchema(SCHEMA_NAME);
    createTables(schema);
    insertPatients(schema);
    insertObservations(schema);
    insertMaterials(schema);
    createTablesWithTwoPartKey(schema);
    insertCases(schema);
    addMembers(schema);
    createReferralsToAnotherSchema(schema);
    createDurations(schema);
  }

  private static void createReferralsToAnotherSchema(Schema schema) {
    Schema other = database.createSchema(OTHER_SCHEMA);
    other.create(table(CLINICS, column(ID).setPkey(), column(CITY)));
    other.getTable(CLINICS).insert(row(ID, "c1", CITY, "north"), row(ID, "c2", CITY, "south"));
    schema.create(
        table(
            REFERRALS,
            column(ID).setPkey(),
            column(CLINIC).setType(REF).setRefSchemaName(OTHER_SCHEMA).setRefTable(CLINICS)));
    for (int i = 1; i <= 12; i++) {
      schema.getTable(REFERRALS).insert(row(ID, "r" + i, CLINIC, i <= 11 ? "c1" : "c2"));
    }
    schema.addMember(user(VIEWER_THEN_AGGREGATOR), Privileges.VIEWER.toString());
    other.addMember(user(VIEWER_THEN_AGGREGATOR), Privileges.AGGREGATOR.toString());
    schema.addMember(user(VIEWER_THEN_RANGE), Privileges.VIEWER.toString());
    other.addMember(user(VIEWER_THEN_RANGE), Privileges.RANGE.toString());
  }

  private static void createDurations(Schema schema) {
    schema.create(table(DURATIONS, column(ID).setPkey(), column(DURATION).setType(PERIOD)));
    for (String period : List.of("P365D", "P14610D", "P40Y11M30D", "P40Y12M")) {
      schema.getTable(DURATIONS).insert(row(ID, period, DURATION, period));
    }
  }

  private static void createTables(Schema schema) {
    schema.create(
        table(
            PATIENTS,
            column(ID).setPkey(),
            column(GENDER).setType(ONTOLOGY).setRefSchemaName(ONTOLOGY_SCHEMA).setRefTable(TERMS),
            column(BIRTH_DATE).setType(DATE),
            column(TAGS).setType(STRING_ARRAY)));
    schema.create(table(EVENTS, column(ID).setPkey(), column(PLACE)));
    schema.create(
        table(OBSERVATIONS, column(SUBJECTS).setType(REF_ARRAY).setRefTable(PATIENTS))
            .setInheritName(EVENTS));
    schema.create(
        table(
            DIAGNOSES,
            column(ID).setPkey(),
            column(OBSERVATION).setType(REF).setRefTable(OBSERVATIONS),
            column(CODE).setType(ONTOLOGY).setRefSchemaName(ONTOLOGY_SCHEMA).setRefTable(TERMS),
            column(SYMPTOMS)
                .setType(ONTOLOGY_ARRAY)
                .setRefSchemaName(ONTOLOGY_SCHEMA)
                .setRefTable(TERMS),
            column(AGE).setType(PERIOD)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(
            column(OBSERVATIONS_COLUMN)
                .setType(REFBACK)
                .setRefTable(OBSERVATIONS)
                .setRefBack(SUBJECTS));
    schema
        .getTable(OBSERVATIONS)
        .getMetadata()
        .add(
            column(DIAGNOSES_COLUMN)
                .setType(REFBACK)
                .setRefTable(DIAGNOSES)
                .setRefBack(OBSERVATION));
    schema.create(
        table(
            MATERIALS,
            column(ID).setPkey(),
            column(TYPE),
            column(DONOR).setType(REF).setRefTable(PATIENTS),
            column(DONORS).setType(REF_ARRAY).setRefTable(PATIENTS)));
    schema.create(table(SAMPLES).setInheritName(MATERIALS));
    schema.create(table(SLIDES).setInheritName(MATERIALS));
  }

  /** p01 to p11 are female, p12 to p14 male; p01 to p05 have a date of birth */
  private static void insertPatients(Schema schema) {
    LocalDate today =
        ((SqlDatabase) database).getJooq().fetchValue(DSL.select(DSL.currentLocalDate()));
    for (int i = 1; i <= 14; i++) {
      schema
          .getTable(PATIENTS)
          .insert(row(ID, "p%02d".formatted(i), GENDER, i <= 11 ? FEMALE : MALE));
    }
    schema
        .getTable(PATIENTS)
        .update(
            row(
                ID,
                "p01",
                GENDER,
                FEMALE,
                BIRTH_DATE,
                today.minusYears(41).minusMonths(6),
                TAGS,
                "a,b"),
            row(ID, "p02", GENDER, FEMALE, BIRTH_DATE, today.minusYears(43).minusMonths(6)),
            row(ID, "p03", GENDER, FEMALE, BIRTH_DATE, today.minusYears(47).minusMonths(6)),
            row(ID, "p04", GENDER, FEMALE, BIRTH_DATE, today.minusYears(41)),
            row(ID, "p05", GENDER, FEMALE, BIRTH_DATE, today.minusYears(41).plusDays(1)));
  }

  private static void insertObservations(Schema schema) {
    schema
        .getTable(OBSERVATIONS)
        .insert(
            row(ID, "o1", PLACE, "north", SUBJECTS, "p01"),
            row(ID, "o2", PLACE, "north", SUBJECTS, "p01"),
            row(ID, "o3", PLACE, "south", SUBJECTS, "p02,p03"),
            row(ID, "o4", SUBJECTS, "p04"),
            row(ID, "o5", SUBJECTS, "p05"));
    schema
        .getTable(DIAGNOSES)
        .insert(
            row(ID, "d1", OBSERVATION, "o1", CODE, FLU, AGE, "P40Y11M", SYMPTOMS, "cough,fever"),
            row(ID, "d2", OBSERVATION, "o1", CODE, COLD, AGE, "P41Y", SYMPTOMS, COUGH),
            row(ID, "d3", OBSERVATION, "o2", CODE, FLU, AGE, "P47Y"),
            row(ID, "d4", OBSERVATION, "o3", CODE, FLU),
            row(ID, "d5", OBSERVATION, "o5"),
            row(ID, "d6", OBSERVATION, "o2"));
  }

  private static void insertMaterials(Schema schema) {
    schema
        .getTable(SAMPLES)
        .insert(
            row(ID, "s1", TYPE, SERUM, DONOR, "p01", DONORS, "p02,p03"),
            row(ID, "s2", TYPE, "dna", DONOR, "p01", DONORS, "p03"));
    schema.getTable(SLIDES).insert(row(ID, "sl1", TYPE, SERUM, DONOR, "p04", DONORS, "p05"));
    schema.getTable(MATERIALS).insert(row(ID, "m1", TYPE, SERUM, DONOR, "p06", DONORS, "p07"));
  }

  private static void createTablesWithTwoPartKey(Schema schema) {
    schema.create(table(CASES, column(SITE).setPkey(), column(NUMBER).setPkey(), column(COLOR)));
    schema.create(
        table(
            CASE_VISITS,
            column(ID).setPkey(),
            column(CASE).setType(REF).setRefTable(CASES),
            column(OUTCOME)));
    schema.create(
        table(
            CASE_GROUPS,
            column(ID).setPkey(),
            column(CASES_COLUMN).setType(REF_ARRAY).setRefTable(CASES)));
    schema
        .getTable(CASES)
        .getMetadata()
        .add(column(VISITS_COLUMN).setType(REFBACK).setRefTable(CASE_VISITS).setRefBack(CASE))
        .add(
            column(GROUPS_COLUMN)
                .setType(REFBACK)
                .setRefTable(CASE_GROUPS)
                .setRefBack(CASES_COLUMN));
  }

  /** every case shares one part of its key with two others */
  private static void insertCases(Schema schema) {
    schema
        .getTable(CASES)
        .insert(
            row(SITE, "a", NUMBER, "1", COLOR, "red"),
            row(SITE, "a", NUMBER, "2", COLOR, "blue"),
            row(SITE, "b", NUMBER, "1", COLOR, "green"),
            row(SITE, "b", NUMBER, "2", COLOR, "white"));
    schema
        .getTable(CASE_VISITS)
        .insert(
            row(ID, "v1", "case.site", "a", "case.number", "1", OUTCOME, "good"),
            row(ID, "v2", "case.site", "a", "case.number", "1", OUTCOME, "good"),
            row(ID, "v3", "case.site", "a", "case.number", "2", OUTCOME, "good"),
            row(ID, "v4", "case.site", "b", "case.number", "1", OUTCOME, "bad"));
    schema.getTable(CASE_GROUPS).insert(row(ID, "g1", "cases.site", "a,b", "cases.number", "1,2"));
  }

  private static void addMembers(Schema schema) {
    for (Privileges role :
        List.of(
            Privileges.VIEWER,
            Privileges.COUNT,
            Privileges.AGGREGATOR,
            Privileges.RANGE,
            Privileges.EXISTS)) {
      schema.addMember(user(role.toString()), role.toString());
    }
    for (String tableName : List.of(PATIENTS, EVENTS)) {
      Username username = user("Select" + tableName);
      String role = PREFIX + tableName;
      schema.createRole(role);
      schema.grant(role, new TablePermission(tableName).select(true));
      schema.addMember(username, Privileges.RANGE.toString());
      schema.addMember(username, role);
    }
  }

  private static Username user(String name) {
    return new Username(PREFIX + name);
  }

  @BeforeEach
  void asAdmin() {
    database.becomeAdmin();
  }

  private static Schema as(String name) {
    database.becomeAdmin();
    database.setActiveUser(user(name));
    return database.getSchema(SCHEMA_NAME);
  }

  private static Schema schema() {
    return database.getSchema(SCHEMA_NAME);
  }

  private static int count(String tableName, Filter... filters) {
    return schema().query(tableName).where(filters).countDistinct(COUNT);
  }

  private static Map<String, Integer> countPer(
      String tableName, List<String> path, Filter... filters) {
    return countPer(tableName, new CountGroup(path, Map.of(), null), filters);
  }

  private static Map<String, Integer> countPer(
      String tableName, CountGroup group, Filter... filters) {
    return schema().query(tableName).where(filters).countDistinctPer(group, COUNT);
  }

  @Test
  void countsARowOnceInTheTotalAndInEachValue() {
    Filter fluOrCold = f(OBSERVATIONS_COLUMN, f(DIAGNOSES_COLUMN, f(CODE, EQUALS, FLU, COLD)));
    assertAll(
        () -> assertEquals(3, count(PATIENTS, fluOrCold)),
        () -> assertEquals(Map.of(FLU, 3, COLD, 1), countPer(PATIENTS, DIAGNOSIS_PATH)));
  }

  @Test
  void keepsNoPreparedPlanOnTheConnectionForTheNextValueList() {
    List<Integer> found = new ArrayList<>();
    database.tx(
        inOneConnection -> {
          Query query =
              inOneConnection
                  .getSchema(SCHEMA_NAME)
                  .query(PATIENTS)
                  .where(f(GENDER, EQUALS, FEMALE, MALE));
          // the driver prepares a statement on the server from its fifth execution
          for (int run = 0; run < 10; run++) {
            found.add(query.countDistinct(COUNT));
            found.add(
                query
                    .countDistinctPer(new CountGroup(List.of(GENDER), Map.of(), null), COUNT)
                    .size());
          }
          found.add(
              ((SqlDatabase) inOneConnection)
                  .getJooq()
                  .fetch(
                      "select statement from pg_prepared_statements where statement like ?",
                      "%count_rows%")
                  .size());
        });
    assertEquals(List.of(14, 2), found.subList(0, 2));
    assertEquals(0, found.getLast());
  }

  @Test
  void countsARowOnceWhenTwoValuesShareALabel() {
    CountGroup group = new CountGroup(DIAGNOSIS_PATH, Map.of(FLU, "J", COLD, "J"), null);
    assertEquals(Map.of("J", 3), countPer(PATIENTS, group));
  }

  @Test
  void countsTheRowsWithoutAValueUnderTheLabelOfTheNullKey() {
    Map<String, String> labels = new HashMap<>();
    labels.put(null, UNKNOWN);
    assertEquals(
        Map.of(FLU, 3, COLD, 1, UNKNOWN, 11),
        countPer(PATIENTS, new CountGroup(DIAGNOSIS_PATH, labels, null)));
  }

  @Test
  void groupsUnderTheFilterAndTheSearch() {
    assertAll(
        () ->
            assertEquals(
                Map.of(FEMALE, 11), countPer(PATIENTS, List.of(GENDER), f(GENDER, EQUALS, FEMALE))),
        () -> assertEquals(1, schema().query(PATIENTS).search("p01").countDistinct(COUNT)),
        () -> assertEquals(0, count(PATIENTS, f(ID, EQUALS, "nobody"))),
        () -> assertEquals(Map.of(), countPer(PATIENTS, List.of(GENDER), f(ID, EQUALS, "nobody"))));
  }

  @Test
  void readsColumnsOfParentTablesAndSubclasses() {
    assertAll(
        () ->
            assertEquals(
                Map.of("north", 1, "south", 2),
                countPer(PATIENTS, List.of(OBSERVATIONS_COLUMN, PLACE))),
        () ->
            assertEquals(
                Map.of("north", 4, "south", 1), countPer(DIAGNOSES, List.of(OBSERVATION, PLACE))),
        () -> assertEquals(Map.of(FEMALE, 5), countPer(EVENTS, List.of(SUBJECTS, GENDER))));
  }

  @Test
  void unnestsArrayValues() {
    CountGroup tags = new CountGroup(List.of(TAGS), Map.of("a", "x", "b", "x"), null);
    assertAll(
        () -> assertEquals(Map.of("x", 1), countPer(PATIENTS, tags)),
        () ->
            assertEquals(
                Map.of(COUGH, 1, FEVER, 1),
                countPer(PATIENTS, List.of(OBSERVATIONS_COLUMN, DIAGNOSES_COLUMN, SYMPTOMS))),
        () ->
            assertEquals(
                Map.of("p01", 2, "p02", 1, "p03", 1, "p04", 1, "p05", 1),
                countPer(OBSERVATIONS, List.of(SUBJECTS))));
  }

  @Test
  void countsAPeriodInCompletedYearsPerGroup() {
    assertAll(
        () ->
            assertEquals(
                Map.of("40", 1, "41", 1, "47", 1),
                countPer(PATIENTS, new CountGroup(AGE_PATH, Map.of(), 1))),
        () ->
            assertEquals(
                Map.of("40", 1), countPer(PATIENTS, new CountGroup(AGE_PATH, Map.of(), 10))),
        () ->
            assertEquals(Map.of("P40Y11M", 1, "P41Y", 1, "P47Y", 1), countPer(PATIENTS, AGE_PATH)));
  }

  @Test
  void countsADateAsTheAgeTodayInCompletedYears() {
    CountGroup perYear = new CountGroup(List.of(BIRTH_DATE), Map.of(), 1);
    CountGroup perDecade = new CountGroup(List.of(BIRTH_DATE), Map.of(), 10);
    assertAll(
        () -> assertEquals(Map.of("40", 1, "41", 2, "43", 1, "47", 1), countPer(PATIENTS, perYear)),
        () -> assertEquals(Map.of("40", 5), countPer(PATIENTS, perDecade)));
  }

  @Test
  void showsRangeOneAgeGroupOfTenForThreePatients() {
    Schema range = as(Privileges.RANGE.toString());
    Filter threeAgesAmongTen =
        f(ID, EQUALS, "p01", "p02", "p03", "p06", "p07", "p08", "p09", "p10", "p11", "p12");
    assertEquals(
        Map.of("40", 10),
        range
            .query(PATIENTS)
            .where(threeAgesAmongTen)
            .countDistinctPer(new CountGroup(List.of(BIRTH_DATE), Map.of(), 10), COUNT));
  }

  @ParameterizedTest
  @CsvSource({
    "Count, COUNT, 7, 2, 3",
    "Aggregator, COUNT, 0, 0, 10",
    "Range, COUNT, 0, 0, 10",
    "Viewer, AGGREGATOR, 0, 0, 10",
    "Viewer, RANGE, 0, 0, 10"
  })
  void givesNoValuesBelowCountWhenFewerThanTenRowsMatch(
      String role, AggregateLevel atMost, int female, int male, int maleOfTen) {
    Schema schema = as(role);
    CountGroup gender = new CountGroup(List.of(GENDER), Map.of(), null);
    Map<String, Integer> ofNine = female == 0 ? Map.of() : Map.of(FEMALE, female, MALE, male);
    Map<String, Integer> ofTen = Map.of(FEMALE, female == 0 ? 10 : 7, MALE, maleOfTen);
    assertAll(
        () ->
            assertEquals(
                ofNine,
                schema.query(PATIENTS).where(patients(5, 13)).countDistinctPer(gender, atMost)),
        () ->
            assertEquals(
                ofTen,
                schema.query(PATIENTS).where(patients(5, 14)).countDistinctPer(gender, atMost)));
  }

  private static Filter patients(int first, int last) {
    return f(
        ID,
        EQUALS,
        IntStream.rangeClosed(first, last).mapToObj("p%02d"::formatted).toArray(Object[]::new));
  }

  @Test
  void countsRowsWithoutAValueAmongTheTenThatMustMatch() {
    CountGroup ages = new CountGroup(List.of(BIRTH_DATE), Map.of(), 10);
    Schema range = as(Privileges.RANGE.toString());
    assertEquals(
        Map.of("40", 10),
        range.query(PATIENTS).where(patients(1, 10)).countDistinctPer(ages, COUNT));
  }

  @Test
  void givesNoValuesForFewRowsWhenAPathTableLowersTheLevel() {
    CountGroup diagnosis = new CountGroup(DIAGNOSIS_PATH, Map.of(), null);
    CountGroup gender = new CountGroup(List.of(GENDER), Map.of(), null);
    Schema patientsOnly = as("Select" + PATIENTS);
    assertAll(
        () ->
            assertEquals(
                Map.of(),
                patientsOnly
                    .query(PATIENTS)
                    .where(patients(1, 9))
                    .countDistinctPer(diagnosis, COUNT)),
        () ->
            assertEquals(
                Map.of(FEMALE, 9),
                patientsOnly
                    .query(PATIENTS)
                    .where(patients(1, 9))
                    .countDistinctPer(gender, COUNT)));
  }

  @ParameterizedTest
  @CsvSource({
    "Viewer, COUNT, 14, 11, 3",
    "Count, COUNT, 14, 11, 3",
    "Aggregator, COUNT, 14, 11, 10",
    "Range, COUNT, 20, 20, 10",
    "Viewer, AGGREGATOR, 14, 11, 10",
    "Viewer, RANGE, 20, 20, 10"
  })
  void roundsTheTotalAndEachValueToTheLevel(
      String role, AggregateLevel atMost, int total, int female, int male) {
    Schema schema = as(role);
    CountGroup gender = new CountGroup(List.of(GENDER), Map.of(), null);
    assertAll(
        () -> assertEquals(total, schema.query(PATIENTS).countDistinct(atMost)),
        () ->
            assertEquals(
                Map.of(FEMALE, female, MALE, male),
                schema.query(PATIENTS).countDistinctPer(gender, atMost)));
  }

  @ParameterizedTest
  @CsvSource({"Exists, COUNT", "Viewer, EXISTS", "Viewer, NONE"})
  void refusesALevelBelowRange(String role, AggregateLevel atMost) {
    Schema schema = as(role);
    CountGroup gender = new CountGroup(List.of(GENDER), Map.of(), null);
    Query patients = schema.query(PATIENTS);
    assertAll(
        () -> assertThrows(MolgenisException.class, () -> patients.countDistinct(atMost)),
        () ->
            assertThrows(MolgenisException.class, () -> patients.countDistinctPer(gender, atMost)));
  }

  @Test
  void takesTheLowestLevelOfTheTablesOnThePath() {
    CountGroup gender = new CountGroup(List.of(GENDER), Map.of(), null);
    CountGroup diagnosis = new CountGroup(DIAGNOSIS_PATH, Map.of(), null);
    Schema patientsOnly = as("Select" + PATIENTS);
    assertAll(
        () -> assertEquals(14, patientsOnly.query(PATIENTS).countDistinct(COUNT)),
        () ->
            assertEquals(
                Map.of(FEMALE, 11, MALE, 3),
                patientsOnly.query(PATIENTS).countDistinctPer(gender, COUNT)),
        () ->
            assertEquals(
                Map.of(FLU, 10, COLD, 10),
                patientsOnly.query(PATIENTS).countDistinctPer(diagnosis, COUNT)));
  }

  @Test
  void takesTheLevelOfTheQueriedTableWhenThePathTablesAllowMore() {
    Schema eventsOnly = as("Select" + EVENTS);
    CountGroup place = new CountGroup(List.of(OBSERVATIONS_COLUMN, PLACE), Map.of(), null);
    assertAll(
        () -> assertEquals(20, eventsOnly.query(PATIENTS).countDistinct(COUNT)),
        () ->
            assertEquals(
                Map.of("north", 10, "south", 10),
                eventsOnly.query(PATIENTS).countDistinctPer(place, COUNT)));
  }

  @ParameterizedTest
  @CsvSource({"Samples, donor, 1", "Samples, donors, 2", "Slides, donor, 1", "Materials, donor, 3"})
  void selectsTheRowsThatTheGivenTableRefersTo(String tableName, String refColumn, int expected) {
    assertEquals(expected, count(PATIENTS, referencedBy(tableName, refColumn)));
  }

  @Test
  void appliesTheFiltersInsideReferencedByToTheReferringRows() {
    Filter serumDonors = referencedBy(SAMPLES, DONORS, f(TYPE, EQUALS, SERUM));
    Filter serumDonor = referencedBy(SAMPLES, DONOR, f(TYPE, EQUALS, SERUM));
    assertAll(
        () -> assertEquals(2, count(PATIENTS, serumDonors)),
        () -> assertEquals(1, count(PATIENTS, and(serumDonor, f(GENDER, EQUALS, FEMALE)))),
        () -> assertEquals(3, count(PATIENTS, or(serumDonor, serumDonors))),
        () -> assertEquals(0, count(PATIENTS, and(serumDonor, serumDonors))),
        () ->
            assertEquals(
                2, count(PATIENTS, or(f(ID, EQUALS, "p14"), and(referencedBy(SAMPLES, DONOR))))),
        () -> assertEquals(Map.of(FEMALE, 2), countPer(PATIENTS, List.of(GENDER), serumDonors)));
  }

  @Test
  void supportsReferencedByInsideANestedFilter() {
    Filter nested = f(SUBJECTS, referencedBy(SAMPLES, DONORS));
    Filter twice =
        f(OBSERVATION, f(SUBJECTS, referencedBy(SAMPLES, DONOR), f(GENDER, EQUALS, FEMALE)));
    assertAll(
        () -> assertEquals(1, count(OBSERVATIONS, nested)),
        () -> assertEquals(4, count(DIAGNOSES, twice)));
  }

  @Test
  void supportsReferencedByWhenRetrievingRowsAndJson() {
    Filter donors = referencedBy(SAMPLES, DONORS);
    assertAll(
        () -> assertEquals(List.of("p02", "p03"), ids(PATIENTS, donors)),
        () -> assertEquals(List.of("o3"), ids(OBSERVATIONS, f(SUBJECTS, donors))),
        () ->
            assertEquals(
                "{\"Patients\": [{\"id\": \"p02\"}, {\"id\": \"p03\"}]}",
                schema().query(PATIENTS).select(s(ID)).where(donors).orderBy(ID).retrieveJSON()));
  }

  @Test
  void selectsTheRowsThatDoNotMatchAFilterOnAnyRoute() {
    Filter undiagnosed = not(f(OBSERVATIONS_COLUMN, f(DIAGNOSES_COLUMN, f(CODE, IS_NULL, false))));
    assertAll(
        () -> assertEquals(11, count(PATIENTS, undiagnosed)),
        () ->
            assertEquals(
                List.of("p05", "p06"),
                ids(PATIENTS, and(undiagnosed, f(ID, EQUALS, "p01", "p05", "p06")))),
        () -> assertEquals(3, count(OBSERVATIONS, f(SUBJECTS, not(f(ID, EQUALS, "p01"))))),
        () ->
            assertEquals(
                List.of("o3", "o4", "o5"),
                ids(OBSERVATIONS, f(SUBJECTS, not(f(ID, EQUALS, "p01"))))));
  }

  private static List<String> ids(String tableName, Filter filter) {
    return schema().query(tableName).select(s(ID)).where(filter).retrieveRows().stream()
        .map(found -> found.getString(ID))
        .distinct()
        .sorted()
        .toList();
  }

  @Test
  void refusesReferencedByWhereItCannotApply() {
    Filter donors = referencedBy(SAMPLES, DONORS);
    Filter donorsOfPlace = f(PLACE, donors);
    assertAll(
        () -> assertRefused(PATIENTS, referencedBy("Nothing", DONOR)),
        () -> assertRefused(PATIENTS, referencedBy(SAMPLES, "nothing")),
        () -> assertRefused(PATIENTS, referencedBy(SAMPLES, TYPE)),
        () -> assertRefused(EVENTS, donors),
        () -> assertRefused(EVENTS, donorsOfPlace),
        () -> assertThrows(MolgenisException.class, () -> ids(EVENTS, donorsOfPlace)));
  }

  private static void assertRefused(String tableName, Filter filter) {
    assertThrows(MolgenisException.class, () -> count(tableName, filter));
  }

  @Test
  void refusesAPathThatDoesNotEndAtAValue() {
    CountGroup ages = new CountGroup(List.of(GENDER), Map.of(), 10);
    assertAll(
        () -> assertRefused(List.of()),
        () -> assertRefused(List.of("nothing")),
        () -> assertRefused(List.of(PLACE, ID)),
        () -> assertRefused(List.of(ID, ID)),
        () -> assertRefused(List.of(OBSERVATIONS_COLUMN)),
        () -> assertThrows(MolgenisException.class, () -> countPer(PATIENTS, ages)));
  }

  private static void assertRefused(List<String> path) {
    assertThrows(MolgenisException.class, () -> countPer(PATIENTS, path));
  }

  @Test
  void countsEachRowWithATwoPartKeyOnItsOwn() {
    Map<String, String> labels = new HashMap<>();
    labels.put(null, UNKNOWN);
    assertAll(
        () -> assertEquals(4, count(CASES)),
        () ->
            assertEquals(
                Map.of("good", 2, "bad", 1, UNKNOWN, 1),
                countPer(CASES, new CountGroup(List.of(VISITS_COLUMN, OUTCOME), labels, null))),
        () ->
            assertEquals(
                Map.of("g1", 2, UNKNOWN, 2),
                countPer(CASES, new CountGroup(List.of(GROUPS_COLUMN, ID), labels, null))));
  }

  @Test
  void followsATwoPartReference() {
    List<String> throughTwoPartKey = List.of(CASE);
    assertAll(
        () ->
            assertEquals(
                Map.of("red", 2, "blue", 1, "green", 1),
                countPer(CASE_VISITS, List.of(CASE, COLOR))),
        () ->
            assertEquals(
                Map.of("red", 1, "white", 1), countPer(CASE_GROUPS, List.of(CASES_COLUMN, COLOR))),
        () ->
            assertThrows(MolgenisException.class, () -> countPer(CASE_VISITS, throughTwoPartKey)));
  }

  @Test
  void selectsRowsWithATwoPartKeyThroughReferencedBy() {
    Filter visitedWell = referencedBy(CASE_VISITS, CASE, f(OUTCOME, EQUALS, "good"));
    Filter visitedBadly = referencedBy(CASE_VISITS, CASE, f(OUTCOME, EQUALS, "bad"));
    Filter grouped = referencedBy(CASE_GROUPS, CASES_COLUMN);
    assertAll(
        () ->
            assertEquals(Map.of("red", 1, "blue", 1), countPer(CASES, List.of(COLOR), visitedWell)),
        () -> assertEquals(Map.of("green", 1), countPer(CASES, List.of(COLOR), visitedBadly)),
        () -> assertEquals(Map.of("red", 1, "white", 1), countPer(CASES, List.of(COLOR), grouped)),
        () -> assertEquals(2, count(CASES, grouped)),
        () -> assertEquals(List.of("red", "white"), colors(grouped)),
        () -> assertEquals(List.of("blue", "red"), colors(visitedWell)));
  }

  @Test
  void nestsOnlyTheRowsThatHoldBothPartsOfAKey() {
    assertAll(
        () -> assertTrue(groupsOfColor("red").contains("g1")),
        () -> assertFalse(groupsOfColor("green").contains("g1")));
  }

  private static String groupsOfColor(String color) {
    return schema()
        .query(CASES)
        .select(s(COLOR), s(GROUPS_COLUMN, s(ID)))
        .where(f(COLOR, EQUALS, color))
        .retrieveJSON();
  }

  @ParameterizedTest
  @CsvSource({"P365D, 1", "P14610D, 40", "P40Y11M30D, 40", "P40Y12M, 41"})
  void countsAPeriodGivenInDaysOrMonthsInCompletedYears(String period, String years) {
    CountGroup perYear = new CountGroup(List.of(DURATION), Map.of(), 1);
    assertEquals(Map.of(years, 1), countPer(DURATIONS, perYear, f(ID, EQUALS, period)));
  }

  @ParameterizedTest
  @CsvSource({VIEWER_THEN_AGGREGATOR + ", 11, 10", VIEWER_THEN_RANGE + ", 20, 10", "Viewer, 11, 1"})
  void takesTheLevelOfAPathTableInAnotherSchema(String user, int north, int south) {
    if ("Viewer".equals(user)) {
      database.getSchema(OTHER_SCHEMA).addMember(user(user), Privileges.VIEWER.toString());
    }
    CountGroup city = new CountGroup(List.of(CLINIC, CITY), Map.of(), null);
    assertEquals(
        Map.of("north", north, "south", south),
        as(user).query(REFERRALS).countDistinctPer(city, COUNT));
  }

  @Test
  void theTableThatDeclaresAColumnOfAPathLowersTheLevel() {
    Schema late = database.dropCreateSchema(LATE_SUBCLASS_SCHEMA);
    late.create(table("Visits", column("id").setPkey()));
    String role = "Grants";
    late.createRole(role);
    late.grant(role, new TablePermission("Visits").select(true));
    late.addMember(user(role), Privileges.RANGE.toString());
    late.addMember(user(role), role);
    // a subclass made after the grant does not get it, so the user has only Range there
    late.create(table("SpecialVisits", column("ward")).setInheritName("Visits"));
    late.getTable("SpecialVisits").insert(row("id", "v1", "ward", "B"));

    database.setActiveUser(user(role));
    Query visits = database.getSchema(LATE_SUBCLASS_SCHEMA).query("Visits");

    assertEquals(
        Map.of(), visits.countDistinctPer(new CountGroup(List.of("ward"), Map.of(), null), COUNT));
  }

  @Test
  void refusesALevelBelowRangeBeforeItReadsThePath() {
    Schema exists = as(Privileges.EXISTS.toString());
    CountGroup unknown = new CountGroup(List.of("nothing"), Map.of(), null);
    Query patients = exists.query(PATIENTS);
    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> patients.countDistinctPer(unknown, COUNT));
    assertTrue(refused.getMessage().contains("RANGE"), refused.getMessage());
  }

  @Test
  void requiresAPathLabelsAndALevel() {
    List<String> path = List.of(GENDER);
    Query patients = schema().query(PATIENTS);
    assertAll(
        () -> assertThrows(NullPointerException.class, () -> new CountGroup(null, Map.of(), null)),
        () -> assertThrows(NullPointerException.class, () -> new CountGroup(path, null, null)),
        () -> assertThrows(NullPointerException.class, () -> patients.countDistinct(null)));
  }

  @ParameterizedTest
  @CsvSource({
    "Patients, observations diagnoses code",
    "Cases, groups id",
    "CaseGroups, cases color"
  })
  void joinsAnArrayOfKeysOnEqualKeys(String tableName, String path) {
    CountGroup group = new CountGroup(List.of(path.split(" ")), Map.of(), null);
    SqlDistinctCount count =
        new SqlDistinctCount(
            (SqlQuery) schema().query(tableName), (SqlSchemaMetadata) schema().getMetadata());
    String sql = count.countPerQuery(group, COUNT).getSQL(ParamType.INLINED);
    String plan =
        String.join(
            "\n",
            ((SqlDatabase) database).getJooq().fetch("explain " + sql).getValues(0, String.class));
    // a join on "= ANY" or on a subquery reads every pair of rows
    assertAll(
        () -> assertFalse(plan.contains("= ANY"), plan),
        () -> assertFalse(plan.contains("SubPlan"), plan));
  }

  private static List<String> colors(Filter filter) {
    return schema().query(CASES).select(s(COLOR)).where(filter).retrieveRows().stream()
        .map(found -> found.getString(COLOR))
        .sorted()
        .toList();
  }

  @Test
  void treatsQuotesAndSqlAsText() {
    CountGroup group = new CountGroup(List.of(GENDER), Map.of(QUOTED, "y", MALE, QUOTED), null);
    Map<String, String> nullLabel = new HashMap<>();
    nullLabel.put(null, QUOTED);
    assertAll(
        () -> assertEquals(0, count(PATIENTS, f(ID, EQUALS, QUOTED))),
        () ->
            assertEquals(0, count(PATIENTS, referencedBy(SAMPLES, DONOR, f(TYPE, EQUALS, QUOTED)))),
        () -> assertEquals(Map.of(FEMALE, 11, QUOTED, 3), countPer(PATIENTS, group)),
        () ->
            assertEquals(
                Map.of(QUOTED, 11, "north", 1, "south", 2),
                countPer(
                    PATIENTS,
                    new CountGroup(List.of(OBSERVATIONS_COLUMN, PLACE), nullLabel, null))),
        () -> assertRefused(List.of(QUOTED)),
        () -> assertRefused(PATIENTS, referencedBy(QUOTED, DONOR)),
        () -> assertRefused(PATIENTS, referencedBy(SAMPLES, QUOTED)),
        () -> assertEquals(14, count(PATIENTS)));
  }
}
