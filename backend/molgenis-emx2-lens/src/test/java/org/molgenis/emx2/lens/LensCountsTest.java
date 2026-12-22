package org.molgenis.emx2.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.datamodels.DataModels;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class LensCountsTest {

  private static final String RULES = LensCountsTest.class.getSimpleName();
  private static final String DEMO = RULES + "_demo";
  private static final Username RANGE_USER = new Username("LensCountsTestRange");
  private static final Username NO_ROLE_USER = new Username("LensCountsTestNobody");

  private static final Username TABLES_USER = new Username("LensCountsTestTables");
  private static final Username ANONYMOUS = new Username("anonymous");
  private static final String TABLES_ROLE = "LensCountsTestTablesRole";
  private static final String INDIVIDUALS = "Individuals";
  private static final String SAMPLES = "Samples";
  private static final String OBSERVED = "Observed variants";
  private static final String CLINICAL = "Clinical observations";
  private static final String DISEASES = "Disease history";
  private static final String ID = "id";
  private static final String MALE = "assigned male at birth";
  private static final String FEMALE = "assigned female at birth";
  private static final String FROZEN = "frozen (-18 to -35°C)";
  private static final String ULTRA_FROZEN = "ultra frozen ( -60 to -85°C)";
  private static final String AMBIENT = "ambient (15 to 25°C)";
  private static final String C50 = "C50 Malignant neoplasm of breast";
  private static final String GENDER = "gender";
  private static final String DIAGNOSIS = "diagnosis";
  private static final String KIND = "sample_kind";
  private static final String STORAGE = "storage_temperature";
  private static final String AGE = "age_at_diagnosis";
  private static final String VARIANT = "genomic_variant";
  private static final String DONOR_AGE = "donor_age";
  private static final String DIAGNOSIS_AGE = "diagnosis_age_donor";
  private static final String DIAGNOSIS_DATE = "date_of_diagnosis";
  private static final String UNKNOWN = "unknown";
  private static final String APOE = "chr19:44908684:T:C";
  private static final String CFTR = "chr7:117559590:ATCT:A";
  private static final LocalDate TODAY = LocalDate.of(2024, 6, 15);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static Database database;

  /** A tree of one group, expected patients and specimens. */
  private record Case(String name, String body, int patient, int specimen) {}

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(RULES);
    database.dropSchemaIfExists(DEMO);
    DataModels.Profile.PATIENT_REGISTRY_BETA.getImportTask(database, RULES, RULES, false).run();
    DataModels.Profile.PATIENT_REGISTRY_BETA.getImportTask(database, DEMO, DEMO, true).run();
    insertRules(database.getSchema(RULES));
    database.setUserPassword(RANGE_USER, RANGE_USER.value());
    database.setUserPassword(NO_ROLE_USER, NO_ROLE_USER.value());
    database.getSchema(RULES).addMember(RANGE_USER, Privileges.RANGE.toString());
    Schema rules = database.getSchema(RULES);
    rules.createRole(TABLES_ROLE);
    for (String table : List.of(INDIVIDUALS, SAMPLES, CLINICAL, DISEASES)) {
      rules.grant(
          TABLES_ROLE,
          new TablePermission(rules.getTable(table).getMetadata().getRootTable().getTableName())
              .select(true));
    }
    database.getSchema(DEMO).addMember(ANONYMOUS, Privileges.VIEWER.toString());
    database.setUserPassword(TABLES_USER, TABLES_USER.value());
    rules.addMember(TABLES_USER, TABLES_ROLE);
  }

  private static void insertRules(Schema schema) {
    person(schema, "P1", MALE, null, "1990-06-15");
    person(schema, "P2", FEMALE, "1980", null);
    person(schema, "P3", "assigned no gender at birth", "2000", null);
    person(schema, "P4", null, null, null);
    person(schema, "P5", "assigned intersex at birth", "1975", null);
    person(schema, "P6", MALE, null, null);

    observation(schema, "P1", "2020-03-01");
    diagnose(schema, "P1", C50, "P30Y2M");
    diagnose(schema, "P1", "Barth syndrome", "P12Y");
    observation(schema, "P2", "2019-01-01");
    diagnose(schema, "P2", "A00.0 Cholera due to Vibrio cholerae 01, biovar cholerae", "P47Y");
    observation(schema, "P3", "2021-07-07");
    diagnose(schema, "P3", "A00 Cholera", null);
    diagnose(schema, "P3", "No main medical condition", "P5Y");
    observation(schema, "P5", "2018-05-05");
    diagnose(schema, "P5", C50, "P8Y11M");

    sample(schema, "S1", "P1", "DNA", FROZEN, "2021-01-10");
    sample(schema, "S2", "P1", "Plasma", ULTRA_FROZEN, "2022-02-02");
    sample(schema, "S3", "P2", "DNA", AMBIENT, "2021-12-31");
    sample(schema, "S4", "P2", "Unknown", null, null);
    sample(schema, "S5", "P3", null, null, "2020-01-01");
    sample(schema, "S6", "P5", "Saliva", "Unknown", "2023-03-03");
    sample(schema, "S7", null, "DNA", FROZEN, null);

    observe(schema, "P1", "S1", "19", 44908684, "T", "C", "PASS");
    observe(schema, "P2", "S3", "19", 44908684, "T", "C", "PASS");
    observe(schema, "P5", "S6", "19", 44908684, "T", "C", "LowQual");
    observe(schema, "P1", null, "7", 117559590, "ATCT", "A", "PASS");
    observe(schema, "P6", null, "7", 117559590, "ATCT", "A", "LowQual");
    observe(schema, "P6", null, "7", 117559590, "ATCT", "A", "PASS");
  }

  private static void person(Schema schema, String id, String gender, String year, String born) {
    Row row = new Row().setString(ID, id);
    row.setString("gender at birth", gender);
    row.setString("year of birth", year);
    row.setString("date of birth", born);
    schema.getTable(INDIVIDUALS).insert(row);
  }

  private static void observation(Schema schema, String person, String date) {
    schema
        .getTable(CLINICAL)
        .insert(
            new Row()
                .setString(ID, "CO_" + person)
                .setString("individuals", person)
                .setString("date of observation", date));
  }

  private static void diagnose(Schema schema, String person, String term, String age) {
    schema
        .getTable(DISEASES)
        .insert(
            new Row()
                .setString("part of clinical observation", "CO_" + person)
                .setString("clinical diagnosis", term)
                .setString("age at diagnosis", age));
  }

  private static void sample(
      Schema schema, String id, String person, String type, String storage, String collected) {
    Row row = new Row().setString(ID, id).setString("individuals", person);
    row.setString("sample type", type);
    row.setString("storage conditions", storage);
    row.setString("date of collection", collected);
    schema.getTable(SAMPLES).insert(row);
  }

  private static void observe(
      Schema schema,
      String person,
      String sample,
      String chromosome,
      long position,
      String ref,
      String alt,
      String filter) {
    schema
        .getTable(OBSERVED)
        .insert(
            new Row()
                .setString("individual", person)
                .setString("sample", sample)
                .setString("genomic assembly id", "GRCh38")
                .setString("chromosome", chromosome)
                .setLong("start position", position)
                .setString("reference allele", ref)
                .setString("alternate allele", alt)
                .setString("filter", filter));
  }

  private static String equal(String key, String value) {
    return condition(key, "EQUALS", "\"" + value + "\"");
  }

  private static String between(String key, String min, String max) {
    return condition(key, "BETWEEN", "{\"min\":" + min + ",\"max\":" + max + "}");
  }

  private static String dates(String key, String min, String max) {
    return between(
        key, min == null ? "null" : "\"" + min + "\"", max == null ? "null" : "\"" + max + "\"");
  }

  private static String condition(String key, String type, String value) {
    return "{\"key\":\"%s\",\"type\":\"%s\",\"value\":%s}".formatted(key, type, value);
  }

  private static String group(String... conditions) {
    return "{\"operand\":\"AND\",\"children\":[" + String.join(",", conditions) + "]}";
  }

  private static String tree(String... groups) {
    return "{\"ast\":{\"operand\":\"OR\",\"children\":["
        + String.join(",", groups)
        + "]},\"id\":\"a6f1ccf3\"}";
  }

  private static String ask(String... conditions) {
    return tree(group(conditions));
  }

  private static JsonNode answer(String schema, String body, LocalDate today) {
    database.becomeAdmin();
    return MAPPER.valueToTree(LensCounts.answer(database.getSchema(schema), body, today));
  }

  private static JsonNode answer(String body) {
    return answer(RULES, body, TODAY);
  }

  private static void assertCases(List<Case> cases) {
    for (Case c : cases) {
      JsonNode answer = answer(c.body());
      assertEquals(c.patient(), answer.at("/totals/patient").asInt(), c.name() + " " + answer);
      assertEquals(c.specimen(), answer.at("/totals/specimen").asInt(), c.name() + " " + answer);
    }
  }

  private static void assertBars(JsonNode answer, String stratifier, Map<String, Integer> bars) {
    Map<String, Integer> found = new TreeMap<>();
    answer
        .path("stratifiers")
        .path(stratifier)
        .fields()
        .forEachRemaining(entry -> found.put(entry.getKey(), entry.getValue().asInt()));
    assertEquals(new TreeMap<>(bars), found, stratifier + " in " + answer);
  }

  @Test
  void rule2_treeIsAnOrOfAndGroupsOfAnyDepthEmptyGroupMatchesEveryoneOpenBoundHasNoLimit() {
    String nested =
        "{\"operand\":\"AND\",\"children\":[{\"operand\":\"OR\",\"children\":[{\"operand\":\"AND\","
            + "\"children\":["
            + equal(GENDER, "female")
            + "]},{\"operand\":\"AND\",\"children\":["
            + equal(GENDER, "other")
            + "]}]}]}";
    assertCases(
        List.of(
            new Case("empty tree", tree(), 6, 6),
            new Case("empty group", tree(group(), group(equal(GENDER, "male"))), 6, 6),
            new Case("nested", tree(nested), 2, 3),
            new Case("open max", ask(between(DONOR_AGE, "null", "24")), 1, 1),
            new Case("open min", ask(between(DONOR_AGE, "40", "null")), 2, 3),
            new Case("fraction rounds up", ask(between(DONOR_AGE, "34.2", "43.2")), 1, 2),
            new Case("whole bounds", ask(between(DONOR_AGE, "34", "44")), 2, 4)));
  }

  @Test
  void donorAgeIsTheAgeOnTheDayOfTheQuestionFromTheDateOfBirthElseTheYear() {
    String body = ask(between(DONOR_AGE, "34", "34"));
    assertEquals(1, answer(RULES, body, TODAY).at("/totals/patient").asInt());
    assertEquals(0, answer(RULES, body, TODAY.minusDays(1)).at("/totals/patient").asInt());
    assertEquals(
        1, answer(RULES, ask(between(DONOR_AGE, "44", "44")), TODAY).at("/totals/patient").asInt());
  }

  @Test
  void rule3And4_answerHoldsTotalsAndFourStratifiersCountedPerPersonRowOrSample() {
    JsonNode everyone = answer(tree());
    assertEquals(4, everyone.path("stratifiers").size());
    assertBars(everyone, GENDER, Map.of("male", 2, "female", 1, "other", 1, UNKNOWN, 2));
    assertBars(everyone, KIND, Map.of("dna", 2, "blood-plasma", 1, "saliva", 1));
    assertBars(everyone, DIAGNOSIS, Map.of("C50", 2, "A00", 1, "A00.0", 1));
    JsonNode breast = answer(ask(equal(DIAGNOSIS, "C50")));
    assertBars(breast, GENDER, Map.of("male", 1, "other", 1));
    assertBars(breast, KIND, Map.of("dna", 1, "blood-plasma", 1, "saliva", 1));
    assertBars(breast, DIAGNOSIS, Map.of("C50", 2));
  }

  @Test
  void rule5_sampleConditionsOfOneGroupHoldOnOneSampleAndSpecimenFollowsTheMatchedGroup() {
    JsonNode twoGroups =
        answer(
            tree(
                group(equal(KIND, "dna"), equal(GENDER, "female")),
                group(equal(KIND, "blood-plasma"))));
    assertEquals(2, twoGroups.at("/totals/specimen").asInt());
    assertBars(twoGroups, KIND, Map.of("dna", 1, "blood-plasma", 1));
    assertCases(
        List.of(
            new Case(
                "dna and frozen",
                ask(equal(KIND, "dna"), equal(STORAGE, "temperature-18to-35")),
                1,
                1),
            new Case(
                "plasma and frozen",
                ask(equal(KIND, "blood-plasma"), equal(STORAGE, "temperature-18to-35")),
                0,
                0),
            new Case(
                "two groups",
                tree(
                    group(equal(KIND, "dna"), equal(GENDER, "female")),
                    group(equal(KIND, "blood-plasma"))),
                2,
                2),
            new Case("no sample condition takes all samples", ask(equal(GENDER, "female")), 1, 2)));
  }

  @Test
  void rule6_variantQuestionReachesBeaconCarrierLogicWithoutFailedCalls() {
    assertCases(
        List.of(
            new Case("failed call of P5 is left out", ask(equal(VARIANT, APOE)), 2, 4),
            new Case("lower case and no chr", ask(equal(VARIANT, "19:44908684:t:c")), 2, 4),
            new Case("both variants", ask(equal(VARIANT, APOE), equal(VARIANT, CFTR)), 1, 2),
            new Case(
                "either variant",
                tree(group(equal(VARIANT, APOE)), group(equal(VARIANT, CFTR))),
                3,
                4)));
  }

  @Test
  void rule7_diagnosisIsTheExactIcd10CodeAndATermWithoutACodeHasNoBar() {
    assertCases(
        List.of(
            new Case("A00 only", ask(equal(DIAGNOSIS, "A00")), 1, 1),
            new Case("A00.0 only", ask(equal(DIAGNOSIS, "A00.0")), 1, 2),
            new Case(
                "either",
                tree(group(equal(DIAGNOSIS, "A00")), group(equal(DIAGNOSIS, "A00.0"))),
                2,
                3),
            new Case("no such code", ask(equal(DIAGNOSIS, "A00.1")), 0, 0)));
    JsonNode either =
        answer(tree(group(equal(DIAGNOSIS, "A00")), group(equal(DIAGNOSIS, "A00.0"))));
    assertBars(either, DIAGNOSIS, Map.of("A00", 1, "A00.0", 1));
  }

  @Test
  void rule8_agesAreWholeYearsOfTheEarliestDiagnosisInDecades() {
    assertBars(answer(ask(equal(GENDER, "other"))), AGE, Map.of("0", 1));
    assertBars(answer(ask(equal(GENDER, "female"))), AGE, Map.of("40", 1));
    assertBars(answer(ask(equal(GENDER, "male"))), AGE, Map.of("10", 1, UNKNOWN, 1));
    assertBars(answer(tree()), AGE, Map.of("0", 2, "10", 1, "40", 1, UNKNOWN, 2));
    assertCases(
        List.of(
            new Case("age 8", ask(between(DIAGNOSIS_AGE, "8", "8")), 1, 1),
            new Case("age 40 to 50", ask(between(DIAGNOSIS_AGE, "40", "50")), 1, 2),
            new Case("open max", ask(between(DIAGNOSIS_AGE, "null", "6")), 1, 1),
            new Case("date in 2020", ask(dates(DIAGNOSIS_DATE, "2020-01-01", "2020-12-31")), 1, 2),
            new Case("open date", ask(dates(DIAGNOSIS_DATE, "2021-01-01", null)), 1, 1)));
  }

  @Test
  void rule9_mapsGenderSampleTypeAndStorageToBbmriValues() {
    assertCases(
        List.of(
            new Case("male", ask(equal(GENDER, "male")), 2, 2),
            new Case("other", ask(equal(GENDER, "other")), 1, 1),
            new Case("unknown or empty gender", ask(equal(GENDER, "sex_uncharted")), 2, 1),
            new Case("plasma", ask(equal(KIND, "blood-plasma")), 1, 1),
            new Case("rna", ask(equal(KIND, "rna")), 0, 0),
            new Case("cold", ask(equal(STORAGE, "temperature-60to-85")), 1, 1),
            new Case("storage unknown", ask(equal(STORAGE, "storage_temperature_uncharted")), 1, 1),
            new Case(
                "sampling date", ask(dates("sampling_date", "2021-01-01", "2021-12-31")), 2, 2),
            new Case("a sample without a type counts in specimen only", tree(), 6, 6)));
  }

  @Test
  void refusalsNameTheTermAndNoSqlRuns() {
    Map<String, String> refused = new TreeMap<>();
    refused.put("birth_weight", ask(equal("birth_weight", "5")));
    refused.put("'NOT_EQUALS'", ask(condition(GENDER, "NOT_EQUALS", "\"male\"")));
    refused.put("'IN'", ask(condition(GENDER, "IN", "[\"male\"]")));
    refused.put("'BETWEEN'", ask(between(GENDER, "1", "2")));
    refused.put("'genomic_variant'", ask(equal(VARIANT, "19-44908684-T-C")));
    refused.put("'diagnosis'", ask(equal(DIAGNOSIS, "A00.%")));
    refused.put("'gender'", ask(equal(GENDER, "man")));
    refused.put("'sample_kind'", ask(equal(KIND, "blood")));
    refused.put("'donor_age'", ask(between(DONOR_AGE, "\"old\"", "null")));
    refused.put("'sampling_date'", ask(dates("sampling_date", "yesterday", null)));
    refused.put("tree", "not json");
    refused.put("tree ", "[]");
    refused.put("tree  ", "{\"ast\":{\"operand\":\"XOR\",\"children\":[]}}");
    refused.put("tree   ", "{\"ast\":{\"operand\":\"AND\",\"children\":[{\"foo\":1}]}}");
    refused.forEach(
        (term, body) -> {
          MolgenisException e =
              assertThrows(MolgenisException.class, () -> answer(RULES, body, TODAY), body);
          assertTrue(e.getMessage().contains(term.trim()), term + " is not in " + e.getMessage());
        });
  }

  @Test
  void rightsRangeUserGetsRoundedNumbersAndUserWithoutARoleGetsTheErrorOfBeacon() {
    try {
      database.setActiveUser(RANGE_USER);
      JsonNode answer =
          MAPPER.valueToTree(LensCounts.answer(database.getSchema(RULES), tree(), TODAY));
      assertEquals(10, answer.at("/totals/patient").asInt());
      assertEquals(10, answer.at("/totals/specimen").asInt());
      assertBars(answer, GENDER, Map.of("male", 10, "female", 10, "other", 10, UNKNOWN, 10));
      database.setActiveUser(NO_ROLE_USER);
      Schema hidden = database.getSchema(RULES);
      assertNull(
          hidden, "a user without a role does not see the schema, so the route says unknown");
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void theQueryRunsAsTheCallerWhoNeedsNoRoleOnTheOntologies() {
    try {
      database.setActiveUser(TABLES_USER);
      JsonNode tables =
          MAPPER.valueToTree(LensCounts.answer(database.getSchema(RULES), tree(), TODAY));
      assertEquals(6, tables.at("/totals/patient").asInt());
      database.setActiveUser(ANONYMOUS);
      JsonNode demo =
          MAPPER.valueToTree(LensCounts.answer(database.getSchema(DEMO), tree(), TODAY));
      assertEquals(23, demo.at("/totals/patient").asInt());
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void demoDataFillsEveryChartAndTheEmptyTreeGetsTheExactAnswer() {
    JsonNode answer = answer(DEMO, tree(), TODAY);
    assertEquals(23, answer.at("/totals/patient").asInt());
    assertEquals(38, answer.at("/totals/specimen").asInt());
    assertBars(answer, GENDER, Map.of("male", 12, "female", 8, "other", 2, UNKNOWN, 1));
    assertBars(answer, AGE, Map.of("0", 3, "30", 1, "50", 2, UNKNOWN, 17));
    assertBars(answer, DIAGNOSIS, Map.of("C50", 2, "G11", 1));
    assertBars(answer, KIND, Map.of("dna", 26, "rna", 6, "saliva", 4, "blood-serum", 2));
  }
}
