package org.molgenis.emx2.sql.groupby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.DATETIME;
import static org.molgenis.emx2.ColumnType.DATE_ARRAY;
import static org.molgenis.emx2.ColumnType.DECIMAL;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ENUM_ARRAY;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.PERIOD;
import static org.molgenis.emx2.ColumnType.PERIOD_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IN_BIN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.SelectGroup.group;
import static org.molgenis.emx2.SelectPath.path;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.SelectGroup;
import org.molgenis.emx2.SelectPath;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

/**
 * P1 is in D1, has a sample in D2 and is in a cohort of D1. P2 has a sample in D2 and is in a
 * cohort of D2. P3 has no sample, and P4 has nothing at all.
 */
class SqlGroupByPathTest {

  private static final String SCHEMA_NAME = SqlGroupByPathTest.class.getSimpleName();
  private static final String SCHEMA_NAME_BEACON = SCHEMA_NAME + "_beacon";
  private static final String SCHEMA_NAME_LENS = SCHEMA_NAME + "_lens";
  private static final String COUNT = "_count";
  private static final String DATASET = "dataset";
  private static final SelectPath DIRECT = path("datasets");
  private static final SelectPath THROUGH_SAMPLES = path("samples.dataset");
  private static final SelectPath THROUGH_COHORTS = path("cohorts.dataset");

  /** The mapping of bbmri-lens-config.yaml. */
  private static final List<SelectGroup> LENS_GENDER =
      List.of(
          group("male", "assigned male at birth"),
          group("female", "assigned female at birth"),
          group(
              "other",
              "assigned diverse at birth",
              "assigned intersex at birth",
              "assigned indeterminate at birth",
              "assigned nonbinary at birth",
              "assigned third gender at birth",
              "assigned other at birth"),
          group("sex_uncharted", "assigned unspecified at birth", null));

  private static final List<SelectGroup> LENS_SAMPLE_KIND =
      List.of(
          group("blood-serum", "Serum"),
          group("blood-plasma", "Plasma"),
          group("whole-blood", "Peripheral Blood", "Blood Sample", "EDTA Blood"),
          group("buffy-coat", "Buffy Coat"),
          group("peripheral-blood-cells-vital", "Peripheral Blood Mononuclear Cells"),
          group("bone-marrow", "Whole Bone Marrow", "Bone Marrow Sample", "Bone Marrow Aspirate"),
          group("tissue-frozen", "Tissue (Frozen)", "Frozen Tissue"),
          group(
              "tissue-ffpe",
              "Tissue (FFPE)",
              "Formalin-Fixed Paraffin-Embedded Tissue Sample",
              "Paraffin Embedded Tissue"),
          group("tissue-other", "Fresh Tissue", "Solid Tissue Specimen"),
          group("urine", "Urine"),
          group("saliva", "Saliva", "Saliva Sample"),
          group("stool-faeces", "Faeces"),
          group("ascites", "Ascites Fluid Sample"),
          group("csf-liquor", "Cerebrospinal Fluid Supernatant"),
          group("swab", "Swabbed Material", "Nasopharyngeal Swab Specimen"),
          group("dna", "DNA", "Blood DNA"),
          group("rna", "RNA", "Total RNA"));

  private static Schema schema;
  private static Schema beacon;
  private static Schema lens;

  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    createPatients(database.dropCreateSchema(SCHEMA_NAME));
    schema = database.getSchema(SCHEMA_NAME);
    createObservations(database.dropCreateSchema(SCHEMA_NAME_BEACON));
    beacon = database.getSchema(SCHEMA_NAME_BEACON);
    createLensSamples(database.dropCreateSchema(SCHEMA_NAME_LENS));
    lens = database.getSchema(SCHEMA_NAME_LENS);
  }

  private static void createPatients(Schema target) {
    target.create(table("SampleTypes").setTableType(TableType.ONTOLOGIES));
    target
        .getTable("SampleTypes")
        .insert(row("name", "blood", "label", "Blood"), row("name", "tumour", "label", "Tumour"));
    target
        .getTable("SampleTypes")
        .insert(
            row("name", "serum", "label", "Blood serum", "parent", "blood"),
            row("name", "plasma", "parent", "blood"));
    target.create(
        table("Datasets", column("id").setPkey(), column("name")),
        table(
            "Subpopulations",
            column("resource").setType(REF).setRefTable("Datasets").setPkey(),
            column("title").setPkey()),
        table(
            "Cohorts",
            column("id").setPkey(),
            column(DATASET).setType(REF).setRefTable("Datasets")),
        table(
            "Patients",
            column("id").setPkey(),
            column("gender").setType(ENUM).setAllowedValues("female", "male"),
            column("alive").setType(BOOL),
            column("age").setType(INT).setGroupBreaks("18", "65"),
            column("height").setType(INT),
            column("weight").setType(DECIMAL).setGroupBreaks("60.5"),
            column("seen").setType(DATETIME),
            column("follow up").setType(PERIOD).setGroupBreaks("P2Y"),
            column("enrolled").setType(DATE),
            column("stays").setType(PERIOD_ARRAY).setGroupBreaks("P1Y"),
            column("visited").setType(DATE_ARRAY),
            column("known from").setType(ENUM_ARRAY).setAllowedValues("clinic", "biobank"),
            column("datasets").setType(REF_ARRAY).setRefTable("Datasets"),
            column("cohorts").setType(REF_ARRAY).setRefTable("Cohorts"),
            column("subpopulations").setType(REF_ARRAY).setRefTable("Subpopulations")),
        table(
            "Samples",
            column("id").setPkey(),
            column("patient").setType(REF).setRefTable("Patients"),
            column(DATASET).setType(REF).setRefTable("Datasets"),
            column("type").setType(ONTOLOGY).setRefTable("SampleTypes"),
            column("volume").setType(INT),
            column("ageAtSampling").setType(INT).setGroupBreaks("18"),
            column("source").setType(ENUM).setAllowedValues("clinic", "biobank"),
            column("stored in").setType(ENUM_ARRAY).setAllowedValues("freezer", "fridge"),
            column("collected").setType(DATE)));
    target
        .getTable("Patients")
        .getMetadata()
        .add(column("samples").setType(REFBACK).setRefTable("Samples").setRefBack("patient"));
    target.getTable("Datasets").insert(row("id", "D1", "name", "Cohort A"), row("id", "D2"));
    target
        .getTable("Subpopulations")
        .insert(row("resource", "D1", "title", "adults"), row("resource", "D2", "title", "adults"));
    target
        .getTable("Cohorts")
        .insert(row("id", "C1", DATASET, "D1"), row("id", "C2", DATASET, "D2"));
    target
        .getTable("Patients")
        .insert(
            row("id", "P1", "gender", "female", "alive", true, "age", 40, "datasets", "D1")
                .setString("cohorts", "C1")
                .setString("enrolled", "2019-05-01")
                .setString("known from", "clinic,biobank")
                .setString("weight", "70.5")
                .setString("seen", "2019-05-01T10:00:00")
                .setString("follow up", "P1Y11M")
                .setString("stays", "P2M,P2Y,P3Y")
                .setString("visited", "2019-05-01,2019-06-01,2020-02-01")
                .setString("subpopulations.resource", "D1,D2")
                .setString("subpopulations.title", "adults,adults"),
            row("id", "P2", "gender", "male", "alive", false, "age", 70, "cohorts", "C2")
                .setString("stays", "P3Y")
                .setString("visited", "2020-03-01"),
            row("id", "P3", "gender", "male", "age", 12, "enrolled", "2020-02-01"),
            row("id", "P4"));
    target
        .getTable("Samples")
        .insert(
            row("id", "S1", "patient", "P1", DATASET, "D2", "type", "serum", "volume", 5)
                .setString("collected", "2019-07-01")
                .setString("source", "clinic"),
            row("id", "S2", "patient", "P1", "volume", 7, "collected", "2021-01-01"),
            row("id", "S3", "patient", "P2", DATASET, "D2", "type", "plasma", "volume", 11)
                .setString("source", "biobank"),
            row("id", "S4", "patient", "P2", "type", "tumour", "volume", 13)
                .setString("stored in", "freezer,fridge"),
            row("id", "S5", "patient", "P2", "type", "tumour", "volume", 17)
                .setString("stored in", "freezer"));
  }

  /** The rows of BeaconCountsTest that have a cohort role and a variant. */
  private static void createObservations(Schema target) {
    target.create(
        table("Resources", column("id").setPkey()),
        table(
            "Subpopulations",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("name").setPkey(),
            column("cohort role").setType(ENUM).setAllowedValues("case", "control")),
        table(
            "Individuals",
            column("id").setPkey(),
            column("subpopulations").setType(REF_ARRAY).setRefTable("Subpopulations")),
        table(
            "Samples",
            column("id").setPkey(),
            column("included in resources").setType(REF_ARRAY).setRefTable("Resources")),
        table(
            "Observations",
            column("id").setPkey(),
            column("individual").setType(REF).setRefTable("Individuals"),
            column("sample").setType(REF).setRefTable("Samples")));
    target.getTable("Resources").insert(row("id", "A"), row("id", "B"));
    target
        .getTable("Subpopulations")
        .insert(
            row("resource", "A", "name", "cases", "cohort role", "case"),
            row("resource", "A", "name", "controls", "cohort role", "control"),
            row("resource", "B", "name", "cases", "cohort role", "case"));
    observe(target, "Q1", "A", "cases", "B");
    observe(target, "Q2", "B", "cases", "B");
    observe(target, "Q3", "A,B", "controls,cases", "A,B");
    observe(target, "Q6", "A", "cases", "A");
    observe(target, "Q7", "A", "cases", null);
  }

  private static void observe(
      Schema target, String id, String resources, String subpopulations, String sampleResources) {
    target
        .getTable("Individuals")
        .insert(
            row("id", id)
                .setString("subpopulations.resource", resources)
                .setString("subpopulations.name", subpopulations));
    target
        .getTable("Samples")
        .insert(row("id", id).setString("included in resources", sampleResources));
    for (String observation : new String[] {"first", "second"}) {
      target
          .getTable("Observations")
          .insert(new Row("id", id + observation, "individual", id, "sample", id));
    }
  }

  private static Stream<Arguments> columnsOfEachType() {
    Filter biobank = f("source", EQUALS, "biobank");
    return Stream.of(
        optionOf("Samples", "dataset", name -> f(DATASET, f("id", EQUALS, name))),
        optionOf("Patients", "datasets", name -> f("datasets", f("id", EQUALS, name))),
        optionOf("Patients", "samples", name -> f("samples", f("id", EQUALS, name))),
        optionOf("Patients", "gender", name -> f("gender", EQUALS, name)),
        optionOf("Patients", "alive", name -> f("alive", EQUALS, name)),
        optionOf("Patients", "age", name -> f("age", IN_BIN, name)),
        optionOf("Patients", "follow up", name -> f("follow up", IN_BIN, name)),
        optionOf("Patients", "enrolled", name -> f("enrolled", IN_BIN, name)),
        optionOf("Patients", "known from", name -> f("known from", EQUALS, name)),
        optionOf("Patients", "stays", name -> f("stays", IN_BIN, name)),
        optionOf("Patients", "visited", name -> f("visited", IN_BIN, name)),
        Arguments.of(
            "Patients",
            and(),
            List.of(DIRECT, THROUGH_SAMPLES),
            (Function<String, Filter>)
                name ->
                    or(
                        f("datasets", f("id", EQUALS, name)),
                        f("samples", f(DATASET, f("id", EQUALS, name))))),
        Arguments.of(
            "Patients",
            f("samples", biobank),
            List.of(path("samples.type", f("samples", biobank))),
            (Function<String, Filter>)
                name -> f("samples", biobank, f("type", f("name", EQUALS, name)))));
  }

  private static Arguments optionOf(String table, String column, Function<String, Filter> option) {
    return Arguments.of(table, and(), List.of(path(column)), option);
  }

  @ParameterizedTest(name = "{0} {2}")
  @MethodSource("columnsOfEachType")
  void theCountOfAValueIsTheCountOfTheAggregateWithThatValueInTheFilter(
      String table, Filter filter, List<SelectPath> paths, Function<String, Filter> option)
      throws JsonProcessingException {
    Query groupBy =
        schema.groupBy(table).select(s(COUNT), by(paths.toArray(SelectPath[]::new))).where(filter);
    int values = 0;
    for (JsonNode group : new ObjectMapper().readTree(groupBy.retrieveJSON()).iterator().next()) {
      if (group.path("by").isObject()) {
        String name = group.get("by").get("name").asText();
        Query agg = schema.agg(table).select(s("count")).where(and(filter, option.apply(name)));
        JsonNode counted = new ObjectMapper().readTree(agg.retrieveJSON()).iterator().next();
        assertEquals(counted.get("count").asInt(), group.get(COUNT).asInt(), name);
        values++;
      }
    }
    assertTrue(values > 0);
  }

  private static SelectColumn by(SelectPath... paths) {
    return s("_by").as("by").paths(paths);
  }

  @Test
  void aRowCountsOncePerValueThatAnyPathReaches() {
    assertPatients(
        "{_count:1,by:{name:D1,label:Cohort A}},"
            + "{_count:2,by:{name:D2,label:D2}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(DIRECT, THROUGH_SAMPLES, THROUGH_COHORTS));
  }

  @Test
  void withEveryPath_aRowCountsOnlyUnderAValueThatAllPathsReach() {
    assertPatients(
        "{_count:1,by:{name:D2,label:D2}},{_count:3,by:null}",
        s(COUNT),
        by(THROUGH_SAMPLES, THROUGH_COHORTS).needsEveryPath(true));
    assertPatients(
        "{_count:1,by:{name:D1,label:Cohort A}},{_count:3,by:null}",
        s(COUNT),
        by(THROUGH_COHORTS, DIRECT).needsEveryPath(true));
    assertPatients(
        "{_count:4,by:null}",
        s(COUNT),
        by(DIRECT, THROUGH_SAMPLES, THROUGH_COHORTS).needsEveryPath(true));
  }

  @Test
  void aRowIsInTheGroupWithoutAValue_onlyWhenNoPathGivesItAValue() {
    assertPatients(
        "{_count:1,by:{name:plasma,label:plasma}},"
            + "{_count:1,by:{name:serum,label:Blood serum}},"
            + "{_count:1,by:{name:tumour,label:Tumour}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(path("samples.type")));
  }

  @Test
  void aLevel_replacesTheTermsAtTheEndOfThePath() {
    assertPatients(
        "{_count:2,by:{name:blood,label:Blood}},"
            + "{_count:1,by:{name:tumour,label:Tumour}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(path("samples.type")).level(1));
    assertRefused("'level' needs an ontology", by(DIRECT).level(1));
    assertRefused("'level' needs an ontology", by(path("gender")).level(1));
  }

  @Test
  void valuesOfOtherTypes_answerTheirTextAsNameAndLabel() {
    assertPatients(
        "{_count:1,by:{name:female,label:female}},"
            + "{_count:2,by:{name:male,label:male}},"
            + "{_count:1,by:null}",
        s(COUNT),
        by(path("gender")));
    assertPatients(
        "{_count:1,by:{name:false,label:false}},"
            + "{_count:1,by:{name:true,label:true}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(path("alive")));
    assertPatients(
        "{_count:1,by:{name:,18,label:x < 18}},"
            + "{_count:1,by:{name:18,65,label:18 ≤ x < 65}},"
            + "{_count:1,by:{name:65,,label:x ≥ 65}},"
            + "{_count:1,by:null}",
        s(COUNT),
        by(path("age")));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "weight | {name:60.5,,label:x ≥ 60.5}",
        "seen | {name:2019-01-01T00:00:00,2020-01-01T00:00:00,label:2019}",
        "follow up | {name:,P2Y,label:x < 2}"
      })
  void aBinOfEachType_answersNameAndLabel(String path, String group) {
    String expected = "{_count:1,by:" + group + "},{_count:3,by:null}";
    assertPatients(expected, s(COUNT), by(path(path)));
    assertPatients(expected, s(COUNT), by(path(path), path(path)));
  }

  @Test
  void aKeyWithTwoParts_joinsThemWithAComma() {
    assertPatients(
        "{_count:1,by:{name:D1, adults,label:D1, adults}},"
            + "{_count:1,by:{name:D2, adults,label:D2, adults}},"
            + "{_count:3,by:null}",
        s(COUNT),
        by(path("subpopulations")));
    assertPatients(
        "{_count:1,by:{name:D1, adults,label:D1, adults}},"
            + "{_count:1,by:{name:D2, adults,label:D2, adults}},"
            + "{_count:3,by:null}",
        s(COUNT),
        by(path("subpopulations"), path("subpopulations")).needsEveryPath(true));
  }

  @Test
  void pathsToColumnsOfTheSameType_mergeEqualValues() {
    assertPatients(
        "{_count:1,by:{name:2019-01-01,2020-01-01,label:2019}},"
            + "{_count:1,by:{name:2020-01-01,2021-01-01,label:2020}},"
            + "{_count:1,by:{name:2021-01-01,2022-01-01,label:2021}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(path("enrolled"), path("samples.collected")));
    assertPatients(
        "{_count:1,by:{name:2019-01-01,2020-01-01,label:2019}},{_count:3,by:null}",
        s(COUNT),
        by(path("enrolled"), path("samples.collected")).needsEveryPath(true));
    assertPatients(
        "{_count:2,by:{name:biobank,label:biobank}},"
            + "{_count:1,by:{name:clinic,label:clinic}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(path("known from"), path("samples.source")));
  }

  @Test
  void namedGroups_comeFirst_andCountARowOnce() {
    SelectGroup blood = new SelectGroup("blood sample", "From blood", List.of("serum", "plasma"));
    String bloodAndUnknown =
        "{_count:2,by:{name:blood sample,label:From blood}},"
            + "{_count:2,by:{name:unknown,label:unknown}},";
    assertPatients(
        bloodAndUnknown + "{_count:1,by:{name:tumour,label:Tumour}}",
        s(COUNT),
        by(path("samples.type")).groups(blood, group("unknown", (String) null)));
    assertPatients(
        bloodAndUnknown + "{_count:1,by:{name:rest,label:rest}}",
        s(COUNT),
        by(path("samples.type")).groups(blood, group("unknown", (String) null)).other("rest"));
    assertPatients(
        "{_count:1,by:{name:tumour,label:tumour}},"
            + "{_count:1,by:{name:serum,label:Blood serum}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(path("samples.type")).groups(group("tumour", "tumour", "plasma")));
    assertPatients(
        "{_count:2,by:{name:b,label:b}},{_count:1,by:{name:tumour,label:Tumour}},{_count:2,by:null}",
        s(COUNT),
        by(path("samples.type")).level(1).groups(group("b", "blood")));
  }

  @Test
  void namedGroups_onAColumnOfTheTableItself() {
    assertPatients(
        "{_count:2,by:{name:uncharted,label:uncharted}},{_count:2,by:{name:male,label:male}}",
        s(COUNT),
        by(path("gender")).groups(group("uncharted", null, "female")));
    assertPatients(
        "{_count:2,by:{name:m,label:m}},{_count:1,by:{name:none,label:none}},"
            + "{_count:1,by:{name:rest,label:rest}}",
        s(COUNT),
        by(path("gender")).groups(group("m", "male"), group("none", (String) null)).other("rest"));
    assertPatients(
        "{_count:2,by:{name:known,label:known}},{_count:2,by:null}",
        s(COUNT),
        by(path("alive")).other("known"));
    assertPatients(
        "{_count:1,by:{name:first,label:first}},"
            + "{_count:1,by:{name:D2, adults,label:D2, adults}},"
            + "{_count:3,by:null}",
        s(COUNT),
        by(path("subpopulations")).groups(group("first", "D1, adults")));
  }

  @Test
  void namedGroups_onALinkedTable_keepARowWithoutALinkApart() {
    assertPatients(
        "{_count:2,samples:{by:{name:unknown,label:unknown},_count:3}},"
            + "{_count:1,samples:{by:{name:biobank,label:biobank},_count:1}},"
            + "{_count:1,samples:{by:{name:clinic,label:clinic},_count:1}},"
            + "{_count:2,samples:null}",
        s(COUNT),
        s("samples", by(path("source")).groups(group("unknown", (String) null)), s(COUNT)));
  }

  @Test
  void withEveryPath_namedGroupsMergeBeforeThePathsMeet_andOtherAfter() {
    SelectColumn both = by(THROUGH_SAMPLES, THROUGH_COHORTS).needsEveryPath(true);
    assertPatients(
        "{_count:2,by:{name:north,label:north}},{_count:2,by:null}",
        s(COUNT),
        both.groups(group("north", "D1", "D2")));
    assertPatients(
        "{_count:1,by:{name:all,label:all}},{_count:3,by:null}",
        s(COUNT),
        by(THROUGH_SAMPLES, THROUGH_COHORTS).needsEveryPath(true).other("all"));
    assertPatients(
        "{_count:2,by:{name:any,label:any}},{_count:2,by:null}",
        s(COUNT),
        by(DIRECT, THROUGH_SAMPLES, THROUGH_COHORTS).other("any"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "age | 50 | {_count:2,by:{name:,50,label:x < 50}},{_count:1,by:{name:50,,label:x ≥ 50}},{_count:1,by:null}",
        "samples.volume | 10 | {_count:1,by:{name:,10,label:x < 10}},{_count:1,by:{name:10,,label:x ≥ 10}},{_count:2,by:null}",
        "weight | 70.5 | {_count:1,by:{name:70.5,,label:x ≥ 70.5}},{_count:3,by:null}",
        "enrolled | 2019-06-01 | {_count:1,by:{name:,2019-06-01,label:x < 2019-06-01}},{_count:1,by:{name:2019-06-01,,label:x ≥ 2019-06-01}},{_count:2,by:null}",
        "enrolled | 4 years | {_count:1,by:{name:2016-01-01,2020-01-01,label:2016-01-01 ≤ x < 2020-01-01}},{_count:1,by:{name:2020-01-01,2024-01-01,label:2020-01-01 ≤ x < 2024-01-01}},{_count:2,by:null}",
        "seen | 2019-05-01T10:00:00 | {_count:1,by:{name:2019-05-01T10:00:00,,label:x ≥ 2019-05-01T10:00:00}},{_count:3,by:null}",
        "follow up | P1Y | {_count:1,by:{name:P1Y,,label:x ≥ 1}},{_count:3,by:null}"
      })
  void breaksOfAQuery_replaceTheBinsOfTheModel(String path, String breaks, String expected) {
    assertPatients(expected, s(COUNT), by(path(path)).breaks(breaks));
  }

  @Test
  void breaksOfAQuery_makeBinsThatGroupsCanName() {
    assertPatients(
        "{_count:2,by:{name:adult,label:adult}},{_count:1,by:{name:,18,label:x < 18}},{_count:1,by:null}",
        s(COUNT),
        by(path("age")).breaks("18", "65").groups(group("adult", "18, 65", "65,")));
    assertPatients(
        "{_count:1,by:{name:early,label:early}},"
            + "{_count:1,by:{name:2020-01-01,2021-01-01,label:2020}},"
            + "{_count:1,by:{name:2021-01-01,2022-01-01,label:2021}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(path("enrolled"), path("samples.collected"))
            .groups(group("early", "2019-01-01,2020-01-01")));
    assertPatients(
        "{_count:1,by:{name:,18,label:x < 18}},"
            + "{_count:2,by:{name:18,,label:x ≥ 18}},"
            + "{_count:1,by:null}",
        s(COUNT),
        by(path("age"), path("samples.ageAtSampling")).breaks("18"));
    assertPatients(
        "{_count:1,by:{name:short,label:short}},{_count:3,by:null}",
        s(COUNT),
        by(path("follow up")).groups(group("short", ",P2Y")));
  }

  @Test
  void wrongGroupsAndBreaks_areRefused_andTheErrorNamesThem() {
    SelectPath type = path("samples.type");
    assertRefused(
        "Value 'serum' is in two groups of one '_by': 'a' and 'b'",
        by(type).groups(group("a", "serum"), group("b", "plasma", "serum")));
    assertRefused(
        "Value 'null' is in two groups",
        by(type).groups(group("a", (String) null), group("b", (String) null)));
    assertRefused(
        "Value '18,65' is in two groups",
        by(path("age")).groups(group("a", "18, 65"), group("b", "18,65")));
    assertRefused("two groups with the name 'a'", by(type).groups(group("a", "serum")).other("a"));
    assertRefused(
        "Group 'tumour' of '_by' has the name of a value",
        by(type).groups(group("tumour", "serum")));
    assertRefused(
        "'18,64' in 'groups' is not one of the bins of column 'age'",
        by(path("age")).groups(group("a", "18,64")));
    assertRefused(
        "'2019-01-01,2030-01-01' in 'groups' is not one of the bins of column 'enrolled'",
        by(path("enrolled")).groups(group("a", "2019-01-01,2030-01-01")));
    assertRefused("breaks '65,18' must be ascending", by(path("age")).breaks("65", "18"));
    assertRefused("'breaks' needs a column with a number", by(type).breaks("18"));
    assertRefused("breaks needs a column with a number", by(path("gender")).breaks("18"));
  }

  @Test
  void theFilterOfAPath_limitsTheRowsOfItsSteps() {
    SelectPath blood = path("samples.dataset", f("samples", f("type", f("name", EQUALS, "serum"))));
    assertPatients("{_count:1,by:{name:D2,label:D2}},{_count:3,by:null}", s(COUNT), by(blood));
    assertPatients(
        "{_count:1,by:{name:D1,label:Cohort A}},"
            + "{_count:1,by:{name:D2,label:D2}},"
            + "{_count:3,by:null}",
        s(COUNT),
        by(blood, DIRECT));
    assertPatients(
        "{_count:1,by:{name:D1,label:Cohort A}},{_count:3,by:null}",
        s(COUNT),
        by(path("cohorts.dataset", f("cohorts", f(DATASET, f("name", EQUALS, "Cohort A"))))));
  }

  @Test
  void anOrOnOneStep_isTheSameInsideAndOutsideThatStep() {
    Filter serum = f("type", f("name", EQUALS, "serum"));
    Filter tumour = f("type", f("name", EQUALS, "tumour"));
    String expected =
        "{_count:1,by:{name:serum,label:Blood serum}},"
            + "{_count:1,by:{name:tumour,label:Tumour}},"
            + "{_count:2,by:null}";
    assertPatients(expected, s(COUNT), by(path("samples.type", f("samples", or(serum, tumour)))));
    assertPatients(
        expected,
        s(COUNT),
        by(path("samples.type", or(f("samples", serum), and(f("samples", tumour))))));
  }

  @Test
  void aFilterOnCompositeKeys_limitsTheStepThatHoldsThem() {
    Filter first = keyOfSubpopulation("D1", "adults");
    Filter other = keyOfSubpopulation("D2", "children");
    for (Filter keys : List.of(or(first), or(first, other))) {
      assertPatients(
          "{_count:1,by:{name:D1,label:Cohort A}},{_count:3,by:null}",
          s(COUNT),
          by(path("subpopulations.resource", f("subpopulations", keys))));
    }
  }

  private static Filter keyOfSubpopulation(String resource, String title) {
    return and(f("resource", and(f("id", EQUALS, resource))), f("title", EQUALS, title));
  }

  @Test
  void aFilterOnATermAndItsChildren_limitsTheTermsOfThePath() {
    Filter blood = f("type", Operator.MATCH_ANY_INCLUDING_CHILDREN, "blood");
    assertPatients(
        "{_count:1,by:{name:plasma,label:plasma}},"
            + "{_count:1,by:{name:serum,label:Blood serum}},"
            + "{_count:2,by:null}",
        s(COUNT),
        by(path("samples.type", f("samples", blood))));
    assertEquals(
        "[{_count:1,by:{name:plasma,label:plasma}},"
            + "{_count:1,by:{name:serum,label:Blood serum}},"
            + "{_count:3,by:null}]",
        answer(schema.groupBy("Samples").select(s(COUNT), by(path("type", blood)))));
  }

  @Test
  void aFilterThatIsNotOnThePath_isRefused_andTheErrorNamesItsKey() {
    Filter samples = f("samples", f("volume", EQUALS, 5));
    Filter knownFrom = f("known from", EQUALS, "clinic");
    assertRefused("cannot hold 'gender'", by(path("samples.type", f("gender", EQUALS, "male"))));
    assertRefused("cannot hold 'knownFrom'", by(path("samples.type", samples, knownFrom)));
    assertRefused(
        "cannot hold 'cohorts'", by(path("samples.type", f("cohorts", f("id", EQUALS, "C1")))));
    assertRefused("cannot hold 'gender'", by(path("gender", f("gender", EQUALS, "male"))));
    assertRefused(
        "'_or' across different steps: 'samples' and 'knownFrom'",
        by(path("samples.type", or(samples, knownFrom))));
    assertRefused(
        "'_or' across different steps: 'dataset' and 'volume'",
        by(
            path(
                "samples.dataset",
                f(
                    "samples",
                    or(f("volume", EQUALS, 5), f(DATASET, f("name", EQUALS, "Cohort A")))))));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "samples.mutatons.gene | samples.mutatons.gene: Samples has no column mutatons",
        "samples. | samples.: Samples has no column",
        "samples.volume.unit | samples.volume.unit: volume of Samples is not a link",
        "samples.id | cannot be a dimension. Use an ontology or an enum",
        "datasets.name | cannot be a dimension. Use an ontology or an enum",
        "samples.volume | cannot be a dimension without 'groupBreaks'"
      })
  void aWrongPath_isRefused_andTheErrorNamesThePathAndTheStep(String path, String message) {
    assertRefused(path, by(path(path)));
    assertRefused(message, by(path(path)));
  }

  @Test
  void pathsWithDifferentEnds_areRefused() {
    String sameEnd = "must end at the same table, or at columns of the same type";
    assertRefused(sameEnd, by(DIRECT, path("cohorts")));
    assertRefused(sameEnd, by(DIRECT, path("gender")));
    assertRefused(sameEnd, by(path("alive"), path("gender")));
    assertRefused("the same 'groupBreaks'", by(path("age"), path("samples.ageAtSampling")));
    assertRefused("needs at least one path", by());
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () ->
                schema
                    .groupBy("Patients")
                    .select(s(COUNT), by(DIRECT))
                    .orderBy("by", Order.ASC)
                    .retrieveJSON());
    assertTrue(exception.getMessage().contains("cannot sort 'by'"), exception.getMessage());
  }

  @Test
  void otherDimensionsAndAggregates_keepTheirCounts() {
    assertPatients(
        "{_count:1,by:{name:D1,label:Cohort A},gender:female,samples:{_count:2,_sum:{volume:12}}},"
            + "{_count:1,by:{name:D2,label:D2},gender:female,samples:{_count:2,_sum:{volume:12}}},"
            + "{_count:1,by:{name:D2,label:D2},gender:male,samples:{_count:3,_sum:{volume:41}}},"
            + "{_count:1,by:null,gender:male,samples:{_count:0,_sum:{volume:null}}},"
            + "{_count:1,by:null,gender:null,samples:{_count:0,_sum:{volume:null}}}",
        s(COUNT),
        by(DIRECT, THROUGH_SAMPLES),
        s("gender"),
        s("samples", s(COUNT), s("_sum", s("volume"))));
  }

  @Test
  void twoPathDimensions_giveEachPairOfTheirValues() {
    assertPatients(
        "{_count:1,by:{name:D2,label:D2},type:{name:plasma,label:plasma}},"
            + "{_count:1,by:{name:D2,label:D2},type:{name:serum,label:Blood serum}},"
            + "{_count:1,by:{name:D2,label:D2},type:{name:tumour,label:Tumour}},"
            + "{_count:2,by:null,type:null}",
        s(COUNT),
        by(THROUGH_SAMPLES),
        s("_by").as("type").paths(path("samples.type")));
  }

  @Test
  void onALinkedTable_thePathsStartAtThatTable() {
    assertPatients(
        "{_count:1,samples:{by:{name:biobank,label:biobank},_count:1}},"
            + "{_count:1,samples:{by:{name:clinic,label:clinic},_count:1}},"
            + "{_count:2,samples:{by:null,_count:3}},"
            + "{_count:2,samples:null}",
        s(COUNT),
        s("samples", by(path("source")), s(COUNT)));
    assertPatients(
        "{_count:1,cohorts:{by:{name:D1,label:Cohort A},_count:1}},"
            + "{_count:1,cohorts:{by:{name:D2,label:D2},_count:1}},"
            + "{_count:2,cohorts:null}",
        s(COUNT),
        s("cohorts", by(path(DATASET)), s(COUNT)));
  }

  @Test
  void onAListOrARefTable_aPathCanLeadToManyValues() {
    assertPatients(
        "{_count:1,samples:{by:{name:freezer,label:freezer},_count:2}},"
            + "{_count:1,samples:{by:{name:fridge,label:fridge},_count:1}},"
            + "{_count:2,samples:{by:null,_count:3}},"
            + "{_count:2,samples:null}",
        s(COUNT),
        s("samples", by(path("stored in")), s(COUNT)));
    assertEquals(
        "[{_count:3,patient:{by:{name:plasma,label:plasma}}},"
            + "{_count:2,patient:{by:{name:serum,label:Blood serum}}},"
            + "{_count:3,patient:{by:{name:tumour,label:Tumour}}}]",
        answer(schema.groupBy("Samples").select(s(COUNT), s("patient", by(path("samples.type"))))));
  }

  @Test
  void nextToAListBehindARef_theCountsStayTheSame() {
    assertEquals(
        "[{_count:1,by:{name:biobank,label:biobank},patient:{cohorts:{id:C2}}},"
            + "{_count:1,by:{name:clinic,label:clinic},patient:{cohorts:{id:C1}}},"
            + "{_count:1,by:null,patient:{cohorts:{id:C1}}},"
            + "{_count:2,by:null,patient:{cohorts:{id:C2}}}]",
        answer(
            schema
                .groupBy("Samples")
                .select(s(COUNT), by(path("source")), s("patient", s("cohorts", s("id"))))));
  }

  @Test
  void theFilterOfTheGroupedCount_selectsRows_andKeepsAllTheirValues() {
    assertEquals(
        "[{_count:1,by:{name:D1,label:Cohort A}},{_count:1,by:{name:D2,label:D2}}]",
        answer(
            schema
                .groupBy("Patients")
                .select(s(COUNT), by(DIRECT, THROUGH_SAMPLES, THROUGH_COHORTS))
                .where(f("datasets", f("id", EQUALS, "D1")))));
    assertEquals(
        "[{_count:1,by:{name:2019-01-01,2020-01-01,label:2019}},"
            + "{_count:1,by:{name:2021-01-01,2022-01-01,label:2021}}]",
        answer(
            schema
                .groupBy("Patients")
                .select(s(COUNT), by(path("enrolled"), path("samples.collected")))
                .where(f("gender", EQUALS, "female"))));
    assertEquals(
        "[{_count:1,by:{name:female,label:female}}]",
        answer(
            schema
                .groupBy("Patients")
                .select(s(COUNT), by(path("gender")))
                .where(f("samples", f("type", f("name", EQUALS, "serum"))))));
  }

  @Test
  void beacon_countsAnIndividualInADatasetThatHoldsBothTheSampleAndTheRole() {
    assertEquals(
        "[{by:{name:A,label:A},individual:{_count:1}},"
            + "{by:{name:B,label:B},individual:{_count:2}},"
            + "{by:null,individual:{_count:2}}]",
        observationsWithRole("case"));
    assertEquals("[{by:{name:A,label:A},individual:{_count:1}}]", observationsWithRole("control"));
  }

  @Test
  void beacon_countsInTotalWhoeverIsInAnyDataset() {
    assertEquals(
        "[{by:{name:all,label:all},individual:{_count:3}},{by:null,individual:{_count:2}}]",
        observationsWithRole("case", "all"));
  }

  private static String observationsWithRole(String role) {
    return observationsWithRole(role, null);
  }

  private static String observationsWithRole(String role, String other) {
    Filter withRole = f("individual", f("subpopulations", f("cohort role", EQUALS, role)));
    return answer(
        beacon
            .groupBy("Observations")
            .select(
                by(
                        path("sample.included in resources"),
                        path("individual.subpopulations.resource", withRole))
                    .needsEveryPath(true)
                    .other(other),
                s("individual", s(COUNT)))
            .where(withRole));
  }

  /** One individual and one sample per value of the Lens mapping, and one of each without. */
  private static void createLensSamples(Schema target) {
    createTerms(target, "Genders", LENS_GENDER, "unmapped gender");
    createTerms(target, "Sample types", LENS_SAMPLE_KIND, "Hair");
    target.create(
        table(
            "Individuals",
            column("id").setPkey(),
            column("gender at birth").setType(ONTOLOGY).setRefTable("Genders")),
        table(
            "Samples",
            column("id").setPkey(),
            column("sample type").setType(ONTOLOGY).setRefTable("Sample types")));
    insertOnePerTerm(target, "Individuals", "gender at birth", "Genders");
    insertOnePerTerm(target, "Samples", "sample type", "Sample types");
  }

  private static void createTerms(
      Schema target, String table, List<SelectGroup> groups, String unmapped) {
    target.create(table(table).setTableType(TableType.ONTOLOGIES));
    target.getTable(table).insert(row("name", unmapped));
    for (SelectGroup group : groups) {
      group.values().stream()
          .filter(Objects::nonNull)
          .forEach(value -> target.getTable(table).insert(row("name", value)));
    }
  }

  private static void insertOnePerTerm(
      Schema target, String table, String column, String ontology) {
    target.getTable(table).insert(row("id", "without"));
    for (Row term : target.getTable(ontology).retrieveRows()) {
      String name = term.getString("name");
      target.getTable(table).insert(row("id", name, column, name));
    }
  }

  @Test
  void lens_getsOneBarPerValueOfItsMapping() {
    assertEquals(
        "[{_count:1,by:{name:male,label:male}},{_count:1,by:{name:female,label:female}},"
            + "{_count:6,by:{name:other,label:other}},"
            + "{_count:2,by:{name:sex_uncharted,label:sex_uncharted}},"
            + "{_count:1,by:{name:unmapped gender,label:unmapped gender}}]",
        lensBars("Individuals", "gender at birth", LENS_GENDER));
    StringBuilder expected = new StringBuilder("[");
    for (SelectGroup kind : LENS_SAMPLE_KIND) {
      expected.append(
          "{_count:%d,by:{name:%s,label:%s}},"
              .formatted(kind.values().size(), kind.name(), kind.name()));
    }
    expected.append("{_count:1,by:{name:Hair,label:Hair}},{_count:1,by:null}]");
    assertEquals(expected.toString(), lensBars("Samples", "sample type", LENS_SAMPLE_KIND));
  }

  private static String lensBars(String table, String path, List<SelectGroup> groups) {
    return answer(
        lens.groupBy(table)
            .select(s(COUNT), by(path(path)).groups(groups.toArray(SelectGroup[]::new))));
  }

  private static void assertPatients(String expected, SelectColumn... columns) {
    assertEquals("[" + expected + "]", answer(schema.groupBy("Patients").select(columns)));
  }

  private static String answer(Query groupBy) {
    String json = groupBy.retrieveJSON();
    return json.substring(json.indexOf('['), json.length() - 1).replace("\"", "");
  }

  private static void assertRefused(String message, SelectColumn by) {
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () -> schema.groupBy("Patients").select(s(COUNT), by).retrieveJSON());
    assertTrue(exception.getMessage().contains(message), exception.getMessage());
  }
}
