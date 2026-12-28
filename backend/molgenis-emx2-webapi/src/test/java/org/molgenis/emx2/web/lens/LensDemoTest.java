package org.molgenis.emx2.web.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.datamodels.DataModels.Profile.PATIENT_REGISTRY;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Tag("slow")
class LensDemoTest extends LensApiTestBase {

  private static final Logger logger = LoggerFactory.getLogger(LensDemoTest.class);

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

  private static final String DIAGNOSIS_AGE = "diagnosis_age_donor";
  private static final String DIAGNOSIS_DATE = "date_of_diagnosis";
  private static final String DONOR_AGE = "donor_age";
  private static final String SAMPLING_DATE = "sampling_date";
  private static final String STORAGE = "storage_temperature";
  private static final String POSITION = "genomic_position";
  private static final String AGE_AT_DIAGNOSIS = "age_at_diagnosis";
  private static final String MAPPING = mapping();

  private record Donor(String dateOfBirth, int samples) {
    int age() {
      return Period.between(LocalDate.parse(dateOfBirth), LocalDate.now()).getYears();
    }
  }

  private static final Map<String, Donor> DONORS =
      Map.ofEntries(
          Map.entry("Case1C", new Donor("2013-01-01", 5)),
          Map.entry("Case2C", new Donor("1980-01-01", 4)),
          Map.entry("Case3C", new Donor("2002-01-01", 4)),
          Map.entry("Case4C", new Donor("2012-01-01", 4)),
          Map.entry("Case5C", new Donor("1982-01-01", 6)),
          Map.entry("Case5M", new Donor("1955-01-01", 1)),
          Map.entry("Case6C", new Donor("2019-01-01", 5)),
          Map.entry("Case6F", new Donor("1987-01-01", 1)),
          Map.entry("Case6M", new Donor("1986-01-01", 2)),
          Map.entry("Ind001", new Donor("1993-07-01", 1)),
          Map.entry("Ind002", new Donor("2022-08-01", 2)),
          Map.entry("Ind005", new Donor("1993-11-20", 1)));

  private static String mapping() {
    try (InputStream yaml = LensDemoTest.class.getResourceAsStream("bbmri-lens-config.yaml")) {
      return new String(yaml.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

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
      Map<String, Object> ages,
      Map<String, Object> sampleKind) {
    return Map.of(
        "stratifiers",
        Map.of(
            GENDER, gender, DIAGNOSIS, diagnosis, AGE_AT_DIAGNOSIS, ages, SAMPLE_KIND, sampleKind),
        "totals",
        Map.of("patient", patients, "specimen", specimens));
  }

  private static Map<String, Object> withoutValues(int patients, int specimens) {
    return result(patients, specimens, Map.of(), Map.of(), Map.of(), Map.of());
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

  private static Map<String, Object> ageGroups(int young, int other) {
    Map<String, Object> counts = each(other, "20", "30", "50");
    counts.put("0", young);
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
        ageGroups(3, 1),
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
            Map.of("0", 1, "20", 1, "30", 1),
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

  @ParameterizedTest
  @ValueSource(strings = {AGGREGATOR, RANGE})
  void belowCountEachNumberIsRoundedUpToTens(String user) {
    assertEquals(
        result(
            30,
            50,
            Map.of("male", 20, "female", 10, "other", 10, "sex_uncharted", 10),
            diagnoses(10, 10),
            ageGroups(10, 10),
            sampleKinds(40, 10, 10, 10)),
        answer(SCHEMA, signIn(user), or()));
  }

  @Test
  void numberOverOnlyTablesWithViewerIsExact() {
    assertEquals(
        result(
            23,
            50,
            Map.of("male", 12, "female", 8, "other", 1, "sex_uncharted", 2),
            diagnoses(10, 10),
            ageGroups(10, 10),
            sampleKinds(40, 10, 10, 10)),
        answer(SCHEMA, signIn(RANGE_AND_PATIENTS), or()));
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
            Map.of("0", 2, "20", 1, "30", 1),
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
            Map.of("0", 2, "20", 1, "30", 1),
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

  @ParameterizedTest
  @ValueSource(strings = {AGGREGATOR, RANGE})
  void belowCountTenPatientsOrFewerGiveNoValuesInEitherBlock(String user) {
    String session = signIn(user);
    assertEquals(withoutValues(10, 20), answer(SCHEMA, session, femaleOrSerum()));
    assertEquals(withoutValues(10, 20), answer(SCHEMA, session, femaleOrSerumOrOther()));
    assertEquals(withoutValues(10, 20), answer(SCHEMA, session, is(GENDER, "female")));
    assertEquals(withoutValues(0, 0), answer(SCHEMA, session, is(GENDER, "nobody")));
  }

  @ParameterizedTest
  @ValueSource(strings = {AGGREGATOR, RANGE})
  void belowCountMoreThanTenPatientsGiveTheValuesRoundedUp(String user) {
    Object query = is(GENDER, "male");
    Map<String, Object> exact = answer(SCHEMA, viewer, query);
    assertEquals(Map.of("patient", 12, "specimen", 30), exact.get("totals"));
    assertEquals(roundedUp(exact), answer(SCHEMA, signIn(user), query));
  }

  private static Map<String, Object> roundedUp(Map<?, ?> counts) {
    Map<String, Object> rounded = new LinkedHashMap<>();
    counts.forEach(
        (name, value) ->
            rounded.put(
                String.valueOf(name),
                value instanceof Map<?, ?> nested
                    ? roundedUp(nested)
                    : (Object) ((((Integer) value) + 9) / 10 * 10)));
    return rounded;
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT, AGGREGATOR, RANGE})
  void belowViewerAFilterNeedsATermOrADeclaredAgeGroup(String user) {
    String session = signIn(user);
    for (Object allowed :
        List.of(
            is(DIAGNOSIS, "145"),
            is(SAMPLE_KIND, "blood-serum"),
            is(STORAGE, "temperatureRoom"),
            between(DIAGNOSIS_AGE, 20, 39),
            between(DIAGNOSIS_AGE, 0, 9))) {
      assertNotNull(answer(SCHEMA, session, allowed));
    }
    for (Object refused :
        List.of(
            between(DIAGNOSIS_AGE, 22, 25),
            between(DONOR_AGE, 30, 45),
            is(DIAGNOSIS_DATE, "2024-03-15"),
            is(SAMPLING_DATE, "2024-03-15"),
            is(POSITION, "20:2447951"),
            is(STORAGE, "storage_temperature_uncharted"))) {
      assertRefused(post(SCHEMA, session, json(refused)), 403, "VIEWER");
    }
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

  @Test
  void everyPathAndTermOfTheMappingExistsInTheDemo() throws IOException {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    int checked = 0;
    for (JsonNode block : new ObjectMapper(new YAMLFactory()).readTree(MAPPING)) {
      TableMetadata start = schema.getMetadata().getTableMetadata(block.get("table").asText());
      for (JsonNode filter : block.get("filters")) {
        Column column = null;
        for (String step : filter.get("path").asText().split("\\.")) {
          TableMetadata table = column == null ? start : column.getRefTable();
          column = table.getColumnByNameIncludingSubclasses(step);
          assertNotNull(column, step);
        }
        for (JsonNode terms : filter.path("values")) {
          for (JsonNode term : terms.isArray() ? terms : List.of(terms)) {
            if (!term.isNull()) {
              assertTermExists(column, term.asText());
              checked++;
            }
          }
        }
      }
    }
    assertTrue(checked > 40, "checked " + checked);
  }

  private static void assertTermExists(Column column, String term) {
    TableMetadata terms = column.getRefTable();
    assertFalse(
        database
            .getSchema(terms.getSchemaName())
            .getTable(terms.getTableName())
            .query()
            .where(f("name", EQUALS, term))
            .retrieveRows()
            .isEmpty(),
        term);
  }

  @Test
  void ageAtDiagnosisFiltersInCompletedYears() {
    assertTotals(between(DIAGNOSIS_AGE, 2, 2), 2, 6);
    assertTotals(between(DIAGNOSIS_AGE, 8, 8), 1, 5);
    assertTotals(between(DIAGNOSIS_AGE, null, 8), 3, 11);
    assertTotals(between(DIAGNOSIS_AGE, 20, 39), 2, 7);
    assertTotals(between(DIAGNOSIS_AGE, 40, null), 1, 2);
    assertTotals(between(DIAGNOSIS_AGE, 90, null), 0, 0);
  }

  @Test
  void criteriaOnAgeAndCodeMayMatchDifferentDiagnosesOfOnePatient() {
    assertTotals(and(is(DIAGNOSIS, "1955"), between(DIAGNOSIS_AGE, 2, 2)), 1, 1);
  }

  @Test
  void dateOfDiagnosisFiltersBetweenDatesAndIncludesBothEnds() {
    assertTotals(is(DIAGNOSIS_DATE, "2024-03-15"), 1, 1);
    assertTotals(between(DIAGNOSIS_DATE, "1995-08-01", "2013-10-03"), 1, 1);
    assertTotals(between(DIAGNOSIS_DATE, "2021-01-01", "2021-12-31"), 4, 20);
    assertTotals(between(DIAGNOSIS_DATE, "2024-03-15", null), 1, 1);
    assertTotals(between(DIAGNOSIS_DATE, null, "1995-07-31"), 0, 0);
  }

  private static void assertDonors(Integer min, Integer max) {
    List<String> matching =
        DONORS.entrySet().stream()
            .filter(donor -> min == null || donor.getValue().age() >= min)
            .filter(donor -> max == null || donor.getValue().age() <= max)
            .map(Map.Entry::getKey)
            .toList();
    int samples = matching.stream().mapToInt(donor -> DONORS.get(donor).samples()).sum();
    // one sample belongs to both Case6M and Case6C
    if (matching.containsAll(List.of("Case6M", "Case6C"))) {
      samples--;
    }
    assertTotals(between(DONOR_AGE, min, max), matching.size(), samples);
  }

  @Test
  void donorAgeIsTheAgeToday() {
    assertDonors(null, 17);
    assertDonors(30, 45);
    assertDonors(60, null);
    assertDonors(200, null);
    for (Donor donor : DONORS.values()) {
      assertDonors(donor.age(), donor.age());
    }
  }

  @Test
  void samplingDateFiltersSamples() {
    assertTotals(is(SAMPLING_DATE, "2024-03-15"), 1, 1);
    assertTotals(between(SAMPLING_DATE, "2021-04-21", "2021-05-04"), 4, 4);
    assertTotals(between(SAMPLING_DATE, "2024-01-01", null), 4, 4);
    assertTotals(between(SAMPLING_DATE, null, "2020-12-31"), 2, 2);
    assertTotals(between(SAMPLING_DATE, "2030-01-01", null), 0, 0);
  }

  @ParameterizedTest
  @CsvSource({
    "temperatureRoom, 1, 1",
    "temperature2to10, 1, 1",
    "four_degrees, 1, 1",
    "temperature-18to-35, 1, 1",
    "temperature-60to-85, 2, 1",
    "temperatureLN, 1, 1",
    "temperatureOther, 1, 1",
    "storage_temperature_uncharted, 20, 39",
    "no such temperature, 0, 0"
  })
  void storageTemperatureFiltersSamples(String code, int patients, int specimens) {
    assertTotals(is(STORAGE, code), patients, specimens);
  }

  @ParameterizedTest
  @CsvSource({
    "20:2447951, 2, 9",
    "chr20:2447952-2447955, 3, 13",
    "hg19:20:2447951:C:G, 2, 9",
    "20:2447951:c:a, 0, 0",
    "1:2447951, 1, 1",
    "20:2448100, 1, 1",
    "hg38:17:43057063, 1, 2",
    "GRCh37:17:43057063, 0, 0",
    "17:43057063, 1, 2",
    "GRCh37:2:47414420, 1, 2",
    "2:47414421, 0, 0",
    "17:47414420, 0, 0",
    "2:43057063, 0, 0"
  })
  void genomicPositionMatchesOnOneVariant(String position, int patients, int specimens) {
    assertTotals(is(POSITION, position), patients, specimens);
  }

  @Test
  void severalPositionsMatchAny() {
    assertTotals(is(POSITION, List.of("1:2447951", "hg38:17:43057063")), 2, 3);
    assertTotals(or(is(POSITION, "1:2447951"), is(POSITION, "17:43057063")), 2, 3);
    assertTotals(and(is(POSITION, "1:2447951"), is(POSITION, "17:43057063")), 0, 0);
  }

  @Test
  void groupsNestOverKeysOfDifferentTables() {
    assertTotals(
        or(
            and(is(GENDER, "female"), between(DIAGNOSIS_AGE, 39, 39)),
            and(is(POSITION, "20:2447951"), is(SAMPLE_KIND, "rna"))),
        3,
        8);
  }

  @ParameterizedTest
  @ValueSource(strings = {VIEWER, COUNT, AGGREGATOR, RANGE})
  void everyIcd10CodeIsAnsweredWithinFiveSeconds(String user) {
    Object query = is(DIAGNOSIS, icd10Codes());
    String session = signIn(user);
    long started = System.nanoTime();
    Map<String, Object> answer = answer(SCHEMA, session, query);
    Duration taken = Duration.ofNanos(System.nanoTime() - started);
    logger.info("{} ICD-10 codes as {} took {} ms", icd10Codes().size(), user, taken.toMillis());
    assertTrue(taken.compareTo(Duration.ofSeconds(5)) < 0, taken.toString());
    Map<String, Integer> totals =
        switch (user) {
          case VIEWER, COUNT -> Map.of("patient", 5, "specimen", 21);
          default -> Map.of("patient", 10, "specimen", 30);
        };
    assertEquals(totals, answer.get("totals"));
  }

  private static List<String> icd10Codes() {
    database.becomeAdmin();
    List<String> codes =
        database
            .getSchema(ONTOLOGIES)
            .getTable("Diseases")
            .query()
            .where(f("codesystem", EQUALS, "ICD-10"))
            .retrieveRows()
            .stream()
            .map(row -> row.getString("code"))
            .filter(Objects::nonNull)
            .toList();
    assertTrue(codes.size() > 9000, "found " + codes.size());
    return codes;
  }

  @ParameterizedTest
  @ValueSource(strings = {"x' OR '1'='1", "\"; DROP TABLE \"Individuals\"; --", "1) OR (1=1"})
  void sqlInARangeOrAPositionIsRefused(String text) {
    for (String key : List.of(DIAGNOSIS_AGE, DIAGNOSIS_DATE, DONOR_AGE, SAMPLING_DATE)) {
      assertRefused(post(SCHEMA, viewer, json(between(key, text, null))), 400, key);
      assertRefused(post(SCHEMA, viewer, json(between(key, null, text))), 400, key);
    }
    for (String position : List.of(text, "20:1:" + text + ":g", "20:1:a:" + text)) {
      assertRefused(post(SCHEMA, viewer, json(is(POSITION, position))), 400, POSITION);
    }
    assertRefused(post(SCHEMA, viewer, json(is(POSITION, text + ":20:2447951"))), 400, POSITION);
    assertTotals(or(), 23, 46);
  }
}
