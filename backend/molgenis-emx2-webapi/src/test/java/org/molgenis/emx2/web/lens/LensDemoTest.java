package org.molgenis.emx2.web.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.molgenis.emx2.datamodels.DataModels.Profile.PATIENT_REGISTRY;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;

@Tag("slow")
class LensDemoTest extends LensApiTestBase {

  private static final String SCHEMA = LensDemoTest.class.getSimpleName();
  private static final String ONTOLOGIES = "CatalogueOntologies";
  private static final String PREFIX = "LensDemo";
  private static final String VIEWER = PREFIX + "Viewer";
  private static final String COUNT = PREFIX + "Count";
  private static final String AGGREGATOR = PREFIX + "Aggregator";
  private static final String RANGE = PREFIX + "Range";
  private static final String EXISTS = PREFIX + "Exists";
  private static final String RANGE_AND_PATIENTS = PREFIX + "RangeAndPatients";
  private static final String GENDER = "gender";
  private static final String DIAGNOSIS = "diagnosis";
  private static final String SAMPLE_KIND = "sample_kind";

  private static final String MAPPING =
      """
      patient:
        table: Individuals
        filters:
          gender:
            path: gender at birth
            values:
              male: assigned male at birth
              female: assigned female at birth
              other: [assigned diverse at birth, assigned intersex at birth, assigned indeterminate at birth, assigned nonbinary at birth, assigned third gender at birth, assigned other at birth]
              sex_uncharted: [assigned unspecified at birth, null]
          diagnosis: { path: processes.diseases.clinical diagnosis.code }
          date_of_diagnosis: { path: processes.diseases.date of diagnosis }
        stratifiers:
          gender: { path: gender at birth }
          diagnosis: { path: processes.diseases.clinical diagnosis.code }
      specimen:
        table: Samples
        patient: individuals
        filters:
          sample_kind:
            path: sample type
            values:
              blood-serum: Serum
              blood-plasma: Plasma
              whole-blood: [Peripheral Blood, Blood Sample, EDTA Blood]
              tissue-ffpe: [Tissue (FFPE), Formalin-Fixed Paraffin-Embedded Tissue Sample, Paraffin Embedded Tissue]
              urine: Urine
              saliva: [Saliva, Saliva Sample]
              dna: [DNA, Blood DNA]
              rna: [RNA, Total RNA]
          sampling_date: { path: date of collection }
        stratifiers:
          sample_kind: { path: sample type }
      """;

  private static String viewer;

  @BeforeAll
  static void setUpDemo() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA);
    PATIENT_REGISTRY.getImportTask(database, SCHEMA, "", true).run();
    Schema schema = database.getSchema(SCHEMA);
    for (String role : List.of("Viewer", "Count", "Aggregator", "Range", "Exists")) {
      addMember(PREFIX + role, role);
    }
    addRangeWithSelectOnPatients(schema, RANGE_AND_PATIENTS);
    configure(SCHEMA, MAPPING);
    viewer = signIn(VIEWER);
  }

  private static void addMember(String user, String role) {
    database.becomeAdmin();
    addUser(user);
    database.getSchema(SCHEMA).addMember(new Username(user), role);
    database.getSchema(ONTOLOGIES).addMember(new Username(user), Privileges.VIEWER.toString());
  }

  private static void addRangeWithSelectOnPatients(Schema schema, String user) {
    addMember(user, Privileges.RANGE.toString());
    schema.createRole(user);
    schema.grant(user, new TablePermission("Individuals").select(true));
    schema.addMember(new Username(user), user);
  }

  private static Map<String, Object> result(
      int patients,
      int specimens,
      Map<String, Object> gender,
      Map<String, Object> diagnosis,
      Map<String, Object> sampleKind) {
    return Map.of(
        "stratifiers",
        Map.of(GENDER, gender, DIAGNOSIS, diagnosis, SAMPLE_KIND, sampleKind),
        "totals",
        Map.of("patient", patients, "specimen", specimens));
  }

  private static Map<String, Object> withoutValues(int patients, int specimens) {
    return result(patients, specimens, Map.of(), Map.of(), Map.of());
  }

  private static Map<String, Object> each(int count, String... values) {
    Map<String, Object> counts = new LinkedHashMap<>();
    for (String value : values) {
      counts.put(value, count);
    }
    return counts;
  }

  private static Map<String, Object> diagnoses(int once, int twice) {
    Map<String, Object> counts =
        each(once, "1873", "1895", "1955", "597", "C50.9", "H35.9", "Q81.9");
    counts.putAll(each(twice, "145", "97245", "G71.9"));
    return counts;
  }

  private static Map<String, Object> sampleKinds(int dna, int rna, int twice, int once) {
    Map<String, Object> counts = each(once, "blood-plasma", "tissue-ffpe", "urine", "saliva");
    counts.putAll(each(twice, "whole-blood", "blood-serum"));
    counts.put("dna", dna);
    counts.put("rna", rna);
    return counts;
  }

  private static Map<String, Object> exactResult() {
    return result(
        23,
        46,
        Map.of("male", 12, "female", 8, "other", 1, "sex_uncharted", 2),
        diagnoses(1, 2),
        sampleKinds(32, 6, 2, 1));
  }

  private static void assertTotals(Object query, int patients, int specimens) {
    assertEquals(
        Map.of("patient", patients, "specimen", specimens),
        answer(SCHEMA, viewer, query).get("totals"));
  }

  private static Object femaleOrSerum() {
    return or(is(GENDER, "female"), is(SAMPLE_KIND, "blood-serum"));
  }

  private static Object femaleOrSerumOrOther() {
    return or(is(GENDER, List.of("female", "other")), is(SAMPLE_KIND, "blood-serum"));
  }

  @Test
  void emptyQueryCountsAllPatientsAndSamplesInBothBodyForms() {
    assertEquals(exactResult(), answer(SCHEMA, viewer, or()));
    assertEquals(exactResult(), answer(SCHEMA, viewer, Map.of("ast", or(), "id", "1")));
  }

  @Test
  void genderFiltersPatientsAndCountsAllTheirSamples() {
    assertEquals(
        result(
            8,
            14,
            Map.of("female", 8),
            Map.of("145", 2, "1895", 1, "1955", 1, "C50.9", 1),
            Map.of("dna", 10, "rna", 1, "blood-serum", 1, "blood-plasma", 1, "tissue-ffpe", 1)),
        answer(SCHEMA, viewer, is(GENDER, "female")));
    assertTotals(is(GENDER, "male"), 12, 30);
    assertTotals(is(GENDER, "other"), 1, 1);
  }

  @Test
  void codeThatListsNullMatchesAnEmptyColumn() {
    assertTotals(is(GENDER, "sex_uncharted"), 2, 2);
  }

  @Test
  void codeListsSeveralTermsAndATermWithoutCodeIsComparedAsItIs() {
    assertTotals(is(SAMPLE_KIND, "whole-blood"), 2, 2);
    assertTotals(is(SAMPLE_KIND, "Serum"), 2, 2);
  }

  @Test
  void diagnosisFiltersThroughRefbacksOfSubclasses() {
    assertTotals(is(DIAGNOSIS, "145"), 2, 7);
    assertTotals(is(DIAGNOSIS, List.of("G71.9", "1873")), 3, 12);
    assertTotals(is(DIAGNOSIS, "I10"), 0, 0);
  }

  @Test
  void twoCriteriaMayMatchDifferentDiagnosesOfOnePatient() {
    assertTotals(and(is(DIAGNOSIS, "1955"), is("date_of_diagnosis", "1995-08-01")), 1, 1);
    assertTotals(and(is(DIAGNOSIS, "1955"), is(DIAGNOSIS, "1895")), 1, 1);
  }

  @Test
  void sampleFilterLeavesOutOtherSamplesOfTheSamePatient() {
    assertTotals(is(SAMPLE_KIND, "blood-serum"), 2, 2);
    assertTotals(and(is(GENDER, "female"), is(SAMPLE_KIND, "blood-serum")), 1, 1);
  }

  @Test
  void sampleOfTwoPatientsCountsOnce() {
    assertTotals(is(GENDER, List.of("male", "female")), 20, 43);
  }

  @Test
  void patientCanMatchWhileNoSingleSampleMeetsAllSampleFilters() {
    assertTotals(and(is(SAMPLE_KIND, "blood-serum"), is("sampling_date", "2021-10-22")), 2, 0);
  }

  @Test
  void groupsNestAndEmptyGroupsAreIgnored() {
    assertTotals(femaleOrSerum(), 9, 15);
    assertTotals(
        and(or(and(is(GENDER, "female"), and()), or()), is(SAMPLE_KIND, "blood-serum")), 1, 1);
  }

  @Test
  void unknownValueMatchesNobodyAndOtherValuesStillCount() {
    assertTotals(is(GENDER, List.of("male", "no such gender")), 12, 30);
    assertTotals(is(GENDER, "no such gender"), 0, 0);
  }

  @Test
  void orOfThousandsOfCriteriaOnOneKeyIsCountedInTime() {
    List<Object> criteria = new ArrayList<>();
    for (int i = 0; i < 2000; i++) {
      criteria.add(is(DIAGNOSIS, "none" + i));
    }
    criteria.add(is(DIAGNOSIS, "145"));
    Object query = or(criteria.toArray());
    assertTimeout(Duration.ofSeconds(10), () -> assertTotals(query, 2, 7));
  }

  @ParameterizedTest
  @ValueSource(strings = {VIEWER, COUNT})
  void viewerAndCountGetExactNumbers(String user) {
    assertEquals(exactResult(), answer(SCHEMA, signIn(user), or()));
  }

  @Test
  void aggregatorGetsAtLeastTen() {
    assertEquals(
        result(
            23,
            46,
            Map.of("male", 12, "female", 10, "other", 10, "sex_uncharted", 10),
            diagnoses(10, 10),
            sampleKinds(32, 10, 10, 10)),
        answer(SCHEMA, signIn(AGGREGATOR), or()));
  }

  @ParameterizedTest
  @ValueSource(strings = {RANGE, RANGE_AND_PATIENTS})
  void lowestLevelOfAnyTableAppliesToTheWholeAnswer(String user) {
    assertEquals(
        result(
            30,
            50,
            Map.of("male", 20, "female", 10, "other", 10, "sex_uncharted", 10),
            diagnoses(10, 10),
            sampleKinds(40, 10, 10, 10)),
        answer(SCHEMA, signIn(user), or()));
  }

  @Test
  void countGetsValuesForFewPatients() {
    String count = signIn(COUNT);
    Map<String, Object> diagnoses = each(1, "1895", "1955", "597", "97245", "C50.9", "G71.9");
    diagnoses.put("145", 2);
    assertEquals(
        result(
            9,
            15,
            Map.of("female", 8, "male", 1),
            diagnoses,
            Map.of("dna", 10, "rna", 1, "blood-serum", 2, "blood-plasma", 1, "tissue-ffpe", 1)),
        answer(SCHEMA, count, femaleOrSerum()));
  }

  @Test
  void countGetsExactValuesForTenPatients() {
    Map<String, Object> diagnoses = each(1, "1895", "1955", "597", "97245", "C50.9", "G71.9");
    diagnoses.put("145", 2);
    assertEquals(
        result(
            10,
            16,
            Map.of("female", 8, "male", 1, "other", 1),
            diagnoses,
            Map.of(
                "dna",
                10,
                "rna",
                1,
                "blood-serum",
                2,
                "blood-plasma",
                1,
                "tissue-ffpe",
                1,
                "whole-blood",
                1)),
        answer(SCHEMA, signIn(COUNT), femaleOrSerumOrOther()));
  }

  @Test
  void belowCountFewerThanTenPatientsGiveNoValuesInEitherBlock() {
    String aggregator = signIn(AGGREGATOR);
    String range = signIn(RANGE);
    assertEquals(withoutValues(10, 15), answer(SCHEMA, aggregator, femaleOrSerum()));
    assertEquals(withoutValues(10, 20), answer(SCHEMA, range, femaleOrSerum()));
    assertEquals(withoutValues(10, 14), answer(SCHEMA, aggregator, is(GENDER, "female")));
    assertEquals(withoutValues(10, 20), answer(SCHEMA, range, is(GENDER, "female")));
    assertEquals(withoutValues(10, 10), answer(SCHEMA, aggregator, is(GENDER, "nobody")));
    assertEquals(withoutValues(0, 0), answer(SCHEMA, range, is(GENDER, "nobody")));
  }

  @Test
  void belowCountTenPatientsGiveValues() {
    Map<String, Object> diagnoses =
        each(10, "145", "1895", "1955", "597", "97245", "C50.9", "G71.9");
    Map<String, Object> genders = each(10, "female", "male", "other");
    Map<String, Object> kinds =
        each(10, "dna", "rna", "blood-serum", "blood-plasma", "tissue-ffpe", "whole-blood");
    assertEquals(
        result(10, 16, genders, diagnoses, kinds),
        answer(SCHEMA, signIn(AGGREGATOR), femaleOrSerumOrOther()));
    assertEquals(
        result(10, 20, genders, diagnoses, kinds),
        answer(SCHEMA, signIn(RANGE), femaleOrSerumOrOther()));
  }

  @Test
  void callerBelowRangeIsForbidden() {
    assertRefused(post(SCHEMA, signIn(EXISTS), json(or())), 403, "Range");
    assertRefused(post(SCHEMA, null, json(or())), 403, SCHEMA);
  }

  @ParameterizedTest
  @ValueSource(strings = {"x' OR '1'='1", "\"; DROP TABLE \"Individuals\"; --", "male') --"})
  void sqlInAQueryIsOnlyText(String text) {
    assertTotals(is(GENDER, text), 0, 0);
    assertTotals(is(DIAGNOSIS, List.of(text)), 0, 0);
    assertTotals(is(SAMPLE_KIND, text), 0, 0);
    assertRefused(post(SCHEMA, viewer, json(is("sampling_date", text))), 400, "sampling_date");
    assertRefused(post(SCHEMA, viewer, json(is(text, "male"))), 400, "unknown filter key");
    assertRefused(
        post(SCHEMA, viewer, json(Map.of("operand", text, "children", List.of()))), 400, "operand");
    assertRefused(
        post(SCHEMA, viewer, json(Map.of("key", GENDER, "type", text, "value", "male"))),
        400,
        "type");
    assertTotals(or(), 23, 46);
  }
}
