package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.datamodels.test.CrossSchemaReferenceExample;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestGraphqlCube {

  private static final String SCHEMA_NAME = TestGraphqlCube.class.getSimpleName();
  private static final String SCHEMA_NAME_DIMS = SCHEMA_NAME + "_dims";
  private static final String SCHEMA_NAME_CROSS_1 = SCHEMA_NAME + "_cross1";
  private static final String SCHEMA_NAME_CROSS_2 = SCHEMA_NAME + "_cross2";
  private static final String SCHEMA_NAME_LONG = SCHEMA_NAME + "_long";
  private static final String SCHEMA_NAME_MEASURES = SCHEMA_NAME + "_measures";
  private static final String SCHEMA_NAME_FILTER = SCHEMA_NAME + "_filter";
  private static final String CROSS_USER = "TestGraphqlCubeCrossUser";
  private static final String ROOT_READER = "TestGraphqlCubeRootReader";
  private static final String ROOT_ONLY_ROLE = "RootOnly";
  private static final String COUNTER = "TestGraphqlCubeCounter";
  private static final String NO_LEVEL_ROLE = "NoLevel";
  private static final String TIMEOUT_VIEWER = "TestGraphqlCubeTimeoutViewer";
  private static final String TIMEOUT_MANAGER = "TestGraphqlCubeTimeoutManager";
  private static final String CUBE_PATIENTS = "Patients_cube";
  private static final String COUNT = "_count";
  private static final String SEARCH_ARGUMENT = "search";
  private static final String NAME = "name";
  private static final String SAMPLES = "samples";
  private static final String PATIENTS = "Patients";
  private static final String SAMPLE_TYPES = "SampleTypes";
  private static final String AUTHORS = "Authors";
  private static final String AUTHORS_CUBE = "Authors_cube";
  private static final String COUNTRIES = "Countries";
  private static final String BOOKS = "Books";

  private static Database database;
  private static GraphqlExecutor patientsGraphql;
  private static GraphqlExecutor dimsGraphql;
  private static GraphqlExecutor crossSchemaGraphql;
  private static GraphqlExecutor longNamesGraphql;
  private static GraphqlExecutor measuresGraphql;
  private static GraphqlExecutor filterGraphql;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME);
    database.dropSchemaIfExists(SCHEMA_NAME_DIMS);
    database.setUserPassword(new Username(COUNTER), COUNTER);
    database.setUserPassword(new Username(ROOT_READER), ROOT_READER);
    database.setUserPassword(new Username(CROSS_USER), CROSS_USER);
    patientsGraphql = new GraphqlExecutor(createPatientsSchema());
    dimsGraphql = new GraphqlExecutor(createDimsSchema());
    crossSchemaGraphql = new GraphqlExecutor(createCrossSchemas());
    longNamesGraphql = new GraphqlExecutor(createLongNamesSchema());
    measuresGraphql = new GraphqlExecutor(createMeasuresSchema());
    filterGraphql = new GraphqlExecutor(createFilterSchema());
    createRolesSchema();
    createOneLevelSchemas();
    createLifelinesSchema();
    createPalgaSchema();
    createCatalogueSchema();
    createLookupsSchema();
  }

  private static Schema createFilterSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_FILTER);
    Schema schema = database.createSchema(SCHEMA_NAME_FILTER);
    schema.create(
        table("Instruments").setTableType(TableType.ONTOLOGIES),
        table("Events").setTableType(TableType.ONTOLOGIES),
        table("Diagnoses").setTableType(TableType.ONTOLOGIES));
    schema.getTable("Diagnoses").insert(row(NAME, "cardio"), row(NAME, "diabetes"));
    schema
        .getTable("Diagnoses")
        .insert(
            row(NAME, "hypertension", "parent", "cardio"),
            row(NAME, "arrhythmia", "parent", "cardio"));
    schema.getTable("Instruments").insert(row(NAME, "BP"), row(NAME, "BMI"));
    schema.getTable("Events").insert(row(NAME, "baseline"), row(NAME, "followup"));
    schema.create(
        table(
            "Participants",
            column("id").setPkey(),
            column("interests").setType(ONTOLOGY_ARRAY).setRefTable("Instruments"),
            column("diagnoses").setType(ONTOLOGY_ARRAY).setRefTable("Diagnoses")),
        table(
            "Records",
            column("id").setPkey(),
            column("participant").setType(REF).setRefTable("Participants"),
            column("instrument").setType(ONTOLOGY).setRefTable("Instruments"),
            column("event").setType(ONTOLOGY).setRefTable("Events")));
    schema
        .getTable("Participants")
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable("Records").setRefBack("participant"));
    schema
        .getTable("Participants")
        .insert(
            row("id", "P1", "interests", "BP,BMI", "diagnoses", "hypertension,diabetes"),
            row("id", "P2", "interests", "BP", "diagnoses", "arrhythmia,hypertension"),
            row("id", "P3", "diagnoses", "cardio,diabetes"),
            row("id", "P4"));
    schema
        .getTable("Records")
        .insert(
            record("R1", "P1", "BP", "baseline"),
            record("R2", "P1", "BMI", "followup"),
            record("R3", "P2", "BP", "baseline"),
            record("R4", "P2", "BP", "followup"),
            record("R5", "P3", "BMI", null),
            record("R6", "P1", "BMI", "baseline"),
            record("R7", "P2", "BP", null));
    return database.getSchema(SCHEMA_NAME_FILTER);
  }

  private static org.molgenis.emx2.Row record(
      String id, String participant, String instrument, String event) {
    return row("id", id, "participant", participant, "instrument", instrument, "event", event);
  }

  private static final String BP = "{records:{instrument:{name:{equals:\"BP\"}}}}";
  private static final String BP_MEMBERS = "{instrument:{name:{equals:\"BP\"}}}";
  private static final String BMI_MEMBERS = "{instrument:{name:{equals:\"BMI\"}}}";
  private static final String PARTICIPANTS_CUBE = "Participants_cube";

  private static JsonNode recordsPerInstrument(String topFilter, String recordsFilter)
      throws IOException {
    String top = topFilter.isEmpty() ? "" : "(filter:" + topFilter + ")";
    String node = recordsFilter.isEmpty() ? "" : "(filter:" + recordsFilter + ")";
    return execute(
            filterGraphql,
            "{Participants_cube" + top + "{_count records" + node + "{instrument{name} _count}}}")
        .get(PARTICIPANTS_CUBE);
  }

  private static void assertInstrumentGroup(
      JsonNode group, String instrument, int participants, int records) {
    assertEquals(instrument, group.at("/records/instrument/name").asText());
    assertEquals(participants, group.get(COUNT).asInt());
    assertEquals(records, group.at("/records/_count").asInt());
  }

  private static void assertNoMembersGroup(JsonNode group, int participants) {
    assertEquals(participants, group.get(COUNT).asInt());
    assertTrue(isNothing(group.get("records")));
  }

  @Test
  void topFilterThroughAList_selectsRootsAndKeepsEveryMember() throws IOException {
    JsonNode groups = recordsPerInstrument(BP, "");
    assertEquals(2, groups.size());
    assertInstrumentGroup(groups.get(0), "BMI", 1, 2);
    assertInstrumentGroup(groups.get(1), "BP", 2, 4);
  }

  @Test
  void nodeFilterAtDepthOne_limitsMembersAndRootsWithoutMatchFallInTheNullGroup()
      throws IOException {
    JsonNode groups = recordsPerInstrument("", BP_MEMBERS);
    assertEquals(2, groups.size());
    assertInstrumentGroup(groups.get(0), "BP", 2, 4);
    assertNoMembersGroup(groups.get(1), 2);
  }

  @Test
  void nodeFilterOnARefArray_sendsRootsWithoutAMatchingMemberToTheNullGroup() throws IOException {
    JsonNode groups =
        execute(
                filterGraphql,
                "{Participants_cube{_count interests(filter:{name:{equals:\"BMI\"}}){name _count}}}")
            .get(PARTICIPANTS_CUBE);
    assertEquals(2, groups.size());
    assertEquals("BMI", groups.at("/0/interests/name").asText());
    assertEquals(1, groups.at("/0/_count").asInt());
    assertEquals(1, groups.at("/0/interests/_count").asInt());
    assertEquals(3, groups.at("/1/_count").asInt());
    assertTrue(isNothing(groups.at("/1/interests")));
  }

  private static JsonNode diagnosisGroups(String termFilter) throws IOException {
    return execute(
            filterGraphql, "{Participants_cube{_count diagnoses(filter:" + termFilter + "){name}}}")
        .get(PARTICIPANTS_CUBE);
  }

  private static void assertDiagnosisGroup(JsonNode group, String term, int participants) {
    assertEquals(participants, group.get(COUNT).asInt());
    if (term == null) {
      assertTrue(isNothing(group.get("diagnoses")));
    } else {
      assertEquals(term, group.at("/diagnoses/name").asText());
    }
  }

  @Test
  void ontologyOperatorInANodeFilter_limitsGroupsToTheTermAndItsDescendants() throws IOException {
    JsonNode cardio = diagnosisGroups("{_match_any_including_children:[\"cardio\"]}");
    assertEquals(4, cardio.size());
    assertDiagnosisGroup(cardio.get(0), "arrhythmia", 1);
    assertDiagnosisGroup(cardio.get(1), "cardio", 1);
    assertDiagnosisGroup(cardio.get(2), "hypertension", 2);
    assertDiagnosisGroup(cardio.get(3), null, 1);

    JsonNode hypertension = diagnosisGroups("{_match_any_including_children:[\"hypertension\"]}");
    assertEquals(2, hypertension.size());
    assertDiagnosisGroup(hypertension.get(0), "hypertension", 2);
    assertDiagnosisGroup(hypertension.get(1), null, 2);
  }

  @Test
  void nodeFilterAtDepthTwo_limitsMembersAtEachDepth() throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Patients_cube{_count samples(filter:{type:{name:{equals:\"tumour\"}}})"
                    + "{_count aliquots(filter:{assay:{equals:\"a\"}}){assay _count}}}}")
            .get(CUBE_PATIENTS);
    assertEquals(3, groups.size());
    assertEquals("a", groups.at("/0/samples/aliquots/assay").asText());
    assertDepthGroup(groups.get(0), 2, 3, 3);
    assertEquals(1, groups.at("/1/_count").asInt());
    assertEquals(1, groups.at("/1/samples/_count").asInt());
    assertTrue(isNothing(groups.at("/1/samples/aliquots")));
    assertEquals(1, groups.at("/2/_count").asInt());
    assertTrue(isNothing(groups.at("/2/samples")));
  }

  @Test
  void nodeFilterOnARef_limitsTheReferencedRowsAndOthersFallInTheNullGroup() throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Samples_cube{_count patient(filter:{id:{equals:\"P1\"}}){id _count}}}")
            .get("Samples_cube");
    assertEquals(2, groups.size());
    assertEquals("P1", groups.at("/0/patient/id").asText());
    assertEquals(2, groups.at("/0/_count").asInt());
    assertEquals(1, groups.at("/0/patient/_count").asInt());
    assertEquals(3, groups.at("/1/_count").asInt());
    assertTrue(isNothing(groups.at("/1/patient")));
  }

  @Test
  void oneListAliasedTwice_isTwoNodesAndARootCountsOncePerCombinationOfMembers()
      throws IOException {
    JsonNode groups =
        execute(
                filterGraphql,
                "{Participants_cube{_count"
                    + " bp:records(filter:"
                    + BP_MEMBERS
                    + "){event{name} _count}"
                    + " bmi:records(filter:"
                    + BMI_MEMBERS
                    + "){event{name} _count}}}")
            .get(PARTICIPANTS_CUBE);
    List<String> found = new ArrayList<>();
    groups.forEach(
        group ->
            found.add(
                group.get(COUNT).asInt()
                    + " "
                    + member(group.get("bp"))
                    + " "
                    + member(group.get("bmi"))));
    Collections.sort(found);
    assertEquals(
        List.of(
            "1 baseline:1 baseline:1",
            "1 baseline:1 followup:1",
            "1 baseline:1 none",
            "1 followup:1 none",
            "1 noEvent:1 none",
            "1 none noEvent:1",
            "1 none none"),
        found);
  }

  private static String member(JsonNode node) {
    if (isNothing(node)) {
      return "none";
    }
    JsonNode event = node.get("event");
    return (isNothing(event) ? "noEvent" : event.get(NAME).asText())
        + ":"
        + node.get(COUNT).asInt();
  }

  @Test
  void isNullOnAMembersValue_inANodeFilterLimitsMembers() throws IOException {
    JsonNode withoutEvent = recordsPerInstrument("", "{event:{_is_null:true}}");
    assertEquals(3, withoutEvent.size());
    assertInstrumentGroup(withoutEvent.get(0), "BMI", 1, 1);
    assertInstrumentGroup(withoutEvent.get(1), "BP", 1, 1);
    assertNoMembersGroup(withoutEvent.get(2), 2);

    JsonNode withEvent = recordsPerInstrument("", "{event:{_is_null:false}}");
    assertEquals(3, withEvent.size());
    assertInstrumentGroup(withEvent.get(0), "BMI", 1, 2);
    assertInstrumentGroup(withEvent.get(1), "BP", 2, 3);
    assertNoMembersGroup(withEvent.get(2), 2);
  }

  @Test
  void isNullOnARefback_inTheTopFilterSelectsRootsAndLimitsNoMembers() throws IOException {
    JsonNode none =
        execute(filterGraphql, "{Participants_cube(filter:{records:{_is_null:true}}){_count}}")
            .get(PARTICIPANTS_CUBE);
    assertEquals(1, none.size());
    assertEquals(1, none.at("/0/_count").asInt());

    JsonNode some = recordsPerInstrument("{records:{_is_null:false}}", "");
    assertEquals(2, some.size());
    assertInstrumentGroup(some.get(0), "BMI", 2, 3);
    assertInstrumentGroup(some.get(1), "BP", 2, 4);
  }

  @Test
  void isNullOnARefArray_inTheTopFilterSelectsRootsAndLimitsNoMembers() throws IOException {
    JsonNode none =
        execute(
                filterGraphql,
                "{Participants_cube(filter:{interests:{_is_null:true}}){_count interests{name}}}")
            .get(PARTICIPANTS_CUBE);
    assertEquals(1, none.size());
    assertEquals(2, none.at("/0/_count").asInt());
    assertTrue(isNothing(none.at("/0/interests")));

    JsonNode some =
        execute(
                filterGraphql,
                "{Participants_cube(filter:{interests:{_is_null:false}}){_count interests{name}}}")
            .get(PARTICIPANTS_CUBE);
    assertEquals(2, some.size());
    assertEquals("BMI", some.at("/0/interests/name").asText());
    assertEquals(1, some.at("/0/_count").asInt());
    assertEquals("BP", some.at("/1/interests/name").asText());
    assertEquals(2, some.at("/1/_count").asInt());
  }

  @Test
  void participantsWithAllOfTwoInstrumentEventRecords_groupedByInstrument() throws IOException {
    String bpAtBaseline =
        "{records:{instrument:{name:{equals:\"BP\"}},event:{name:{equals:\"baseline\"}}}}";
    String bmiAtFollowup =
        "{records:{instrument:{name:{equals:\"BMI\"}},event:{name:{equals:\"followup\"}}}}";
    String eitherRecord =
        "{_or:[{instrument:{name:{equals:\"BP\"}},event:{name:{equals:\"baseline\"}}},"
            + "{instrument:{name:{equals:\"BMI\"}},event:{name:{equals:\"followup\"}}}]}";
    JsonNode groups =
        recordsPerInstrument("{_and:[" + bpAtBaseline + "," + bmiAtFollowup + "]}", eitherRecord);
    assertEquals(2, groups.size());
    assertInstrumentGroup(groups.get(0), "BMI", 1, 1);
    assertInstrumentGroup(groups.get(1), "BP", 1, 1);
  }

  private static Schema createMeasuresSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_MEASURES);
    Schema schema = database.createSchema(SCHEMA_NAME_MEASURES);
    schema.create(table("Instruments").setTableType(TableType.ONTOLOGIES));
    schema.getTable("Instruments").insert(row(NAME, "BP"), row(NAME, "BMI"));
    schema.create(
        table(
            "Participants",
            column("id").setPkey(),
            column("weight").setType(INT),
            column("big").setType(INT)),
        table(
            "Records",
            column("id").setPkey(),
            column("participant").setType(REF).setRefTable("Participants"),
            column("instrument").setType(ONTOLOGY).setRefTable("Instruments"),
            column("score").setType(DECIMAL)),
        table(
            "Notes",
            column("id").setPkey(),
            column("participant").setType(REF).setRefTable("Participants")));
    schema
        .getTable("Participants")
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable("Records").setRefBack("participant"))
        .add(column("notes").setType(REFBACK).setRefTable("Notes").setRefBack("participant"));
    schema
        .getTable("Participants")
        .insert(
            row("id", "P1", "weight", 70, "big", 2000000000),
            row("id", "P2", "weight", 80, "big", 2000000000),
            row("id", "P3"),
            row("id", "P4", "weight", 70, "big", 1));
    schema
        .getTable("Records")
        .insert(
            row("id", "R1", "participant", "P1", "instrument", "BP", "score", 1.5),
            row("id", "R2", "participant", "P1", "instrument", "BP", "score", 2.5),
            row("id", "R3", "participant", "P2", "instrument", "BP", "score", 5.0),
            row("id", "R4", "participant", "P2", "instrument", "BMI", "score", 7.0),
            row("id", "R5", "participant", "P4", "instrument", "BP", "score", 1.5));
    schema
        .getTable("Notes")
        .insert(
            row("id", "N1", "participant", "P1"),
            row("id", "N2", "participant", "P1"),
            row("id", "N3", "participant", "P1"),
            row("id", "N4", "participant", "P2"));
    return database.getSchema(SCHEMA_NAME_MEASURES);
  }

  @Test
  void measuresOnlyNodes_doNotSplitGroupsAndEachNodeAggregatesAtItsOwnGrain() throws IOException {
    JsonNode groups =
        execute(
                measuresGraphql,
                "{Participants_cube{_count _sum{weight big} _avg{weight}"
                    + " records{_count _sum{score} _avg{score}} notes{_count}}}")
            .get("Participants_cube");
    assertEquals(1, groups.size());
    JsonNode total = groups.get(0);
    assertEquals(4, total.get(COUNT).asInt());
    assertEquals(220, total.at("/_sum/weight").asInt());
    assertTrue(total.at("/_sum/weight").isIntegralNumber());
    assertEquals(4000000001L, total.at("/_sum/big").asLong());
    assertEquals(220.0 / 3, total.at("/_avg/weight").asDouble(), 1e-9);
    assertEquals(5, total.at("/records/_count").asInt());
    assertEquals(17.5, total.at("/records/_sum/score").asDouble(), 1e-9);
    assertEquals(3.5, total.at("/records/_avg/score").asDouble(), 1e-9);
    assertEquals(4, total.at("/notes/_count").asInt());
  }

  @Test
  void valueCountsOncePerRowNotOncePerDistinctValue() throws IOException {
    JsonNode groups =
        execute(
                measuresGraphql,
                "{Participants_cube{_count _sum{weight} _avg{weight}"
                    + " records{instrument{name} _count _sum{score}}}}")
            .get("Participants_cube");
    assertEquals(3, groups.size());
    JsonNode bmi = groups.get(0);
    assertEquals("BMI", bmi.at("/records/instrument/name").asText());
    assertEquals(80.0, bmi.at("/_sum/weight").asDouble(), 1e-9);
    assertEquals(7.0, bmi.at("/records/_sum/score").asDouble(), 1e-9);
    JsonNode bp = groups.get(1);
    assertEquals(3, bp.get(COUNT).asInt());
    assertEquals(220.0, bp.at("/_sum/weight").asDouble(), 1e-9);
    assertEquals(220.0 / 3, bp.at("/_avg/weight").asDouble(), 1e-9);
    assertEquals(4, bp.at("/records/_count").asInt());
    assertEquals(10.5, bp.at("/records/_sum/score").asDouble(), 1e-9);
    JsonNode none = groups.get(2);
    assertEquals(1, none.get(COUNT).asInt());
    assertTrue(isNothing(none.at("/_sum/weight")));
  }

  @Test
  void measuresOnlyNodeUnderRootWithoutMembers_hasZeroCountAndNullMeasures() throws IOException {
    JsonNode groups =
        execute(
                measuresGraphql,
                "{Participants_cube(filter:{id:{equals:\"P3\"}}){_count"
                    + " records{_count _sum{score} _avg{score}}}}")
            .get("Participants_cube");
    assertEquals(1, groups.size());
    assertEquals(1, groups.get(0).get(COUNT).asInt());
    assertEquals(0, groups.get(0).at("/records/_count").asInt());
    assertTrue(isNothing(groups.get(0).at("/records/_sum/score")));
    assertTrue(isNothing(groups.get(0).at("/records/_avg/score")));
  }

  @Test
  void measureOnRefNode_countsEachReferencedRowOnce() throws IOException {
    JsonNode groups =
        execute(measuresGraphql, "{Records_cube{instrument{name} participant{_sum{weight}}}}")
            .get("Records_cube");
    assertEquals(2, groups.size());
    assertEquals("BMI", groups.get(0).at("/instrument/name").asText());
    assertEquals(80, groups.get(0).at("/participant/_sum/weight").asInt());
    assertEquals(220, groups.get(1).at("/participant/_sum/weight").asInt());
  }

  private static String longName(String prefix, int length) {
    return prefix + "x".repeat(length - prefix.length());
  }

  private static Schema createLongNamesSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_LONG);
    Schema schema = database.createSchema(SCHEMA_NAME_LONG);
    schema.create(
        table(
            longName("Deep", 31),
            column("id").setPkey(),
            column(longName("enumone", 63)).setType(ENUM).setAllowedValues("a", "b"),
            column(longName("enumtwo", 63)).setType(ENUM).setAllowedValues("x", "y")),
        table(
            longName("Leaf", 31),
            column("id").setPkey(),
            column(longName("linkthree", 63)).setType(REF).setRefTable(longName("Deep", 31))),
        table(
            longName("Mid", 31),
            column("id").setPkey(),
            column(longName("linktwo", 63)).setType(REF).setRefTable(longName("Leaf", 31))),
        table(
            longName("Root", 31),
            column("id").setPkey(),
            column(longName("linkone", 63)).setType(REF).setRefTable(longName("Mid", 31))));
    schema
        .getTable(longName("Deep", 31))
        .insert(
            row("id", "d1", longName("enumone", 63), "a", longName("enumtwo", 63), "x"),
            row("id", "d2", longName("enumone", 63), "a", longName("enumtwo", 63), "y"));
    schema
        .getTable(longName("Leaf", 31))
        .insert(
            row("id", "l1", longName("linkthree", 63), "d1"),
            row("id", "l2", longName("linkthree", 63), "d2"));
    schema
        .getTable(longName("Mid", 31))
        .insert(
            row("id", "m1", longName("linktwo", 63), "l1"),
            row("id", "m2", longName("linktwo", 63), "l2"));
    schema
        .getTable(longName("Root", 31))
        .insert(
            row("id", "r1", longName("linkone", 63), "m1"),
            row("id", "r2", longName("linkone", 63), "m2"),
            row("id", "r3", longName("linkone", 63), "m1"));
    return database.getSchema(SCHEMA_NAME_LONG);
  }

  private static Schema createCrossSchemas() {
    database.dropSchemaIfExists(SCHEMA_NAME_CROSS_2);
    database.dropSchemaIfExists(SCHEMA_NAME_CROSS_1);
    Schema schema1 = database.createSchema(SCHEMA_NAME_CROSS_1);
    Schema schema2 = database.createSchema(SCHEMA_NAME_CROSS_2);
    CrossSchemaReferenceExample.create(schema1, schema2);
    return schema2;
  }

  private static Schema createPatientsSchema() {
    Schema schema = database.createSchema(SCHEMA_NAME);
    schema.create(table(SAMPLE_TYPES).setTableType(TableType.ONTOLOGIES));
    schema.getTable(SAMPLE_TYPES).insert(row(NAME, "tumour"), row(NAME, "normal"));
    schema.create(
        table(PATIENTS, column("id").setPkey(), column("notes")),
        table(
            "Samples",
            column("patient").setType(REF).setRefTable(PATIENTS).setPkey(),
            column("sampleId").setPkey(),
            column("type").setType(ONTOLOGY).setRefTable(SAMPLE_TYPES)));
    schema.create(
        table(
            "Aliquots",
            column("sample").setType(REF).setRefTable("Samples").setPkey(),
            column("aliquotId").setPkey(),
            column("assay").setType(ENUM).setAllowedValues("a", "b")));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable("Samples").setRefBack("patient"));
    schema
        .getTable("Samples")
        .getMetadata()
        .add(column("aliquots").setType(REFBACK).setRefTable("Aliquots").setRefBack("sample"));
    schema.getTable(PATIENTS).insert(row("id", "P1"), row("id", "P2"), row("id", "P3"));
    schema.getTable(PATIENTS).insert(row("id", "P4"));
    schema
        .getTable("Samples")
        .insert(
            sample("P1", "S1", "tumour"),
            sample("P1", "S2", "normal"),
            sample("P2", "S3", "tumour"),
            sample("P2", "S4", "tumour"),
            sample("P3", "S5", "tumour"));

    schema
        .getTable("Aliquots")
        .insert(
            aliquot("S1", "A1", "a"),
            aliquot("S1", "A2", "b"),
            aliquot("S3", "A3", "a"),
            aliquot("S4", "A4", "a"));

    schema.create(table("Diagnoses").setTableType(TableType.ONTOLOGIES));
    schema.getTable("Diagnoses").insert(row(NAME, "d1"), row(NAME, "d2"), row(NAME, "d3"));
    schema.create(
        table(
            "Clients",
            column("id").setPkey(),
            column("diagnoses").setType(ONTOLOGY_ARRAY).setRefTable("Diagnoses")),
        table(
            "Visits",
            column("id").setPkey(),
            column("client").setType(REF).setRefTable("Clients")));
    schema
        .getTable("Clients")
        .insert(
            row("id", "C1", "diagnoses", "d1,d2"),
            row("id", "C2", "diagnoses", "d1"),
            row("id", "C3", "diagnoses", "d3"));
    schema
        .getTable("Visits")
        .insert(
            row("id", "V1", "client", "C1"),
            row("id", "V2", "client", "C1"),
            row("id", "V3", "client", "C2"),
            row("id", "V4", "client", "C3"));
    return database.getSchema(SCHEMA_NAME);
  }

  private static org.molgenis.emx2.Row sample(String patient, String id, String type) {
    return row("patient", patient, "sampleId", id, "type", type);
  }

  private static org.molgenis.emx2.Row aliquot(String sample, String id, String assay) {
    return row(
        "sample.patient",
        "S1".equals(sample) ? "P1" : "P2",
        "sample.sampleId",
        sample,
        "aliquotId",
        id,
        "assay",
        assay);
  }

  private static Schema createDimsSchema() {
    Schema schema = database.createSchema(SCHEMA_NAME_DIMS);
    schema.create(table("Kinds").setTableType(TableType.ONTOLOGIES));
    schema.getTable("Kinds").insert(row(NAME, "novel"));
    schema.create(
        table(COUNTRIES, column("id").setPkey(), column(NAME)),
        table(
            AUTHORS,
            column("id").setPkey(),
            column("notes"),
            column("country").setType(REF).setRefTable(COUNTRIES),
            column("born").setType(DATE),
            column("status").setType(ENUM).setAllowedValues("active", "retired"),
            column("alive").setType(BOOL),
            column("tags").setType(ENUM_ARRAY).setAllowedValues("a", "b"),
            column("age").setType(INT),
            column("weight").setType(DECIMAL).setCubeBins("60.5"),
            column("rank").setType(INT).setCubeBins("3"),
            column("visits").setType(LONG).setCubeBins("100"),
            column("ats").setType(DATETIME_ARRAY)),
        table(
            BOOKS,
            column("id").setPkey(),
            column("title"),
            column("author").setType(REF).setRefTable(AUTHORS),
            column("kind").setType(ONTOLOGY).setRefTable("Kinds")));
    schema
        .getTable(AUTHORS)
        .getMetadata()
        .add(column(BOOKS).setType(REFBACK).setRefTable(BOOKS).setRefBack("author"));
    schema
        .getTable(COUNTRIES)
        .insert(row("id", "c1", NAME, "Georgia"), row("id", "c2", NAME, "Georgia"));
    schema
        .getTable(AUTHORS)
        .insert(
            row(
                "id",
                "a1",
                "country",
                "c1",
                "born",
                "2001-05-05",
                "status",
                "active",
                "alive",
                true,
                "tags",
                "a,b",
                "age",
                40,
                "weight",
                70.5,
                "rank",
                5,
                "visits",
                5000000000L,
                "ats",
                "2001-03-03T10:00:00"),
            row(
                "id",
                "a2",
                "country",
                "c2",
                "born",
                "2001-07-07",
                "status",
                "retired",
                "alive",
                false,
                "tags",
                "a",
                "age",
                50,
                "weight",
                55,
                "rank",
                1),
            row("id", "a3", "born", "2003-01-01"));
    schema
        .getTable(BOOKS)
        .insert(row("id", "b1", "author", "a2"), row("id", "b2", "author", "a3", "kind", "novel"));
    return database.getSchema(SCHEMA_NAME_DIMS);
  }

  @Test
  void patientsPerSampleType_countsEachRootAndEachSampleOncePerGroup() throws IOException {
    JsonNode groups =
        execute(patientsGraphql, "{Patients_cube{_count samples{type{name} _count}}}")
            .get(CUBE_PATIENTS);
    assertEquals(3, groups.size());
    assertGroup(groups.get(0), 1, "normal", 1);
    assertGroup(groups.get(1), 3, "tumour", 4);
    assertEquals(1, groups.get(2).get(COUNT).asInt());
    assertTrue(isNothing(groups.get(2).get(SAMPLES)));
    assertEquals(
        4,
        execute(patientsGraphql, "{Patients_cube{_count}}").at("/Patients_cube/0/_count").asInt());
    assertEquals(1, execute(patientsGraphql, "{Patients_cube{_count}}").get(CUBE_PATIENTS).size());
  }

  private static void assertGroup(JsonNode group, int roots, String type, int samples) {
    assertEquals(roots, group.get(COUNT).asInt());
    assertEquals(type, group.at("/samples/type/name").asText());
    assertEquals(samples, group.at("/samples/_count").asInt());
  }

  @Test
  void orderbyCountWithLimitAndOffset_pagesGroups() throws IOException {
    JsonNode first =
        execute(
                patientsGraphql,
                "{Patients_cube(orderby:[{_count:DESC}],limit:1){_count samples{type{name}}}}")
            .get(CUBE_PATIENTS);
    assertEquals(1, first.size());
    assertEquals("tumour", first.at("/0/samples/type/name").asText());
    JsonNode second =
        execute(
                patientsGraphql,
                "{Patients_cube(orderby:[{_count:DESC}],limit:1,offset:1){_count samples{type{name}}}}")
            .get(CUBE_PATIENTS);
    assertEquals(1, second.size());
    assertEquals("normal", second.at("/0/samples/type/name").asText());
  }

  @Test
  void nestedOrderbyAndSearch_orderGroupsAndSelectRoots() throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Patients_cube(orderby:[{samples:{type:{name:DESC}}}]){samples{type{name}}}}")
            .get(CUBE_PATIENTS);
    assertEquals("tumour", groups.at("/0/samples/type/name").asText());
    assertEquals("normal", groups.at("/1/samples/type/name").asText());
    assertTrue(isNothing(groups.at("/2/samples")));

    JsonNode searched =
        execute(patientsGraphql, "{Patients_cube(search:\"P1\"){_count}}").get(CUBE_PATIENTS);
    assertEquals(1, searched.at("/0/_count").asInt());
  }

  @Test
  void filterThroughRefToRefArrayWithTwoValues_countsEachRootOnce() throws IOException {
    JsonNode result =
        execute(
            patientsGraphql,
            "{Visits_cube(filter:{client:{diagnoses:{name:{equals:[\"d1\",\"d2\"]}}}}){_count}}");
    assertEquals(3, result.at("/Visits_cube/0/_count").asInt());
    assertEquals(1, result.get("Visits_cube").size());
  }

  @Test
  void emptyNestedFilterOnARefback_selectsThePatientsWithAnySample() throws IOException {
    JsonNode patients =
        execute(patientsGraphql, "{Patients(filter:{samples:{type:{}}},orderby:{id:ASC}){id}}")
            .get(PATIENTS);
    List<String> ids = new ArrayList<>();
    patients.forEach(patient -> ids.add(patient.get("id").asText()));
    assertEquals(List.of("P1", "P2", "P3"), ids);
  }

  @Test
  void stringColumn_isNeverAGroupKeyAndSelectingItAtTheRootIsAnError() throws IOException {
    MolgenisException exception =
        assertThrows(
            MolgenisException.class, () -> execute(dimsGraphql, "{Books_cube{_count title}}"));
    assertTrue(exception.getMessage().contains("label"));
    assertThrows(MolgenisException.class, () -> execute(dimsGraphql, "{Authors_cube{notes}}"));
    List<String> authors = fieldNames(dimsGraphql, AUTHORS_CUBE);
    assertFalse(authors.contains("age"));

    JsonNode labelled =
        execute(dimsGraphql, "{Authors_cube{_count country{name}}}").get(AUTHORS_CUBE);
    assertEquals(3, labelled.size());
  }

  private static List<String> dimensionFields(GraphqlExecutor graphql, String typeName)
      throws IOException {
    return fieldNames(graphql, typeName).stream().filter(name -> !name.startsWith("_")).toList();
  }

  private static List<String> fieldNames(GraphqlExecutor graphql, String typeName)
      throws IOException {
    JsonNode type =
        execute(graphql, "{__type(name:\"" + typeName + "\"){fields{name}}}").get("__type");
    List<String> result = new ArrayList<>();
    type.get("fields").forEach(field -> result.add(field.get(NAME).asText()));
    return result;
  }

  @Test
  void twoCountriesWithTheSameName_stayTwoGroups() throws IOException {
    JsonNode groups =
        execute(dimsGraphql, "{Authors_cube{_count country{name}}}").get(AUTHORS_CUBE);
    assertEquals(3, groups.size());
    assertEquals("Georgia", groups.at("/0/country/name").asText());
    assertEquals("Georgia", groups.at("/1/country/name").asText());
    assertEquals(1, groups.at("/0/_count").asInt());
    assertEquals(1, groups.at("/1/_count").asInt());
    assertTrue(isNothing(groups.at("/2/country")));
  }

  @Test
  void noMembersAndMemberWithoutValue_areDifferentGroups() throws IOException {
    JsonNode groups =
        execute(dimsGraphql, "{Authors_cube{_count books{kind{name}}}}").get(AUTHORS_CUBE);
    assertEquals(3, groups.size());
    assertEquals("novel", groups.at("/0/books/kind/name").asText());
    assertTrue(groups.at("/1/books").isObject());
    assertTrue(isNothing(groups.at("/1/books/kind")));
    assertTrue(isNothing(groups.at("/2/books")));
    for (JsonNode group : groups) {
      assertEquals(1, group.get(COUNT).asInt());
    }
  }

  @Test
  void enumBoolAndDateDimensions_groupByValueAndYear() throws IOException {
    JsonNode statuses = execute(dimsGraphql, "{Authors_cube{_count status}}").get(AUTHORS_CUBE);
    assertEquals(3, statuses.size());
    assertEquals("active", statuses.at("/0/status").asText());
    assertEquals("retired", statuses.at("/1/status").asText());
    assertTrue(isNothing(statuses.at("/2/status")));

    JsonNode alive = execute(dimsGraphql, "{Authors_cube{_count alive}}").get(AUTHORS_CUBE);
    assertEquals(3, alive.size());
    assertFalse(alive.at("/0/alive").asBoolean());
    assertTrue(alive.at("/1/alive").asBoolean());

    JsonNode years = execute(dimsGraphql, "{Authors_cube{_count born{from to}}}").get(AUTHORS_CUBE);
    assertEquals(2, years.size());
    assertEquals(2, years.at("/0/_count").asInt());
    assertEquals("2001-01-01", years.at("/0/born/from").asText());
    assertEquals("2002-01-01", years.at("/0/born/to").asText());
    assertEquals("2003-01-01", years.at("/1/born/from").asText());

    JsonNode tags = execute(dimsGraphql, "{Authors_cube{_count tags}}").get(AUTHORS_CUBE);
    assertEquals(3, tags.size());
    assertEquals(2, tags.at("/0/_count").asInt());
    assertEquals("a", tags.at("/0/tags").asText());
    assertEquals(1, tags.at("/1/_count").asInt());
    assertEquals("b", tags.at("/1/tags").asText());
  }

  @Test
  void binnedNumberColumns_returnFromAndToTypedAsTheColumn_andColumnWithoutBinsIsNoField()
      throws IOException {
    List<String> authors = fieldNames(dimsGraphql, AUTHORS_CUBE);
    assertTrue(authors.containsAll(List.of("weight", "rank", "visits")));
    assertFalse(authors.contains("age"));
    JsonNode types =
        execute(dimsGraphql, "{__type(name:\"Authors_cube\"){fields{name type{name}}}}")
            .get("__type")
            .get("fields");
    assertEquals("CubeDecimalRange", fieldType(types, "weight"));
    assertEquals("CubeIntRange", fieldType(types, "rank"));
    assertEquals("CubeLongRange", fieldType(types, "visits"));

    JsonNode weights =
        execute(dimsGraphql, "{Authors_cube{_count weight{from to}}}").get(AUTHORS_CUBE);
    assertEquals(3, weights.size());
    assertTrue(isNothing(weights.at("/0/weight/from")));
    assertEquals(60.5, weights.at("/0/weight/to").asDouble());
    assertEquals(60.5, weights.at("/1/weight/from").asDouble());
    assertTrue(isNothing(weights.at("/1/weight/to")));
    assertTrue(isNothing(weights.at("/2/weight")));

    JsonNode ranks = execute(dimsGraphql, "{Authors_cube{rank{from to}}}").get(AUTHORS_CUBE);
    assertTrue(ranks.at("/1/rank/from").isIntegralNumber());
    assertEquals(3, ranks.at("/1/rank/from").asInt());
    JsonNode visits = execute(dimsGraphql, "{Authors_cube{visits{from to}}}").get(AUTHORS_CUBE);
    assertEquals(100L, visits.at("/0/visits/from").asLong());
    assertTrue(visits.at("/0/visits/from").isIntegralNumber());
  }

  private static String fieldType(JsonNode fields, String name) {
    for (JsonNode field : fields) {
      if (name.equals(field.get(NAME).asText())) {
        return field.at("/type/name").asText();
      }
    }
    return null;
  }

  @Test
  void levelOnAnOntology_rollsTermsUpToTheirAncestorAndIsNoArgumentOnAPlainRef()
      throws IOException {
    JsonNode top =
        execute(filterGraphql, "{Participants_cube{_count diagnoses(level:1){name}}}")
            .get(PARTICIPANTS_CUBE);
    assertEquals(3, top.size());
    assertDiagnosisGroup(top.get(0), "cardio", 3);
    assertDiagnosisGroup(top.get(1), "diabetes", 2);
    assertDiagnosisGroup(top.get(2), null, 1);

    assertThrows(
        MolgenisException.class,
        () -> execute(dimsGraphql, "{Authors_cube{_count country(level:1){name}}}"));
    assertThrows(
        MolgenisException.class,
        () -> execute(filterGraphql, "{Participants_cube{diagnoses(level:0){name}}}"));
  }

  @Test
  void levelOnAnOntology_offersOnlyTheLabelsOfTheAncestor() {
    assertThrows(
        MolgenisException.class,
        () ->
            execute(
                filterGraphql,
                "{Participants_cube{_count diagnoses(level:1){name parent{name}}}}"));
  }

  private static String cubeTimeoutAs(String user, int seconds) throws IOException {
    try {
      database.setActiveUser(new Username(user));
      GraphqlExecutor executor = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));
      return execute(executor, "{Patients_cube(timeout:" + seconds + "){_count}}").toString();
    } catch (MolgenisException e) {
      return "REFUSED: " + e.getMessage();
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void timeoutArgument_isFreeBelowTheDefault_needsManagerAbove_andStopsAtTheServerMaximum()
      throws IOException {
    Schema schema = database.getSchema(SCHEMA_NAME);
    database.setUserPassword(new Username(TIMEOUT_VIEWER), TIMEOUT_VIEWER);
    database.setUserPassword(new Username(TIMEOUT_MANAGER), TIMEOUT_MANAGER);
    schema.addMember(new Username(TIMEOUT_VIEWER), "Viewer");
    schema.addMember(new Username(TIMEOUT_MANAGER), "Manager");
    String expected = "{\"Patients_cube\":[{\"_count\":4}]}";
    assertEquals(expected, cubeTimeoutAs(TIMEOUT_VIEWER, 5));
    String viewerRefused = cubeTimeoutAs(TIMEOUT_VIEWER, 60);
    assertTrue(
        viewerRefused.startsWith("REFUSED") && viewerRefused.contains("Manager"), viewerRefused);
    assertEquals(expected, cubeTimeoutAs(TIMEOUT_MANAGER, 60));
    String aboveMaximum = cubeTimeoutAs(TIMEOUT_MANAGER, 601);
    assertTrue(aboveMaximum.startsWith("REFUSED") && aboveMaximum.contains("600"), aboveMaximum);
  }

  @Test
  void cubeThatTimesOut_namesTheLimitOfTheTimeoutArgument() throws Exception {
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try (ExecutorService holder = Executors.newSingleThreadExecutor()) {
      Future<?> held =
          holder.submit(
              () ->
                  database.tx(
                      tx -> {
                        ((SqlDatabase) tx)
                            .getJooq()
                            .execute(
                                "LOCK TABLE {0} IN ACCESS EXCLUSIVE MODE",
                                DSL.table(DSL.name(SCHEMA_NAME, "Patients")));
                        locked.countDown();
                        awaitRelease(release);
                      }));
      try {
        assertTrue(locked.await(30, TimeUnit.SECONDS));
        MolgenisException exception =
            assertThrows(
                MolgenisException.class,
                () ->
                    execute(
                        new GraphqlExecutor(database.getSchema(SCHEMA_NAME)),
                        "{Patients_cube(timeout:2){_count}}"));
        assertTrue(
            exception.getMessage().contains("did not finish within 2 seconds"),
            exception.getMessage());
        assertTrue(
            exception
                .getMessage()
                .contains(
                    "A Manager of the schema or an admin can run the cube with a longer time"),
            exception.getMessage());
        assertTrue(
            exception.getMessage().contains("maximum of 600 seconds"), exception.getMessage());
      } finally {
        release.countDown();
        held.get(30, TimeUnit.SECONDS);
      }
    }
  }

  private static void awaitRelease(CountDownLatch release) {
    try {
      release.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @Test
  void roleWithoutAnyAggregateLevel_hasNoCubeField() throws IOException {
    JsonNode viewerSchemaFields =
        execute(patientsGraphql, "{__schema{queryType{fields{name}}}}")
            .at("/__schema/queryType/fields");
    assertTrue(containsField(viewerSchemaFields, CUBE_PATIENTS));

    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.createRole(NO_LEVEL_ROLE);
    schema.addMember(new Username(COUNTER), NO_LEVEL_ROLE);
    try {
      database.setActiveUser(new Username(COUNTER));
      GraphqlExecutor counter = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));
      JsonNode counterFields =
          execute(counter, "{__schema{queryType{fields{name}}}}").at("/__schema/queryType/fields");
      assertFalse(containsField(counterFields, CUBE_PATIENTS));
      assertThrows(MolgenisException.class, () -> execute(counter, "{Patients_cube{_count}}"));
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void listsAtTwoDepths_countEachPatientSampleAndAliquotOncePerGroup() throws IOException {
    JsonNode groups =
        execute(patientsGraphql, "{Patients_cube{_count samples{_count aliquots{assay _count}}}}")
            .get(CUBE_PATIENTS);
    assertEquals(4, groups.size());
    assertDepthGroup(groups.get(0), 2, 3, 3);
    assertEquals("a", groups.at("/0/samples/aliquots/assay").asText());
    assertDepthGroup(groups.get(1), 1, 1, 1);
    assertEquals("b", groups.at("/1/samples/aliquots/assay").asText());
    assertEquals(2, groups.at("/2/_count").asInt());
    assertEquals(2, groups.at("/2/samples/_count").asInt());
    assertTrue(isNothing(groups.at("/2/samples/aliquots")));
    assertEquals(1, groups.at("/3/_count").asInt());
    assertTrue(isNothing(groups.at("/3/samples")));
  }

  private static void assertDepthGroup(JsonNode group, int patients, int samples, int aliquots) {
    assertEquals(patients, group.get(COUNT).asInt());
    assertEquals(samples, group.at("/samples/_count").asInt());
    assertEquals(aliquots, group.at("/samples/aliquots/_count").asInt());
  }

  @Test
  void countedRefNodeWithoutDimensions_countsDistinctReferencedRows() throws IOException {
    JsonNode samples =
        execute(patientsGraphql, "{Samples_cube{_count patient{_count}}}").get("Samples_cube");
    assertEquals(1, samples.size());
    assertEquals(5, samples.at("/0/_count").asInt());
    assertEquals(3, samples.at("/0/patient/_count").asInt());

    JsonNode aliquots =
        execute(patientsGraphql, "{Aliquots_cube{_count sample{_count}}}").get("Aliquots_cube");
    assertEquals(4, aliquots.at("/0/_count").asInt());
    assertEquals(3, aliquots.at("/0/sample/_count").asInt());
  }

  @Test
  void namesNearTheIdentifierLimitAtDepthThree_stillCountCorrectly() throws IOException {
    String query =
        "{%s_cube{_count %s{%s{%s{%s %s}}}}}"
            .formatted(
                longName("Root", 31),
                longName("linkone", 63),
                longName("linktwo", 63),
                longName("linkthree", 63),
                longName("enumone", 63),
                longName("enumtwo", 63));
    JsonNode groups = execute(longNamesGraphql, query).get(longName("Root", 31) + "_cube");
    assertEquals(2, groups.size());
    assertEquals(2, groups.at("/0/_count").asInt());
    assertEquals(1, groups.at("/1/_count").asInt());
    String deep =
        "/%s/%s/%s/"
            .formatted(longName("linkone", 63), longName("linktwo", 63), longName("linkthree", 63));
    assertEquals("x", groups.at("/0" + deep + longName("enumtwo", 63)).asText());
    assertEquals("y", groups.at("/1" + deep + longName("enumtwo", 63)).asText());
  }

  @Test
  void orderbyCountWithoutSelectingIt_andNullLimitAndOffset_work() throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Patients_cube(orderby:[{_count:DESC}],limit:null,offset:null){samples{type{name}}}}")
            .get(CUBE_PATIENTS);
    assertEquals(3, groups.size());
    assertEquals("tumour", groups.at("/0/samples/type/name").asText());
  }

  @Test
  void datetimeArrayYear_keepsTheTimePart() throws IOException {
    JsonNode groups = execute(dimsGraphql, "{Authors_cube{_count ats{from to}}}").get(AUTHORS_CUBE);
    assertEquals("2001-01-01T00:00:00", groups.at("/0/ats/from").asText());
    assertEquals("2002-01-01T00:00:00", groups.at("/0/ats/to").asText());
  }

  @Test
  void crossSchemaLinkWithOnlyCountInTheLinkedSchema_offersNoKeyAndNoLabel() throws IOException {
    Schema linked = database.getSchema(SCHEMA_NAME_CROSS_1);
    Schema root = database.getSchema(SCHEMA_NAME_CROSS_2);
    linked.addMember(new Username(CROSS_USER), "Count");
    root.addMember(new Username(CROSS_USER), "Viewer");
    try {
      database.setActiveUser(new Username(CROSS_USER));
      GraphqlExecutor user = new GraphqlExecutor(database.getSchema(SCHEMA_NAME_CROSS_2));
      List<String> fields = fieldNames(user, "Child_cube");
      assertTrue(fields.contains(COUNT));
      assertTrue(fields.contains("parent"));
      String parentType = linkTypeName(user, "Child_cube", "parent");
      List<String> parentFields = dimensionFields(user, parentType);
      assertEquals(List.of(), parentFields);
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void tableLevelSelectOnRootOnly_hidesLinkToTableWithoutSelect() throws IOException {
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.createRole(ROOT_ONLY_ROLE);
    schema.grant(ROOT_ONLY_ROLE, new TablePermission(PATIENTS).select(true));
    schema.addMember(new Username(ROOT_READER), ROOT_ONLY_ROLE);
    try {
      database.setActiveUser(new Username(ROOT_READER));
      GraphqlExecutor reader = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));
      List<String> fields = fieldNames(reader, CUBE_PATIENTS);
      assertTrue(fields.contains(COUNT));
      assertFalse(fields.contains(SAMPLES));
      assertEquals(1, execute(reader, "{Patients_cube{_count}}").get(CUBE_PATIENTS).size());
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void crossSchemaRefAndRefArray_groupByTheReferencedRow() throws IOException {
    JsonNode parents =
        execute(crossSchemaGraphql, "{Child_cube{_count parent{name}}}").get("Child_cube");
    assertEquals(1, parents.size());
    assertEquals("parent1", parents.at("/0/parent/name").asText());

    JsonNode species =
        execute(crossSchemaGraphql, "{PetLover_cube{_count pets{species}}}").get("PetLover_cube");
    assertEquals(2, species.size());
    assertEquals("cat", species.at("/0/pets/species").asText());
    assertEquals(1, species.at("/0/_count").asInt());
    assertEquals("dog", species.at("/1/pets/species").asText());
    assertEquals(1, species.at("/1/_count").asInt());
  }

  private static final String SCHEMA_NAME_ROLES = SCHEMA_NAME + "_roles";
  private static final String ANIMALS = "Animals";
  private static final String ANIMALS_CUBE = "Animals_cube";
  private static final String VISITS = "Visits";
  private static final String VISITS_READER = "VisitsReader";
  private static final String ROUNDS = "Rounds";
  private static final String ROUNDS_READER = "RoundsReader";
  private static final String DIAGNOSES = "Diagnoses";
  private static final String DIAGNOSIS = "diagnosis";
  private static final String AGE = "age";
  private static final String HERD_COUNT = "herd_count";
  private static final String FLU = "flu";
  private static final String RABIES = "rabies";
  private static final String USER_EXISTS_ANIMALS = "TestGraphqlCubeExistsAnimalsUser";
  private static final String USER_ANIMALS_ONLY = "TestGraphqlCubeAnimalsOnlyUser";
  private static final String SCHEMA_NAME_KEYS = SCHEMA_NAME + "_keys";
  private static final String KEYS_READER = "KeysReader";
  private static final String USER_KEYS = "TestGraphqlCubeKeysUser";
  private static final String USER_AGGREGATOR_ROUNDS = "TestGraphqlCubeAggregatorRoundsUser";
  private static final String ANIMALS_READER = "AnimalsReader";
  private static final String KIND = "kind";
  private static final String EXISTS = "_exists";
  private static final String RANGE = "_range";
  private static final String SUM = "_sum";
  private static final String AVG = "_avg";
  private static final String USER_EXISTS = "TestGraphqlCubeExistsUser";
  private static final String USER_RANGE = "TestGraphqlCubeRangeUser";
  private static final String USER_AGGREGATOR = "TestGraphqlCubeAggregatorUser";
  private static final String USER_COUNT = "TestGraphqlCubeCountUser";
  private static final String USER_VIEWER = "TestGraphqlCubeViewerUser";
  private static final String USER_AGGREGATOR_VISITS = "TestGraphqlCubeAggregatorVisitsUser";
  private static final String USER_AGGREGATOR_ANIMALS = "TestGraphqlCubeAggregatorAnimalsUser";
  private static final String USER_COUNT_VISITS = "TestGraphqlCubeCountVisitsUser";
  private static final String BIRD = "bird";
  private static final String CAT = "cat";
  private static final String DOG = "dog";
  private static final String FISH = "fish";
  private static final String URGENCY = "urgency";
  private static final String ROUTINE = "routine";
  private static final String URGENT = "urgent";

  /**
   * Animals in groups of 3 cats, 10 dogs, 14 birds and 27 fish. Birds have a weight for only 9 of
   * their 14. Visits: 6 for the cats, 10 for the dogs, 5 for the birds, none for the fish.
   */
  private static void createRolesSchema() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME_ROLES);
    Schema schema = database.createSchema(SCHEMA_NAME_ROLES);
    schema.create(table(DIAGNOSES).setTableType(TableType.ONTOLOGIES));
    schema
        .getTable(DIAGNOSES)
        .insert(
            row(NAME, FLU, "label", "Influenza", "order", 2),
            row(NAME, RABIES, "label", "Rabies virus", "order", 1));
    schema.create(
        table(
            ANIMALS,
            column("id").setPkey(),
            column(KIND).setType(ENUM).setAllowedValues(BIRD, CAT, DOG, FISH),
            column("weight").setType(INT),
            column(AGE).setType(INT).setCubeBins("5,10"),
            column(HERD_COUNT).setType(ENUM).setAllowedValues("small", "large"),
            column(DIAGNOSIS).setType(ONTOLOGY).setRefTable(DIAGNOSES),
            column("seen").setType(DATETIME),
            column("born").setType(DATE).setCubeBins("2000-06-01,2010-01-01"),
            column(NAME),
            column("nickname")),
        table(
            ROUNDS,
            column("id").setPkey(),
            column("animals").setType(REF_ARRAY).setRefTable(ANIMALS).setRefLabel("${name}")),
        table(
            VISITS,
            column("id").setPkey(),
            column("animal").setType(REF).setRefTable(ANIMALS).setRefLabel("${name}"),
            column("reason"),
            column(URGENCY).setType(ENUM).setAllowedValues(ROUTINE, URGENT)));
    schema
        .getTable(ANIMALS)
        .getMetadata()
        .add(column("visits").setType(REFBACK).setRefTable(VISITS).setRefBack("animal"));
    List<org.molgenis.emx2.Row> animals = new ArrayList<>();
    List<org.molgenis.emx2.Row> visits = new ArrayList<>();
    addAnimals(animals, visits, CAT, 3, 1, 2, 3);
    addAnimals(animals, visits, DOG, 10, 3, 1, 10);
    addAnimals(animals, visits, BIRD, 14, 2, 1, 5);
    addAnimals(animals, visits, FISH, 27, 2, 0, 0);
    schema.getTable(ANIMALS).insert(animals);
    schema.getTable(VISITS).insert(visits);
    schema
        .getTable(ROUNDS)
        .insert(row("id", "r1", "animals", "cat0,cat1"), row("id", "r2", "animals", "dog0"));
    schema.createRole(ROUNDS_READER);
    schema.grant(ROUNDS_READER, new TablePermission(ROUNDS).select(true));
    schema.createRole(VISITS_READER);
    schema.grant(VISITS_READER, new TablePermission(VISITS).select(true));
    schema.createRole(ANIMALS_READER);
    schema.grant(ANIMALS_READER, new TablePermission(ANIMALS).select(true));
    schema.addMember(new Username(USER_EXISTS), "Exists");
    schema.addMember(new Username(USER_RANGE), "Range");
    schema.addMember(new Username(USER_AGGREGATOR), "Aggregator");
    schema.addMember(new Username(USER_COUNT), "Count");
    schema.addMember(new Username(USER_VIEWER), "Viewer");
    schema.addMember(new Username(USER_AGGREGATOR_VISITS), "Aggregator");
    schema.addMember(new Username(USER_AGGREGATOR_VISITS), VISITS_READER);
    schema.addMember(new Username(USER_AGGREGATOR_ANIMALS), "Aggregator");
    schema.addMember(new Username(USER_AGGREGATOR_ANIMALS), ANIMALS_READER);
    schema.addMember(new Username(USER_COUNT_VISITS), "Count");
    schema.addMember(new Username(USER_COUNT_VISITS), VISITS_READER);
    schema.addMember(new Username(USER_EXISTS_ANIMALS), "Exists");
    schema.addMember(new Username(USER_EXISTS_ANIMALS), ANIMALS_READER);
    schema.addMember(new Username(USER_ANIMALS_ONLY), ANIMALS_READER);
    createKeysSchema();
    schema.addMember(new Username(USER_AGGREGATOR_ROUNDS), "Aggregator");
    schema.addMember(new Username(USER_AGGREGATOR_ROUNDS), ROUNDS_READER);
  }

  private static void createKeysSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_KEYS);
    Schema schema = database.createSchema(SCHEMA_NAME_KEYS);
    schema.create(
        table("Chips", column("code").setType(INT).setPkey()),
        table("Things", column("id").setPkey(), column("chip").setType(REF).setRefTable("Chips")),
        table("Owners", column("owner id").setPkey(), column("full name")),
        table(
            "Pets",
            column("id").setPkey(),
            column("owner").setType(REF).setRefTable("Owners").setRefLabel("${fullName}")));
    schema.getTable("Chips").insert(row("code", 1), row("code", 2));
    schema
        .getTable("Things")
        .insert(row("id", "t1", "chip", 1), row("id", "t2", "chip", 2), row("id", "t3", "chip", 1));
    schema.getTable("Owners").insert(row("owner id", "o1", "full name", "Ann"));
    schema.getTable("Pets").insert(row("id", "p1", "owner", "o1"));
    schema.createRole(KEYS_READER);
    schema.grant(KEYS_READER, new TablePermission("Things").select(true));
    schema.grant(KEYS_READER, new TablePermission("Pets").select(true));
    schema.addMember(new Username(USER_KEYS), "Aggregator");
    schema.addMember(new Username(USER_KEYS), KEYS_READER);
  }

  private static void addAnimals(
      List<org.molgenis.emx2.Row> animals,
      List<org.molgenis.emx2.Row> visits,
      String kind,
      int size,
      int weight,
      int visitsPerAnimal,
      int animalsWithVisits) {
    for (int i = 0; i < size; i++) {
      String id = kind + i;
      org.molgenis.emx2.Row animal =
          row(
              "id",
              id,
              KIND,
              kind,
              AGE,
              i,
              HERD_COUNT,
              i % 2 == 0 ? "small" : "large",
              DIAGNOSIS,
              i == 0 ? RABIES : FLU,
              "seen",
              BIRD.equals(kind) ? "2002-03-05T10:00:00" : "2001-01-01T00:00:00",
              "born",
              "2005-03-03",
              NAME,
              "name-" + id,
              "nickname",
              "nick-" + id);
      if (!BIRD.equals(kind) || i < 9) {
        animal.set("weight", weight);
      }
      animals.add(animal);
      for (int v = 0; i < animalsWithVisits && v < visitsPerAnimal; v++) {
        visits.add(
            row(
                "id",
                id + "-v" + v,
                "animal",
                id,
                "reason",
                "reason-" + id,
                URGENCY,
                v == 0 ? ROUTINE : URGENT));
      }
    }
  }

  @FunctionalInterface
  private interface AsUser {
    void run(GraphqlExecutor graphql) throws IOException;
  }

  private static void asUser(String user, AsUser body) throws IOException {
    try {
      database.setActiveUser(new Username(user));
      body.run(new GraphqlExecutor(database.getSchema(SCHEMA_NAME_ROLES)));
    } finally {
      database.becomeAdmin();
    }
  }

  private static Map<String, JsonNode> byKind(JsonNode groups) {
    Map<String, JsonNode> result = new LinkedHashMap<>();
    groups.forEach(group -> result.put(group.get(KIND).asText(), group));
    return result;
  }

  private static String linkTypeName(GraphqlExecutor graphql, String typeName, String field)
      throws IOException {
    JsonNode fields =
        execute(graphql, "{__type(name:\"" + typeName + "\"){fields{name type{name}}}}")
            .at("/__type/fields");
    return fieldType(fields, field);
  }

  private static List<String> argumentNames(GraphqlExecutor graphql, String field)
      throws IOException {
    List<String> result = new ArrayList<>();
    for (JsonNode candidate :
        execute(graphql, "{__schema{queryType{fields{name args{name}}}}}")
            .at("/__schema/queryType/fields")) {
      if (field.equals(candidate.get(NAME).asText())) {
        candidate.get("args").forEach(arg -> result.add(arg.get(NAME).asText()));
      }
    }
    return result;
  }

  private static void assertRootFields(GraphqlExecutor graphql, String... present)
      throws IOException {
    List<String> fields = fieldNames(graphql, ANIMALS_CUBE);
    for (String measure : List.of(EXISTS, RANGE, COUNT, SUM, AVG)) {
      assertEquals(
          List.of(present).contains(measure), fields.contains(measure), measure + " in " + fields);
    }
    assertTrue(fields.contains(KIND));
  }

  private static void assertRange(JsonNode group, int from, int to) {
    assertEquals(from, group.at("/_range/from").asInt());
    assertEquals(to, group.at("/_range/to").asInt());
  }

  @Test
  void existsRole_getsOnlyExistsAndTheEnumDimension() throws IOException {
    asUser(
        USER_EXISTS,
        graphql -> {
          assertRootFields(graphql, EXISTS);
          Map<String, JsonNode> groups =
              byKind(execute(graphql, "{Animals_cube{kind _exists}}").get(ANIMALS_CUBE));
          assertEquals(List.of(BIRD, DOG, FISH), List.copyOf(groups.keySet()));
          groups.values().forEach(group -> assertTrue(group.get(EXISTS).asBoolean()));
          assertEquals(
              List.of("_exists", "animal", URGENCY),
              fieldNames(graphql, linkTypeName(graphql, ANIMALS_CUBE, "visits")).stream()
                  .sorted()
                  .toList());
          assertFalse(argumentNames(graphql, ANIMALS_CUBE).contains(SEARCH_ARGUMENT));
        });
  }

  @Test
  void existsRole_aNodeExistsIsNullUnderTenNodeRows() throws IOException {
    asUser(
        USER_EXISTS,
        graphql -> {
          Map<String, JsonNode> groups =
              byKind(execute(graphql, "{Animals_cube{kind visits{_exists}}}").get(ANIMALS_CUBE));
          assertTrue(groups.get(DOG).path("visits").path(EXISTS).asBoolean());
          for (String kind : List.of(BIRD, FISH)) {
            JsonNode exists = groups.get(kind).path("visits").path(EXISTS);
            assertTrue(exists.isMissingNode() || exists.isNull(), kind);
          }
        });
  }

  @Test
  void rangeRole_getsRangesInStepsOfTenAndLeavesOutGroupsUnderTen() throws IOException {
    asUser(
        USER_RANGE,
        graphql -> {
          assertRootFields(graphql, EXISTS, RANGE);
          Map<String, JsonNode> groups =
              byKind(
                  execute(graphql, "{Animals_cube{kind _exists _range{from to}}}")
                      .get(ANIMALS_CUBE));
          assertEquals(List.of(BIRD, DOG, FISH), List.copyOf(groups.keySet()));
          assertRange(groups.get(DOG), 10, 19);
          assertRange(groups.get(BIRD), 10, 19);
          assertRange(groups.get(FISH), 20, 29);
          assertThrows(
              MolgenisException.class, () -> execute(graphql, "{Animals_cube{kind _count}}"));
        });
  }

  @Test
  void aggregatorRole_getsCountSumAndAverageNullUnderTenAndLeavesOutGroupsUnderTenRoots()
      throws IOException {
    asUser(
        USER_AGGREGATOR,
        graphql -> {
          assertRootFields(graphql, EXISTS, RANGE, COUNT, SUM, AVG);
          assertFalse(argumentNames(graphql, ANIMALS_CUBE).contains(SEARCH_ARGUMENT));

          Map<String, JsonNode> counted =
              byKind(execute(graphql, "{Animals_cube{kind _count}}").get(ANIMALS_CUBE));
          assertEquals(List.of(BIRD, DOG, FISH), List.copyOf(counted.keySet()));
          assertEquals(14, counted.get(BIRD).get(COUNT).asInt());
          assertEquals(10, counted.get(DOG).get(COUNT).asInt());
          assertEquals(27, counted.get(FISH).get(COUNT).asInt());

          Map<String, JsonNode> all =
              byKind(
                  execute(graphql, "{Animals_cube{kind _count _range{from to}}}")
                      .get(ANIMALS_CUBE));
          assertEquals(List.of(BIRD, DOG, FISH), List.copyOf(all.keySet()));
          assertRange(all.get(BIRD), 10, 19);

          Map<String, JsonNode> sums =
              byKind(
                  execute(graphql, "{Animals_cube{kind _sum{weight} _avg{weight}}}")
                      .get(ANIMALS_CUBE));
          assertEquals(List.of(BIRD, DOG, FISH), List.copyOf(sums.keySet()));
          assertTrue(isNothing(sums.get(BIRD).at("/_sum/weight")));
          assertEquals(30, sums.get(DOG).at("/_sum/weight").asInt());
          assertEquals(3.0, sums.get(DOG).at("/_avg/weight").asDouble());
          assertEquals(54, sums.get(FISH).at("/_sum/weight").asInt());
          assertEquals(2.0, sums.get(FISH).at("/_avg/weight").asDouble());

          Map<String, JsonNode> birds =
              byKind(
                  execute(graphql, "{Animals_cube{kind _count _sum{weight}}}").get(ANIMALS_CUBE));
          assertEquals(14, birds.get(BIRD).get(COUNT).asInt());
          assertTrue(isNothing(birds.get(BIRD).at("/_sum/weight")));

          JsonNode paged =
              execute(graphql, "{Animals_cube(limit:2,offset:1){kind _count}}").get(ANIMALS_CUBE);
          assertEquals(2, paged.size());
          assertEquals(DOG, paged.get(0).get(KIND).asText());
          assertEquals(FISH, paged.get(1).get(KIND).asText());

          assertEquals(
              0,
              execute(graphql, "{Animals_cube(filter:{kind:{equals:\"cat\"}}){_count}}")
                  .get(ANIMALS_CUBE)
                  .size());
          assertEquals(
              0,
              execute(
                      graphql,
                      "{Animals_cube(filter:{kind:{equals:\"cat\"}}){_count _range{from to}}}")
                  .get(ANIMALS_CUBE)
                  .size());
          assertThrows(
              MolgenisException.class,
              () -> execute(graphql, "{Animals_cube(orderby:[{_count:DESC}]){kind _count}}"));
        });
  }

  @Test
  void countAndViewerRoles_getExactNumbersForEveryGroup() throws IOException {
    for (String user : List.of(USER_COUNT, USER_VIEWER)) {
      asUser(
          user,
          graphql -> {
            assertRootFields(graphql, EXISTS, RANGE, COUNT, SUM, AVG);
            Map<String, JsonNode> groups =
                byKind(
                    execute(
                            graphql,
                            "{Animals_cube(orderby:[{_count:DESC}]){kind _count _sum{weight}"
                                + " _avg{weight}}}")
                        .get(ANIMALS_CUBE));
            assertEquals(List.of(FISH, BIRD, DOG, CAT), List.copyOf(groups.keySet()));
            assertEquals(3, groups.get(CAT).get(COUNT).asInt());
            assertEquals(3, groups.get(CAT).at("/_sum/weight").asInt());
            assertEquals(10, groups.get(DOG).get(COUNT).asInt());
            assertEquals(14, groups.get(BIRD).get(COUNT).asInt());
            assertEquals(18, groups.get(BIRD).at("/_sum/weight").asInt());
            assertEquals(2.0, groups.get(BIRD).at("/_avg/weight").asDouble());
            assertEquals(27, groups.get(FISH).get(COUNT).asInt());
            assertEquals(54, groups.get(FISH).at("/_sum/weight").asInt());
          });
    }
  }

  @Test
  void searchAndLabels_needViewer() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          assertFalse(argumentNames(graphql, ANIMALS_CUBE).contains(SEARCH_ARGUMENT));
          List<String> visits = fieldNames(graphql, linkTypeName(graphql, ANIMALS_CUBE, "visits"));
          assertFalse(visits.contains("reason"));
          assertTrue(visits.contains(URGENCY));
        });
    asUser(
        USER_VIEWER,
        graphql -> {
          assertTrue(argumentNames(graphql, ANIMALS_CUBE).contains(SEARCH_ARGUMENT));
          assertTrue(fieldNames(graphql, "Visits_cube").contains("reason"));
          assertEquals(
              1,
              execute(graphql, "{Animals_cube(search:\"name-cat1\"){_count}}")
                  .get(ANIMALS_CUBE)
                  .size());
        });
  }

  @Test
  void aTableBelowTheRoot_setsTheLevelOfTheWholeCube() throws IOException {
    asUser(
        USER_AGGREGATOR_VISITS,
        graphql -> {
          Map<String, JsonNode> groups =
              byKind(
                  execute(graphql, "{Animals_cube{kind _count visits{_count}}}").get(ANIMALS_CUBE));
          assertEquals(List.of(BIRD, DOG, FISH), List.copyOf(groups.keySet()));
          assertEquals(14, groups.get(BIRD).get(COUNT).asInt());
          assertTrue(isNothing(groups.get(BIRD).at("/visits/_count")));
          assertEquals(10, groups.get(DOG).at("/visits/_count").asInt());
          assertTrue(isNothing(groups.get(FISH).at("/visits/_count")));
        });
    asUser(
        USER_AGGREGATOR_ANIMALS,
        graphql -> {
          Map<String, JsonNode> groups =
              byKind(
                  execute(graphql, "{Animals_cube{kind _count visits{_count}}}").get(ANIMALS_CUBE));
          assertEquals(List.of(BIRD, DOG, FISH), List.copyOf(groups.keySet()));
          assertEquals(10, groups.get(DOG).at("/visits/_count").asInt());
          assertTrue(isNothing(groups.get(BIRD).at("/visits/_count")));
          assertTrue(isNothing(groups.get(FISH).at("/visits/_count")));
        });
  }

  @Test
  void countRole_groupsRootsByAValueOfAPlainRefNodeWithExactCounts() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          JsonNode groups =
              execute(graphql, "{Animals_cube{_count visits{urgency _count}}}").get(ANIMALS_CUBE);
          assertEquals(3, groups.size());
          assertEquals(ROUTINE, groups.at("/0/visits/urgency").asText());
          assertEquals(18, groups.at("/0/_count").asInt());
          assertEquals(18, groups.at("/0/visits/_count").asInt());
          assertEquals(URGENT, groups.at("/1/visits/urgency").asText());
          assertEquals(3, groups.at("/1/_count").asInt());
          assertEquals(3, groups.at("/1/visits/_count").asInt());
          assertEquals(36, groups.at("/2/_count").asInt());
          assertTrue(isNothing(groups.at("/2/visits")));
        });
  }

  @Test
  void aggregatorRole_groupsByAValueOfAPlainRefNodeAndMasksTheCounts() throws IOException {
    asUser(
        USER_AGGREGATOR,
        graphql -> {
          JsonNode counted =
              execute(graphql, "{Animals_cube{_count visits{urgency _count}}}").get(ANIMALS_CUBE);
          assertEquals(2, counted.size());
          assertEquals(ROUTINE, counted.at("/0/visits/urgency").asText());
          assertEquals(18, counted.at("/0/_count").asInt());
          assertEquals(18, counted.at("/0/visits/_count").asInt());
          assertEquals(36, counted.at("/1/_count").asInt());

          JsonNode ranged =
              execute(graphql, "{Animals_cube{_count _range{from to} visits{urgency _count}}}")
                  .get(ANIMALS_CUBE);
          assertEquals(2, ranged.size());
          assertEquals(ROUTINE, ranged.at("/0/visits/urgency").asText());
          assertEquals(10, ranged.at("/0/_range/from").asInt());
          assertEquals(19, ranged.at("/0/_range/to").asInt());
        });
  }

  @Test
  void belowViewer_aNodeOffersNoLabelAndNoRowIdentity() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          List<String> visits = fieldNames(graphql, "Visits_cube");
          assertFalse(visits.contains("id"));
          assertFalse(visits.contains("reason"));
          List<String> animals =
              fieldNames(graphql, linkTypeName(graphql, "Visits_cube", "animal"));
          assertTrue(animals.contains(KIND));
          assertFalse(animals.contains("id"));
          assertFalse(animals.contains(NAME));
          assertThrows(
              MolgenisException.class,
              () -> execute(graphql, "{Animals_cube{_count visits{reason}}}"));
          assertThrows(
              MolgenisException.class,
              () -> execute(graphql, "{Visits_cube{_count animal{name}}}"));
        });
  }

  @Test
  void aRefToATableBelowViewer_offersNoKeyAndNoLabel() throws IOException {
    asUser(
        USER_COUNT_VISITS,
        graphql -> {
          List<String> animal =
              dimensionFields(graphql, linkTypeName(graphql, "Visits_cube", "animal"));
          assertTrue(animal.contains(KIND));
          assertFalse(animal.contains("id"));
          assertFalse(animal.contains(NAME));
          assertRefused(
              graphql,
              "{Visits_cube{_count animal{id name}}}",
              "{Visits_cube{_count animal{nickname}}}",
              "{Visits_cube{animal{id kind}}}");
          assertEquals(
              3, execute(graphql, "{Visits_cube{_count animal{kind}}}").get("Visits_cube").size());
        });
  }

  private static void assertRefused(GraphqlExecutor graphql, String... queries) {
    for (String query : queries) {
      assertThrows(MolgenisException.class, () -> execute(graphql, query), query);
    }
  }

  private static void assertFilterRefused(GraphqlExecutor graphql, String... queries) {
    for (String query : queries) {
      MolgenisException thrown =
          assertThrows(MolgenisException.class, () -> execute(graphql, query), query);
      assertTrue(thrown.getMessage().contains("needs Viewer permission"), thrown.getMessage());
    }
  }

  @Test
  void searchInAFilter_needsViewerOnTheTableOfTheFilter() throws IOException {
    for (String user : List.of(USER_EXISTS, USER_RANGE, USER_AGGREGATOR, USER_COUNT)) {
      asUser(
          user,
          graphql ->
              assertFilterRefused(
                  graphql,
                  "{Animals_cube(filter:{_search:\"name-cat1\"}){_exists}}",
                  "{Animals_cube{kind visits(filter:{_search:\"reason-cat1\"}){_exists}}}"));
    }
    asUser(
        USER_VIEWER,
        graphql -> {
          assertEquals(
              1,
              execute(graphql, "{Animals_cube(filter:{_search:\"name-cat1\"}){_count}}")
                  .get(ANIMALS_CUBE)
                  .size());
          assertFalse(
              isNothing(
                  execute(
                          graphql,
                          "{Animals_cube{visits(filter:{_search:\"reason-cat1\"}){_count}}}")
                      .at("/Animals_cube/0/visits/_count")));
        });
  }

  @Test
  void aRefbackFromAViewerTableToATableBelowViewer_offersNoKeyAndNoLabel() throws IOException {
    asUser(
        USER_AGGREGATOR_ANIMALS,
        graphql -> {
          String visitsType = linkTypeName(graphql, ANIMALS_CUBE, "visits");
          List<String> fields = fieldNames(graphql, visitsType);
          assertFalse(fields.contains("id"));
          assertFalse(fields.contains("reason"));
          assertTrue(fields.contains(URGENCY));
          assertRefused(
              graphql,
              "{Animals_cube{visits{id _exists}}}",
              "{Animals_cube{visits{animal{name}}}}");
          assertEquals(
              2,
              execute(graphql, "{Animals_cube{_count visits{urgency _count}}}")
                  .get(ANIMALS_CUBE)
                  .size());
        });
  }

  @Test
  void aRefArrayToATableBelowViewer_offersNoKeyAndNoLabel() throws IOException {
    asUser(
        USER_AGGREGATOR_ROUNDS,
        graphql -> {
          List<String> animals =
              dimensionFields(graphql, linkTypeName(graphql, "Rounds_cube", "animals"));
          assertFalse(animals.contains("id"));
          assertFalse(animals.contains(NAME));
          assertRefused(
              graphql,
              "{Rounds_cube{animals{id name}}}",
              "{Rounds_cube{animals{id kind}}}",
              "{Rounds_cube{animals{id diagnosis{name}}}}");
        });
  }

  @Test
  void sumAndAverageOfABinnedColumn_needViewerAtEveryLevel() throws IOException {
    for (String user : List.of(USER_AGGREGATOR, USER_COUNT)) {
      asUser(
          user,
          graphql -> {
            JsonNode sumType =
                execute(graphql, "{__type(name:\"Animals_cubeSum\"){fields{name}}}")
                    .at("/__type/fields");
            assertTrue(containsField(sumType, "weight"));
            assertFalse(containsField(sumType, AGE));
            assertRefused(
                graphql,
                "{Animals_cube{_count _sum{age}}}",
                "{Animals_cube{_count _avg{age}}}",
                "{Animals_cube{_count _sum{weight age}}}");
            assertEquals(
                1, execute(graphql, "{Animals_cube{_sum{weight}}}").get(ANIMALS_CUBE).size());
          });
    }
    asUser(
        USER_VIEWER,
        graphql ->
            assertEquals(
                490,
                execute(graphql, "{Animals_cube{_sum{age}}}")
                    .at("/Animals_cube/0/_sum/age")
                    .asInt()));
  }

  @Test
  void belowViewer_filtersAcceptOnlyWhatMayBeADimension() throws IOException {
    for (String user : List.of(USER_EXISTS, USER_RANGE, USER_AGGREGATOR, USER_COUNT)) {
      asUser(
          user,
          graphql ->
              assertFilterRefused(
                  graphql,
                  "{Animals_cube(filter:{id:{equals:\"fish5\"}}){_exists}}",
                  "{Animals_cube(filter:{id:{not_equals:\"cat0\"}}){_exists}}",
                  "{Animals_cube(filter:{nickname:{equals:\"nick-cat2\"}}){kind}}",
                  "{Animals_cube(filter:{name:{like:\"cat\"}}){kind}}",
                  "{Animals_cube(filter:{weight:{equals:105}}){kind}}",
                  "{Animals_cube(filter:{age:{equals:5}}){kind}}",
                  "{Animals_cube(filter:{_or:[{kind:{equals:\"cat\"}},{id:{equals:\"x\"}}]}){kind}}",
                  "{Animals_cube{kind visits(filter:{reason:{like:\"reason-cat1\"}}){_exists}}}",
                  "{Animals_cube{kind visits(filter:{id:{equals:\"cat1-v0\"}}){_exists}}}"));
    }
    asUser(
        USER_VIEWER,
        graphql -> {
          assertEquals(
              1,
              execute(graphql, "{Animals_cube(filter:{id:{equals:\"fish5\"}}){_count}}")
                  .at("/Animals_cube/0/_count")
                  .asInt());
          assertEquals(
              1,
              execute(
                      graphql,
                      "{Animals_cube(filter:{age:{equals:5}, kind:{equals:\"fish\"}}){_count}}")
                  .at("/Animals_cube/0/_count")
                  .asInt());
        });
  }

  @Test
  void aFilterAtANode_mayNameOnlyWhatTheSelectionAtThatNodeMayName() throws IOException {
    asUser(
        USER_COUNT_VISITS,
        graphql -> {
          assertRefused(
              graphql,
              "{Visits_cube(filter:{animal:{kind:{equals:\"cat\"}}}){animal{id} _count}}",
              "{Visits_cube(filter:{animal:{diagnosis:{name:{equals:\"rabies\"}}}}){animal{id}}}",
              "{Visits_cube{animal(filter:{kind:{equals:\"cat\"}}){id} _count}}");
          assertEquals(
              6,
              execute(graphql, "{Visits_cube(filter:{animal:{kind:{equals:\"cat\"}}}){_count}}")
                  .at("/Visits_cube/0/_count")
                  .asInt());
          assertFilterRefused(
              graphql, "{Visits_cube(filter:{animal:{id:{equals:\"cat1\"}}}){_count}}");
          assertEquals(
              2,
              execute(graphql, "{Visits_cube(filter:{reason:{like:\"reason-cat1\"}}){_count}}")
                  .at("/Visits_cube/0/_count")
                  .asInt());
        });
    asUser(
        USER_AGGREGATOR_ROUNDS,
        graphql ->
            assertRefused(
                graphql,
                "{Rounds_cube{animals(filter:{diagnosis:{name:{equals:\"rabies\"}}}){id} _exists}}",
                "{Rounds_cube(filter:{animals:{kind:{equals:\"cat\"}}}){animals{id}}}"));
  }

  @Test
  void aViewerTableBelowALowerTable_takesValueFiltersOnly() throws IOException {
    for (String user : List.of(USER_AGGREGATOR_VISITS, USER_COUNT_VISITS)) {
      asUser(
          user,
          graphql -> {
            assertFilterRefused(
                graphql,
                "{Animals_cube(filter:{visits:{id:{equals:\"cat1-v0\"}}}){kind _exists}}",
                "{Animals_cube{kind visits(filter:{id:{equals:\"cat1-v0\"}}){_exists}}}",
                "{Animals_cube{kind visits(filter:{_search:\"cat1-v0\"}){_exists}}}",
                "{Animals_cube(filter:{visits:{reason:{like:\"cat1\"}}}){kind _exists}}");
            if (USER_COUNT_VISITS.equals(user)) {
              assertFalse(
                  execute(
                          graphql,
                          "{Animals_cube(filter:{visits:{urgency:{equals:\"urgent\"}}}){_exists}}")
                      .get(ANIMALS_CUBE)
                      .isEmpty());
            }
          });
    }
  }

  @Test
  void belowViewer_aDatetimeBoundaryMustEqualABinStartExactly() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          assertEquals(54, seenFrom(graphql, "2001-01-01T00:00:00"));
          assertEquals(54, seenFrom(graphql, "2001-01-01"));
          assertRefused(
              graphql,
              seenQuery("2001-01-01T00:00:00.5"),
              seenQuery("2001-01-01T00:00:00+05:00"),
              seenQuery("2001-01-01T01:00:00"));
        });
  }

  private static String seenQuery(String from) {
    return "{Animals_cube(filter:{seen:{between:[\"" + from + "\",null]}}){_count}}";
  }

  private static int seenFrom(GraphqlExecutor graphql, String from) throws IOException {
    return execute(graphql, seenQuery(from)).at("/Animals_cube/0/_count").asInt();
  }

  @Test
  void belowViewer_aDeclaredDateBoundaryIsAllowedWhateverTheDay() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          assertEquals(
              54,
              execute(
                      graphql,
                      "{Animals_cube(filter:{born:{between:[\"2000-06-01\",\"2010-01-01\"]}}){_count}}")
                  .at("/Animals_cube/0/_count")
                  .asInt());
          assertRefused(
              graphql, "{Animals_cube(filter:{born:{between:[\"2000-06-02\",null]}}){_count}}");
        });
  }

  @Test
  void belowViewer_isNullOnAListIsAFilterBecauseTheNullGroupShowsIt() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          JsonNode with =
              execute(graphql, "{Animals_cube(filter:{visits:{_is_null:false}}){kind _count}}")
                  .get(ANIMALS_CUBE);
          assertEquals(3, with.size());
          JsonNode without =
              execute(graphql, "{Animals_cube(filter:{visits:{_is_null:true}}){kind _count}}")
                  .get(ANIMALS_CUBE);
          assertEquals(2, without.size());
        });
  }

  @Test
  void countRole_stillFiltersOnAnOntologyAnEnumAndABinnedRangeAndGroupsByAValueOfAPlainRefNode()
      throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          JsonNode groups =
              execute(
                      graphql,
                      "{Animals_cube(filter:{kind:{equals:\"cat\"}, diagnosis:{_match_any_including_children:[\"flu\"]}}){_count visits{urgency _count}}}")
                  .get(ANIMALS_CUBE);
          assertEquals(2, groups.size());
          assertEquals(ROUTINE, groups.at("/0/visits/urgency").asText());
          assertEquals(2, groups.at("/0/_count").asInt());
          assertEquals(2, groups.at("/0/visits/_count").asInt());
          assertEquals(URGENT, groups.at("/1/visits/urgency").asText());
          assertEquals(2, groups.at("/1/_count").asInt());
          JsonNode ranged =
              execute(graphql, "{Animals_cube(filter:{age:{between:[5,10]}}){_count kind}}")
                  .get(ANIMALS_CUBE);
          assertEquals(3, ranged.size());
        });
    asUser(
        USER_AGGREGATOR,
        graphql ->
            assertFalse(
                execute(
                        graphql,
                        "{Animals_cube(filter:{kind:{equals:\"dog\"}}){_count visits{urgency _count}}}")
                    .get(ANIMALS_CUBE)
                    .isEmpty()));
  }

  @Test
  void belowViewer_aRangeOnABinnedColumnMustFallOnBinBoundaries() throws IOException {
    for (String user : List.of(USER_AGGREGATOR, USER_COUNT)) {
      asUser(
          user,
          graphql -> {
            assertEquals(
                1,
                execute(graphql, "{Animals_cube(filter:{age:{between:[5,10]}}){_exists}}")
                    .get(ANIMALS_CUBE)
                    .size());
            for (String query :
                List.of(
                    "{Animals_cube(filter:{age:{between:[0,4]}}){kind _exists}}",
                    "{Animals_cube(filter:{age:{between:[5,9]}}){kind _exists}}",
                    "{Animals_cube(filter:{age:{between:[5,5]}}){kind _exists}}",
                    "{Animals_cube(filter:{age:{equals:5}}){kind _exists}}")) {
              assertThrows(MolgenisException.class, () -> execute(graphql, query), query);
            }
            MolgenisException misaligned =
                assertThrows(
                    MolgenisException.class,
                    () ->
                        execute(
                            graphql, "{Animals_cube(filter:{age:{between:[0,4]}}){kind _exists}}"));
            assertTrue(misaligned.getMessage().contains("bin boundary"), misaligned.getMessage());
            assertTrue(misaligned.getMessage().contains("5, 10"), misaligned.getMessage());
          });
    }
    asUser(
        USER_VIEWER,
        graphql ->
            assertEquals(
                1,
                execute(
                        graphql,
                        "{Animals_cube(filter:{age:{between:[2,2]}, kind:{equals:\"cat\"}}){_count}}")
                    .at("/Animals_cube/0/_count")
                    .asInt()));
  }

  @Test
  void belowViewer_aRangeOnABinnedColumnIsHalfOpen_andViewerKeepsItInclusive() throws IOException {
    for (String user : List.of(USER_COUNT)) {
      asUser(
          user,
          graphql -> {
            int first = fishInRange(graphql, "between", 5, 10);
            int second = fishInRange(graphql, "between", 10, null);
            assertEquals(5, first);
            assertEquals(17, second);
            assertEquals(first + second, fishInRange(graphql, "between", 5, null));
            assertEquals(22, fishInRange(graphql, "not_between", 5, 10));
            MolgenisException misaligned =
                assertThrows(MolgenisException.class, () -> fishInRange(graphql, "between", 5, 9));
            assertTrue(misaligned.getMessage().contains("half-open"), misaligned.getMessage());
          });
    }
    asUser(
        USER_VIEWER,
        graphql -> {
          assertEquals(6, fishInRange(graphql, "between", 5, 10));
          assertEquals(21, fishInRange(graphql, "not_between", 5, 10));
        });
  }

  private static int fishInRange(GraphqlExecutor graphql, String operator, int from, Integer to)
      throws IOException {
    return execute(
            graphql,
            "{Animals_cube(filter:{kind:{equals:\"fish\"}, age:{"
                + operator
                + ":["
                + from
                + ","
                + to
                + "]}}){_count}}")
        .at("/Animals_cube/0/_count")
        .asInt();
  }

  @Test
  void aKeyOfATableBelowViewer_isNeverOffered() throws IOException {
    try {
      database.setActiveUser(new Username(USER_KEYS));
      GraphqlExecutor graphql = new GraphqlExecutor(database.getSchema(SCHEMA_NAME_KEYS));
      assertEquals(
          List.of(), dimensionFields(graphql, linkTypeName(graphql, "Things_cube", "chip")));
      assertEquals(
          List.of(), dimensionFields(graphql, linkTypeName(graphql, "Pets_cube", "owner")));
      assertRefused(graphql, "{Things_cube{chip{code}}}", "{Pets_cube{owner{ownerId fullName}}}");
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void aLeafOperatorOnALink_isCheckedAgainstTheGrantOfTheLinkAtEveryNode() throws IOException {
    asUser(
        USER_ANIMALS_ONLY,
        graphql -> {
          for (String query :
              List.of(
                  "{Animals_cube(filter:{visits:{_is_null:false}}){kind _count}}",
                  "{Animals_cube(filter:{id:{equals:\"cat0\"}, visits:{_match_all:[\"cat0-v0\"]}}){_count}}")) {
            MolgenisException thrown =
                assertThrows(MolgenisException.class, () -> execute(graphql, query), query);
            assertTrue(
                thrown.getMessage().contains("needs Viewer permission")
                    || thrown.getMessage().contains("leads to table Visits"),
                thrown.getMessage());
          }
        });
    asUser(
        USER_COUNT,
        graphql ->
            assertEquals(
                3,
                execute(graphql, "{Animals_cube(filter:{visits:{_is_null:false}}){kind _count}}")
                    .get(ANIMALS_CUBE)
                    .size()));
  }

  @Test
  void aTableBelowViewer_setsTheLevelOfTheWholeCube() throws IOException {
    asUser(
        USER_EXISTS_ANIMALS,
        graphql -> {
          assertRefused(
              graphql,
              "{Animals_cube{kind _count visits{urgency}}}",
              "{Animals_cube(filter:{id:{equals:\"bird0\"}}){_count visits{urgency}}}");
          assertRefused(
              graphql, "{Animals_cube(filter:{id:{equals:\"bird0\"}}){_exists visits{urgency}}}");
        });
    asUser(
        USER_AGGREGATOR_ANIMALS,
        graphql -> {
          JsonNode groups =
              execute(graphql, "{Animals_cube{_count visits{urgency}}}").get(ANIMALS_CUBE);
          assertEquals(2, groups.size());
          assertEquals(ROUTINE, groups.at("/0/visits/urgency").asText());
          assertEquals(18, groups.at("/0/_count").asInt());
          assertEquals(36, groups.at("/1/_count").asInt());
          assertRefused(
              graphql, "{Animals_cube(filter:{id:{equals:\"bird0\"}}){_count visits{urgency}}}");
        });
  }

  @Test
  void belowViewer_isNullOnABinnedColumnIsAFilterBecauseTheNullBinIsAGroup() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          assertEquals(
              54,
              execute(graphql, "{Animals_cube(filter:{age:{is_null:false}}){_count}}")
                  .at("/Animals_cube/0/_count")
                  .asInt());
          assertNotNull(execute(graphql, "{Animals_cube(filter:{age:{is_null:true}}){_count}}"));
        });
  }

  @Test
  void aDimensionNamedLikeACount_staysOrderableBelowCount() throws IOException {
    asUser(
        USER_AGGREGATOR,
        graphql -> {
          JsonNode descending =
              execute(graphql, "{Animals_cube(orderby:{herd_count:DESC}){herd_count _count}}")
                  .get(ANIMALS_CUBE);
          JsonNode ascending =
              execute(graphql, "{Animals_cube(orderby:{herd_count:ASC}){herd_count _count}}")
                  .get(ANIMALS_CUBE);
          assertEquals(2, descending.size());
          assertEquals(descending.at("/0/herd_count"), ascending.at("/1/herd_count"));
          assertNotEquals(descending.at("/0/herd_count"), descending.at("/1/herd_count"));
          assertRefused(graphql, "{Animals_cube(orderby:{_count:DESC}){herd_count _count}}");
        });
  }

  private static final String SCHEMA_NAME_ONE = SCHEMA_NAME + "_one";
  private static final String SCHEMA_NAME_PETS = SCHEMA_NAME + "_pets";
  private static final String SCHEMA_NAME_OWNERS = SCHEMA_NAME + "_owners";
  private static final String ONE_ANIMALS_ROLE = "OneAnimals";
  private static final String ONE_ANIMALS_CLINICS_ROLE = "OneAnimalsClinics";
  private static final String ONE_THINGS_ROLE = "OneThings";
  private static final String ONE_AGG_ANIMALS = "TestGraphqlCubeOneAggAnimalsUser";
  private static final String ONE_EXISTS_ANIMALS = "TestGraphqlCubeOneExistsAnimalsUser";
  private static final String ONE_AGG_ANIMALS_CLINICS = "TestGraphqlCubeOneAggAnimalsClinicsUser";
  private static final String ONE_VISITS_ROLE = "OneVisits";
  private static final String ONE_AGG_VISITS = "TestGraphqlCubeOneAggVisitsUser";
  private static final String ONE_VISITS_CLINICS_ROLE = "OneVisitsClinics";
  private static final String ONE_VIEWER_VISITS_CLINICS =
      "TestGraphqlCubeOneViewerVisitsClinicsUser";
  private static final String ONE_VISITS_ANIMALS_ROLE = "OneVisitsAnimals";
  private static final String ONE_VISITS_ANIMALS = "TestGraphqlCubeOneVisitsAnimalsUser";
  private static final String ONE_COUNT = "TestGraphqlCubeOneCountUser";
  private static final String ONE_AGG_THINGS = "TestGraphqlCubeOneAggThingsUser";
  private static final String PETS_AGG_OWNERS_EXISTS = "TestGraphqlCubePetsAggOwnersExistsUser";
  private static final String VISITS_FIELD = "visits";
  private static final String THINGS_CUBE = "Things_cube";
  private static final String AGGREGATOR = "Aggregator";

  /**
   * Three cats and twelve dogs, one visit each: cats urgent at clinic c1 (north), dogs routine at
   * c2 (south). Things refer to key-only targets of every key type.
   */
  private static void createOneLevelSchemas() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME_ONE);
    Schema schema = database.createSchema(SCHEMA_NAME_ONE);
    schema.create(
        table("Reasons").setTableType(TableType.ONTOLOGIES),
        table(
            "Clinics",
            column("id").setPkey(),
            column("region").setType(ENUM).setAllowedValues("north", "south")),
        table(
            ANIMALS,
            column("id").setPkey(),
            column(KIND).setType(ENUM).setAllowedValues(CAT, DOG),
            column(NAME)),
        table(
            VISITS,
            column("id").setPkey(),
            column("animal").setType(REF).setRefTable(ANIMALS).setRefLabel("${name}"),
            column("clinic").setType(REF).setRefTable("Clinics"),
            column(URGENCY).setType(ENUM).setAllowedValues(ROUTINE, URGENT),
            column("reason").setType(ONTOLOGY).setRefTable("Reasons")),
        table(
            "Items",
            column("nr").setType(INT).setPkey(),
            column(KIND).setType(ENUM).setAllowedValues("a", "b")),
        table("Days", column("day").setType(DATE).setPkey()),
        table("Sizes", column("size").setType(ENUM).setAllowedValues("small", "large").setPkey()),
        table("Codes", column("code").setType(INT).setPkey().setCubeBins("5,10")),
        table(
            "Beasts",
            column("id").setPkey(),
            column(NAME),
            column(KIND).setType(ENUM).setAllowedValues(CAT, DOG),
            column("born").setType(DATE),
            column(AGE).setType(INT).setCubeBins("5,10"),
            column("neutered").setType(BOOL)),
        table(
            "Things",
            column("id").setPkey(),
            column("day").setType(REF).setRefTable("Days"),
            column("size").setType(REF).setRefTable("Sizes"),
            column("code").setType(REF).setRefTable("Codes"),
            column("beast")
                .setType(REF)
                .setRefTable("Beasts")
                .setRefLabel("${name} ${kind} ${born} ${age} ${neutered}")));
    schema
        .getTable(ANIMALS)
        .getMetadata()
        .add(column(VISITS_FIELD).setType(REFBACK).setRefTable(VISITS).setRefBack("animal"));
    schema.getTable("Reasons").insert(row(NAME, "trauma"), row(NAME, "care"));
    schema
        .getTable("Reasons")
        .insert(
            row(NAME, "bite", "parent", "trauma"),
            row(NAME, "injury", "parent", "trauma"),
            row(NAME, "checkup", "parent", "care"));
    schema
        .getTable("Clinics")
        .insert(row("id", "c1", "region", "north"), row("id", "c2", "region", "south"));
    List<org.molgenis.emx2.Row> animals = new ArrayList<>();
    List<org.molgenis.emx2.Row> visits = new ArrayList<>();
    for (int i = 0; i < 15; i++) {
      boolean cat = i < 3;
      String id = (cat ? CAT : DOG) + i;
      animals.add(row("id", id, KIND, cat ? CAT : DOG, NAME, "name-" + id));
      visits.add(
          row(
              "id",
              id + "-v0",
              "animal",
              id,
              "clinic",
              cat ? "c1" : "c2",
              URGENCY,
              cat ? URGENT : ROUTINE,
              "reason",
              cat ? (i == 0 ? "bite" : "injury") : "checkup"));
    }
    schema.getTable(ANIMALS).insert(animals);
    schema.getTable(VISITS).insert(visits);
    schema
        .getTable("Items")
        .insert(row("nr", 4711, KIND, "a"), row("nr", 12, KIND, "b"), row("nr", 13, KIND, "b"));
    schema.addMember(new Username(ONE_COUNT), "Count");
    schema.getTable("Days").insert(row("day", "2020-01-01"), row("day", "2020-01-02"));
    schema.getTable("Sizes").insert(row("size", "small"), row("size", "large"));
    schema.getTable("Codes").insert(row("code", 1), row("code", 7));
    schema
        .getTable("Beasts")
        .insert(
            row("id", "b1", NAME, "Rex", KIND, CAT, "born", "2019-05-05", AGE, 3, "neutered", true),
            row(
                "id",
                "b2",
                NAME,
                "Tom",
                KIND,
                DOG,
                "born",
                "2018-01-01",
                AGE,
                7,
                "neutered",
                false));
    schema
        .getTable("Things")
        .insert(
            row("id", "t1", "day", "2020-01-01", "size", "small", "code", 1, "beast", "b1"),
            row("id", "t2", "day", "2020-01-02", "size", "large", "code", 7, "beast", "b1"),
            row("id", "t3", "day", "2020-01-01", "size", "small", "code", 1, "beast", "b2"));
    schema.createRole(ONE_ANIMALS_ROLE);
    schema.grant(ONE_ANIMALS_ROLE, new TablePermission(ANIMALS).select(true));
    schema.createRole(ONE_ANIMALS_CLINICS_ROLE);
    schema.grant(ONE_ANIMALS_CLINICS_ROLE, new TablePermission(ANIMALS).select(true));
    schema.grant(ONE_ANIMALS_CLINICS_ROLE, new TablePermission("Clinics").select(true));
    schema.createRole(ONE_VISITS_ROLE);
    schema.grant(ONE_VISITS_ROLE, new TablePermission(VISITS).select(true));
    schema.addMember(new Username(ONE_AGG_VISITS), AGGREGATOR);
    schema.addMember(new Username(ONE_AGG_VISITS), ONE_VISITS_ROLE);
    schema.createRole(ONE_VISITS_CLINICS_ROLE);
    schema.grant(ONE_VISITS_CLINICS_ROLE, new TablePermission(VISITS).select(true));
    schema.grant(ONE_VISITS_CLINICS_ROLE, new TablePermission("Clinics").select(true));
    schema.addMember(new Username(ONE_VIEWER_VISITS_CLINICS), AGGREGATOR);
    schema.addMember(new Username(ONE_VIEWER_VISITS_CLINICS), ONE_VISITS_CLINICS_ROLE);
    schema.createRole(ONE_VISITS_ANIMALS_ROLE);
    schema.grant(ONE_VISITS_ANIMALS_ROLE, new TablePermission(VISITS).select(true));
    schema.grant(ONE_VISITS_ANIMALS_ROLE, new TablePermission(ANIMALS).select(true));
    schema.addMember(new Username(ONE_VISITS_ANIMALS), AGGREGATOR);
    schema.addMember(new Username(ONE_VISITS_ANIMALS), ONE_VISITS_ANIMALS_ROLE);
    schema.createRole(ONE_THINGS_ROLE);
    schema.grant(ONE_THINGS_ROLE, new TablePermission("Things").select(true));
    schema.addMember(new Username(ONE_AGG_ANIMALS), AGGREGATOR);
    schema.addMember(new Username(ONE_AGG_ANIMALS), ONE_ANIMALS_ROLE);
    schema.addMember(new Username(ONE_EXISTS_ANIMALS), "Exists");
    schema.addMember(new Username(ONE_EXISTS_ANIMALS), ONE_ANIMALS_ROLE);
    schema.addMember(new Username(ONE_AGG_ANIMALS_CLINICS), AGGREGATOR);
    schema.addMember(new Username(ONE_AGG_ANIMALS_CLINICS), ONE_ANIMALS_CLINICS_ROLE);
    schema.addMember(new Username(ONE_AGG_THINGS), AGGREGATOR);
    schema.addMember(new Username(ONE_AGG_THINGS), ONE_THINGS_ROLE);
    createPetsAndOwners();
    createOntologyEdgeSchema();
    createInheritanceAcrossSchemas();
  }

  private static void createPetsAndOwners() {
    database.dropSchemaIfExists(SCHEMA_NAME_PETS);
    database.dropSchemaIfExists(SCHEMA_NAME_OWNERS);
    Schema owners = database.createSchema(SCHEMA_NAME_OWNERS);
    owners.create(
        table(
            "Owners",
            column("id").setPkey(),
            column("tier").setType(ENUM).setAllowedValues("gold", "silver")));
    owners
        .getTable("Owners")
        .insert(row("id", "o1", "tier", "gold"), row("id", "o2", "tier", "silver"));
    Schema pets = database.createSchema(SCHEMA_NAME_PETS);
    pets.create(
        table(
            "Pets",
            column("id").setPkey(),
            column(KIND).setType(ENUM).setAllowedValues(CAT, DOG),
            column("owner")
                .setType(REF)
                .setRefSchemaName(SCHEMA_NAME_OWNERS)
                .setRefTable("Owners")));
    List<org.molgenis.emx2.Row> rows = new ArrayList<>();
    for (int i = 0; i < 15; i++) {
      rows.add(row("id", "p" + i, KIND, i < 3 ? CAT : DOG, "owner", i < 3 ? "o2" : "o1"));
    }
    pets.getTable("Pets").insert(rows);
    pets.addMember(new Username(PETS_AGG_OWNERS_EXISTS), AGGREGATOR);
    owners.addMember(new Username(PETS_AGG_OWNERS_EXISTS), "Exists");
  }

  private static void asOneUser(String user, AsUser body) throws IOException {
    asUser(SCHEMA_NAME_ONE, user, body);
  }

  private static void asUser(String schemaName, String user, AsUser body) throws IOException {
    try {
      database.setActiveUser(new Username(user));
      body.run(new GraphqlExecutor(database.getSchema(schemaName)));
    } finally {
      database.becomeAdmin();
    }
  }

  private static void assertRefusedBecauseOf(
      GraphqlExecutor graphql, String table, String level, String... queries) {
    for (String query : queries) {
      MolgenisException thrown =
          assertThrows(MolgenisException.class, () -> execute(graphql, query), query);
      assertTrue(thrown.getMessage().contains("reads table " + table), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("your level is " + level), thrown.getMessage());
    }
  }

  @Test
  void aLinkOnlyNode_countsItsTableForTheLevelOfTheCube() throws IOException {
    asOneUser(
        ONE_AGG_ANIMALS,
        graphql -> {
          JsonNode ontology =
              execute(graphql, "{Animals_cube{_count visits{reason{name}}}}").get(ANIMALS_CUBE);
          assertEquals(1, ontology.size());
          assertEquals("checkup", ontology.at("/0/visits/reason/name").asText());
          assertEquals(12, ontology.at("/0/_count").asInt());
          assertRefusedBecauseOf(
              graphql,
              VISITS,
              "AGGREGATOR",
              "{Animals_cube(orderby:{_count:DESC}){_count visits{reason{name}}}}");
        });
    asOneUser(
        ONE_AGG_ANIMALS_CLINICS,
        graphql -> {
          JsonNode link =
              execute(graphql, "{Animals_cube{_count visits{clinic{region}}}}").get(ANIMALS_CUBE);
          assertEquals(1, link.size());
          assertEquals("south", link.at("/0/visits/clinic/region").asText());
          assertRefusedBecauseOf(
              graphql,
              VISITS,
              "AGGREGATOR",
              "{Animals_cube(orderby:{_count:DESC}){_count visits{clinic{region}}}}");
        });
  }

  @Test
  void aFilterOnTheLowerTable_lowersTheLevelOfTheCube() throws IOException {
    asOneUser(
        ONE_AGG_ANIMALS,
        graphql -> {
          assertEquals(
              0,
              execute(
                      graphql,
                      "{Animals_cube(filter:{visits:{urgency:{equals:\"urgent\"}}}){_count}}")
                  .get(ANIMALS_CUBE)
                  .size());
          assertRefusedBecauseOf(
              graphql,
              VISITS,
              "AGGREGATOR",
              "{Animals_cube(filter:{id:{equals:\"cat0\"}, visits:{urgency:{equals:\"urgent\"}}}){_count}}");
        });
    asOneUser(
        ONE_EXISTS_ANIMALS,
        graphql ->
            assertRefusedBecauseOf(
                graphql,
                VISITS,
                "EXISTS",
                "{Animals_cube(filter:{visits:{urgency:{equals:\"urgent\"}}}){_count}}"));
  }

  @Test
  void aLeafOperatorOnARefback_countsTheTargetTable() throws IOException {
    for (String user : List.of(ONE_AGG_ANIMALS, ONE_EXISTS_ANIMALS)) {
      asOneUser(
          user,
          graphql ->
              assertRefusedBecauseOf(
                  graphql,
                  VISITS,
                  ONE_AGG_ANIMALS.equals(user) ? "AGGREGATOR" : "EXISTS",
                  "{Animals_cube(filter:{visits:{_match_all:[\"cat0-v0\"]}}){_count}}",
                  "{Animals_cube(filter:{id:{equals:\"cat0\"}, visits:{_match_all:[\"cat0-v0\"]}}){_count}}"));
    }
  }

  @Test
  void belowViewer_aKeyIsNeverADimensionWhateverItsType() throws IOException {
    asOneUser(
        ONE_AGG_THINGS,
        graphql -> {
          for (String link : List.of("day", "size", "code")) {
            assertEquals(
                List.of(), dimensionFields(graphql, linkTypeName(graphql, THINGS_CUBE, link)));
          }
          assertEquals(
              List.of("age", "born", "kind", "neutered"),
              dimensionFields(graphql, linkTypeName(graphql, THINGS_CUBE, "beast")).stream()
                  .sorted()
                  .toList());
          assertEquals(
              0,
              execute(graphql, "{Things_cube(filter:{beast:{kind:{equals:\"cat\"}}}){_exists}}")
                  .get(THINGS_CUBE)
                  .size());
        });
  }

  @Test
  void belowCount_aGroupUnderTenRootsIsLeftOutWhateverIsSelected() throws IOException {
    asUser(
        SCHEMA_NAME_PETS,
        PETS_AGG_OWNERS_EXISTS,
        graphql -> {
          assertEquals(1, execute(graphql, "{Pets_cube{owner{tier}}}").get("Pets_cube").size());
          assertEquals(
              1, execute(graphql, "{Pets_cube{kind owner{tier}}}").get("Pets_cube").size());
          assertRefusedBecauseOf(graphql, "Owners", "EXISTS", "{Pets_cube{_count owner{tier}}}");
        });
    asOneUser(
        ONE_AGG_ANIMALS,
        graphql ->
            assertEquals(
                1,
                execute(graphql, "{Animals_cube{kind visits{urgency}}}").get(ANIMALS_CUBE).size()));
  }

  @Test
  void existsOnTheLowerTable_showsNoValuesOfOneRoot() throws IOException {
    asOneUser(
        ONE_EXISTS_ANIMALS,
        graphql -> {
          assertRefusedBecauseOf(
              graphql,
              VISITS,
              "EXISTS",
              "{Animals_cube(filter:{id:{equals:\"cat0\"}}){_exists visits{urgency reason{name} clinic{region}}}}");
          assertEquals(
              1,
              execute(graphql, "{Animals_cube{_exists visits{urgency}}}").get(ANIMALS_CUBE).size());
        });
  }

  @Test
  void aCubeOnTheRootAlone_keepsTheLevelOfTheRoot() throws IOException {
    asOneUser(
        ONE_AGG_ANIMALS,
        graphql -> {
          assertEquals(
              1,
              execute(graphql, "{Animals_cube(filter:{id:{equals:\"cat0\"}}){_count}}")
                  .at("/Animals_cube/0/_count")
                  .asInt());
          assertEquals(
              1,
              execute(graphql, "{Animals_cube(search:\"name-cat0\"){_count}}")
                  .at("/Animals_cube/0/_count")
                  .asInt());
        });
  }

  @Test
  void valuesThroughARefToALowerTable_areAnsweredAtTheLowerLevel() throws IOException {
    String selection = "{Visits_cube{_count clinic{region}}}";
    String filter = "{Visits_cube(filter:{clinic:{region:{equals:\"north\"}}}){_count}}";
    JsonNode[] both = new JsonNode[4];
    asOneUser(
        ONE_AGG_VISITS,
        graphql -> {
          both[0] = execute(graphql, selection);
          both[1] = execute(graphql, filter);
          assertEquals(1, both[0].get("Visits_cube").size());
          assertEquals("south", both[0].at("/Visits_cube/0/clinic/region").asText());
          assertEquals(0, both[1].get("Visits_cube").size());
        });
    asOneUser(
        ONE_AGG_ANIMALS_CLINICS,
        graphql -> {
          both[2] = execute(graphql, selection);
          both[3] = execute(graphql, filter);
        });
    assertEquals(both[2], both[0]);
    assertEquals(both[3], both[1]);
  }

  @Test
  void aKeyOrLabelOfARefNode_needsViewerOnThatTable() throws IOException {
    asOneUser(
        ONE_AGG_VISITS,
        graphql -> {
          assertRefused(
              graphql, "{Visits_cube{_count clinic{id}}}", "{Visits_cube{clinic{id region}}}");
          assertRefusedBecauseOf(
              graphql,
              "Clinics",
              "AGGREGATOR",
              "{Visits_cube(filter:{clinic:{id:{equals:\"c1\"}}}){_count}}");
        });
    asOneUser(
        ONE_VISITS_ANIMALS,
        graphql -> {
          assertEquals(
              15, execute(graphql, "{Visits_cube{_count animal{id}}}").get("Visits_cube").size());
          assertTrue(
              execute(graphql, "{Visits_cube{_count animal{id} clinic{region}}}")
                  .get("Visits_cube")
                  .isEmpty());
        });
    asOneUser(
        ONE_VIEWER_VISITS_CLINICS,
        graphql -> {
          JsonNode byClinic =
              execute(graphql, "{Visits_cube{_count clinic{id}}}").get("Visits_cube");
          assertEquals(2, byClinic.size());
          assertEquals(3, byClinic.at("/0/_count").asInt());
          assertEquals(12, byClinic.at("/1/_count").asInt());
        });
  }

  private static final String SCHEMA_NAME_ONTO = SCHEMA_NAME + "_onto";
  private static final String SCHEMA_NAME_PARENT = SCHEMA_NAME + "_parent";
  private static final String SCHEMA_NAME_CHILD = SCHEMA_NAME + "_child";
  private static final String ONTO_EXISTS = "TestGraphqlCubeOntoExistsUser";
  private static final String PARENT_AGG_CHILD_VIEWER = "TestGraphqlCubeParentAggChildViewerUser";
  private static final String SECRET = "secret";

  private static void createOntologyEdgeSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_ONTO);
    Schema schema = database.createSchema(SCHEMA_NAME_ONTO);
    schema.create(
        table(
            "Plain",
            column(NAME).setPkey(),
            column(SECRET),
            column("grade").setType(ENUM).setAllowedValues("x", "y"),
            column("peer").setType(REF).setRefTable("Plain")),
        table("Terms").setTableType(TableType.ONTOLOGIES));
    schema.create(table("RareTerm", column(SECRET)).setInheritName("Terms"));
    schema.getTable("Terms").getMetadata().add(column("owner").setType(REF).setRefTable("Plain"));
    schema
        .getTable("Plain")
        .getMetadata()
        .add(column("terms").setType(REFBACK).setRefTable("Terms").setRefBack("owner"));
    schema.create(
        table(
            "Things",
            column("id").setPkey(),
            column(KIND).setType(ENUM).setAllowedValues("a", "b"),
            column("plains").setType(ONTOLOGY_ARRAY).setRefTable("Plain"),
            column("term").setType(ONTOLOGY).setRefTable("Terms"),
            column("rare").setType(REF).setRefTable("RareTerm")));
    schema
        .getTable("Plain")
        .insert(
            row(NAME, "n1", SECRET, "s1", "grade", "x"),
            row(NAME, "n2", SECRET, "s2", "grade", "y"));
    schema.getTable("Terms").insert(row(NAME, "t1", "owner", "n1"));
    schema.getTable("RareTerm").insert(row(NAME, "rare1", SECRET, "top secret", "parent", "t1"));
    schema
        .getTable("Things")
        .insert(
            row("id", "a", KIND, "a", "plains", "n1", "term", "t1", "rare", "rare1"),
            row("id", "b", KIND, "b", "plains", "n2", "term", "t1"));
    schema.addMember(new Username(ONTO_EXISTS), "Exists");
  }

  private static void createInheritanceAcrossSchemas() {
    database.dropSchemaIfExists(SCHEMA_NAME_CHILD);
    database.dropSchemaIfExists(SCHEMA_NAME_PARENT);
    Schema parent = database.createSchema(SCHEMA_NAME_PARENT);
    Schema child = database.createSchema(SCHEMA_NAME_CHILD);
    parent.create(
        table(
            "Person",
            column("id").setPkey(),
            column("sex").setType(ENUM).setAllowedValues("f", "m")));
    child.create(
        table("Employee", column("dept").setType(ENUM).setAllowedValues("x", "y"))
            .setImportSchema(parent.getName())
            .setInheritName("Person"));
    child.getTable("Employee").insert(row("id", "e0", "sex", "f", "dept", "x"));
    parent.addMember(new Username(PARENT_AGG_CHILD_VIEWER), AGGREGATOR);
    child.addMember(new Username(PARENT_AGG_CHILD_VIEWER), "Viewer");
  }

  @Test
  void anOntologyTable_givesExactCountsPerAnyOfItsColumnsAtCount() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          JsonNode groups =
              execute(graphql, "{Animals_cube{_count diagnosis{name label}}}").get(ANIMALS_CUBE);
          assertEquals(2, groups.size());
          assertEquals("Influenza", groups.at("/0/diagnosis/label").asText());
          assertEquals(50, groups.at("/0/_count").asInt());
          assertEquals(4, groups.at("/1/_count").asInt());
        });
  }

  @Test
  void belowViewer_aSearchOperatorOnAnyColumnIsRefused_inEveryPlaceAFilterCanStand()
      throws IOException {
    for (String user : List.of(USER_COUNT, USER_AGGREGATOR)) {
      asUser(
          user,
          graphql ->
              assertRefused(
                  graphql,
                  "{Animals_cube(filter:{kind:{text_search:\"x\"}}){_count}}",
                  "{Animals_cube(filter:{kind:{trigram_search:\"x\"}}){_count}}",
                  "{Animals_cube(filter:{_or:[{kind:{text_search:\"x\"}},{kind:{equals:\"cat\"}}]}){_count}}",
                  "{Animals_cube(filter:{visits:{urgency:{text_search:\"x\"}}}){_count}}",
                  "{Animals_cube{_count visits(filter:{urgency:{text_search:\"x\"}}){_count}}}"));
    }
  }

  @Test
  void anOntologyTable_offersOrderAsALabelThatOrderbyTakes() throws IOException {
    for (String user : List.of(USER_COUNT, USER_EXISTS)) {
      asUser(
          user,
          graphql -> {
            JsonNode groups =
                execute(
                        graphql,
                        "{Animals_cube(orderby:[{diagnosis:{order:DESC}}]){_exists diagnosis{name order}}}")
                    .get(ANIMALS_CUBE);
            assertEquals(USER_COUNT.equals(user) ? 2 : 1, groups.size(), user);
          });
    }
  }

  @Test
  void ontologyGroups_sortByTheTermOrderInBothDirections() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          assertEquals(List.of(RABIES, FLU), diagnosesOrderedBy(graphql, "ASC"));
          assertEquals(List.of(FLU, RABIES), diagnosesOrderedBy(graphql, "DESC"));
        });
  }

  private static List<String> diagnosesOrderedBy(GraphqlExecutor graphql, String direction)
      throws IOException {
    List<String> names = new ArrayList<>();
    execute(
            graphql,
            "{Animals_cube(orderby:[{diagnosis:{order:"
                + direction
                + "}}]){_count diagnosis{name order}}}")
        .get(ANIMALS_CUBE)
        .forEach(group -> names.add(group.get(DIAGNOSIS).get(NAME).asText()));
    return names;
  }

  @Test
  void anOntologyTable_doesNotLowerTheLevelAtExists() throws IOException {
    asUser(
        USER_EXISTS,
        graphql ->
            assertEquals(
                "Influenza",
                execute(graphql, "{Animals_cube{_exists diagnosis{name label}}}")
                    .at("/Animals_cube/0/diagnosis/label")
                    .asText()));
    asOnto(graphql -> assertNotNull(execute(graphql, "{Things_cube{_exists term{name label}}}")));
  }

  @Test
  void aSubtreeOperator_worksInANodeFilterAtExists() throws IOException {
    asOneUser(
        ONE_EXISTS_ANIMALS,
        graphql -> {
          JsonNode terms =
              execute(
                      graphql,
                      "{Visits_cube{_exists reason(filter:{_match_any_including_children:[\"care\"]}){name}}}")
                  .get("Visits_cube");
          assertTrue(terms.toString().contains("checkup"), terms.toString());
          assertTrue(
              execute(
                      graphql,
                      "{Visits_cube(filter:{reason:{_match_any_including_parents:[\"checkup\"]}}){_exists}}")
                  .at("/Visits_cube/0/_exists")
                  .asBoolean());
        });
  }

  private static void asOnto(AsUser body) throws IOException {
    asUser(SCHEMA_NAME_ONTO, ONTO_EXISTS, body);
  }

  @Test
  void aColumnOfADataSubclassOfAnOntology_countsTheSubclass_inASelection() throws IOException {
    asOnto(
        graphql ->
            assertRefusedBecauseOf(
                graphql,
                "RareTerm",
                "EXISTS",
                "{Terms_cube{_exists parent{name secret}}}",
                "{Terms_cube{_exists children{name secret}}}"));
  }

  @Test
  void aColumnOfADataSubclassOfAnOntology_countsTheSubclass_inAFilter() throws IOException {
    asOnto(
        graphql ->
            assertRefusedBecauseOf(
                graphql,
                "RareTerm",
                "EXISTS",
                "{Terms_cube(filter:{secret:{like:\"top\"}}){_exists}}"));
  }

  @Test
  void anOntologyColumnThatPointsAtADataTable_takesNoKeyFilterBelowViewer() throws IOException {
    asOnto(
        graphql ->
            assertRefused(
                graphql, "{Things_cube(filter:{plains:{_match_all:[\"n1\"]}}){_exists kind}}"));
  }

  @Test
  void belowViewer_aLinkOutOfAnOntologyLeadsOnlyToAnotherOntologyOrLookup() throws IOException {
    asOnto(
        graphql -> {
          assertNotNull(execute(graphql, "{Things_cube{_exists term{name label}}}"));
          assertRefused(graphql, "{Things_cube{_exists term{name owner{grade}}}}");
        });
  }

  @Test
  void anOntologyReachedThroughARefback_offersNoKey() throws IOException {
    asOnto(
        graphql ->
            assertRefused(graphql, "{Plain_cube(filter:{terms:{name:{equals:\"t1\"}}}){_exists}}"));
  }

  @Test
  void aDataSubclassOfAnOntology_offersItsKeyOnlyWhereYouCanViewIt() throws IOException {
    asOnto(graphql -> assertRefused(graphql, "{Things_cube{_exists rare{name}}}"));
  }

  @Test
  void aLinkOutOfAnOntologyTable_touchesItsTarget() throws IOException {
    asOnto(graphql -> assertRefused(graphql, "{Things_cube{_exists term{owner{name}}}}"));
  }

  @Test
  void aColumnInheritedFromAnotherSchema_countsTheSuperclassTable() throws IOException {
    asUser(
        SCHEMA_NAME_CHILD,
        PARENT_AGG_CHILD_VIEWER,
        graphql ->
            assertRefusedBecauseOf(
                graphql,
                "Person",
                "AGGREGATOR",
                "{Employee_cube(filter:{id:{equals:\"e0\"}}){_count sex}}"));
  }

  @Test
  void belowViewer_aNumericKeyHasNoSumAndNoAverage() throws IOException {
    asOneUser(
        ONE_COUNT,
        graphql -> {
          assertRefused(
              graphql, "{Items_cube{kind _count _sum{nr}}}", "{Items_cube{kind _count _avg{nr}}}");
          assertEquals(2, execute(graphql, "{Items_cube{kind _count}}").get("Items_cube").size());
        });
  }

  @Test
  void belowViewer_anEnumKeyIsNeitherADimensionNorAFilter() throws IOException {
    asOneUser(
        ONE_COUNT,
        graphql ->
            assertRefused(
                graphql,
                "{Sizes_cube{_exists size}}",
                "{Sizes_cube(filter:{size:{equals:\"small\"}}){_exists}}"));
  }

  @Test
  void belowCount_aFilterThatLeavesFewerThanTenRoots_answersNothingWhateverIsSelected()
      throws IOException {
    String few = "{Animals_cube(filter:{kind:{equals:\"cat\"}}){_exists visits{urgency}}}";
    String dimensionless = "{Animals_cube(filter:{kind:{equals:\"cat\"}}){_exists}}";
    String ten = "{Animals_cube(filter:{kind:{equals:\"dog\"}}){_exists}}";
    for (String user : List.of(USER_EXISTS, USER_RANGE, USER_AGGREGATOR)) {
      asUser(
          user,
          graphql -> {
            assertEquals(0, execute(graphql, few).get(ANIMALS_CUBE).size(), user);
            assertEquals(0, execute(graphql, dimensionless).get(ANIMALS_CUBE).size(), user);
            assertEquals(1, execute(graphql, ten).get(ANIMALS_CUBE).size(), user);
          });
    }
    asUser(
        USER_COUNT,
        graphql -> assertEquals(1, execute(graphql, dimensionless).get(ANIMALS_CUBE).size()));
  }

  private static final String SCHEMA_NAME_LIFELINES = SCHEMA_NAME + "_lifelines";
  private static final String SCHEMA_NAME_PALGA = SCHEMA_NAME + "_palga";
  private static final String USER_LIFELINES = "TestGraphqlCubeLifelinesUser";
  private static final String USER_PALGA = "TestGraphqlCubePalgaUser";

  /**
   * Lifelines-shaped: 24 female, 12 male and 3 other participants, each with a BP record at 1a.
   * Each woman also has a BMI record at 2a, aged 30 for the first 12 and 70 for the others. Five
   * men have a waist record at 1a, the others a BMI record at 1a. Instruments and events are
   * ontologies.
   */
  private static void createLifelinesSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_LIFELINES);
    Schema schema = database.createSchema(SCHEMA_NAME_LIFELINES);
    schema.create(
        table("Instruments").setTableType(TableType.ONTOLOGIES),
        table("Events").setTableType(TableType.ONTOLOGIES));
    schema.getTable("Instruments").insert(row(NAME, "BP"), row(NAME, "anthropometry"));
    schema
        .getTable("Instruments")
        .insert(
            row(NAME, "BMI", "parent", "anthropometry"),
            row(NAME, "waist", "parent", "anthropometry"));
    schema.getTable("Events").insert(row(NAME, "1a"), row(NAME, "2a"));
    schema.create(
        table(
            "Participants",
            column("id").setPkey(),
            column("sex").setType(ENUM).setAllowedValues("female", "male", "other")),
        table(
            "Records",
            column("id").setPkey(),
            column("participant").setType(REF).setRefTable("Participants"),
            column("instrument").setType(ONTOLOGY).setRefTable("Instruments"),
            column("event").setType(ONTOLOGY).setRefTable("Events"),
            column(AGE).setType(INT).setCubeBins("18,65")));
    schema
        .getTable("Participants")
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable("Records").setRefBack("participant"));
    List<org.molgenis.emx2.Row> participants = new ArrayList<>();
    List<org.molgenis.emx2.Row> records = new ArrayList<>();
    for (String sex : List.of("female", "male", "other")) {
      int size = Map.of("female", 24, "male", 12, "other", 3).get(sex);
      for (int i = 0; i < size; i++) {
        String id = sex + i;
        participants.add(row("id", id, "sex", sex));
        records.add(lifelinesRecord(id, "BP", "1a", 40));
        if ("female".equals(sex)) {
          records.add(lifelinesRecord(id, "BMI", "2a", i < 12 ? 30 : 70));
        } else {
          records.add(lifelinesRecord(id, "male".equals(sex) && i < 5 ? "waist" : "BMI", "1a", 40));
        }
      }
    }
    schema.getTable("Participants").insert(participants);
    schema.getTable("Records").insert(records);
    schema.addMember(new Username(USER_LIFELINES), "Aggregator");
  }

  private static org.molgenis.emx2.Row lifelinesRecord(
      String participant, String instrument, String event, int age) {
    return row(
        "id",
        participant + "-" + instrument,
        "participant",
        participant,
        "instrument",
        instrument,
        "event",
        event,
        AGE,
        age);
  }

  /**
   * PALGA-shaped: 15 patients with a colon adenoma in 2005 and a colon carcinoma in 2012, the
   * second excerpt naming two colon terms. 12 patients with only a colon adenoma, 3 with only a
   * colon carcinoma, 20 with a skin naevus and 4 with a skin carcinoma. Topography and morphology
   * are ontologies.
   */
  private static void createPalgaSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_PALGA);
    Schema schema = database.createSchema(SCHEMA_NAME_PALGA);
    schema.create(
        table("Topography").setTableType(TableType.ONTOLOGIES),
        table("Morphology").setTableType(TableType.ONTOLOGIES));
    schema.getTable("Topography").insert(row(NAME, "colon"), row(NAME, "skin"));
    schema
        .getTable("Topography")
        .insert(
            row(NAME, "ascendens", "parent", "colon"), row(NAME, "descendens", "parent", "colon"));
    schema
        .getTable("Morphology")
        .insert(row(NAME, "adenoma"), row(NAME, "carcinoma"), row(NAME, "naevus"));
    schema.create(
        table("Patients", column("id").setPkey()),
        table(
            "Excerpts",
            column("id").setPkey(),
            column("patient").setType(REF).setRefTable(PATIENTS),
            column("year").setType(INT).setCubeBins("2000,2010,2020"),
            column("topography").setType(ONTOLOGY_ARRAY).setRefTable("Topography"),
            column("morphology").setType(ONTOLOGY_ARRAY).setRefTable("Morphology")));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("excerpts").setType(REFBACK).setRefTable("Excerpts").setRefBack("patient"));
    List<org.molgenis.emx2.Row> patients = new ArrayList<>();
    List<org.molgenis.emx2.Row> excerpts = new ArrayList<>();
    addPalgaPatients(patients, excerpts, "a", 15, "ascendens", "adenoma", 2005);
    for (int i = 0; i < 15; i++) {
      excerpts.add(palgaExcerpt("a" + i, 2, "ascendens,descendens", "carcinoma", 2012));
    }
    addPalgaPatients(patients, excerpts, "b", 12, "descendens", "adenoma", 2015);
    addPalgaPatients(patients, excerpts, "c", 3, "descendens", "carcinoma", 2019);
    addPalgaPatients(patients, excerpts, "d", 20, "skin", "naevus", 2008);
    addPalgaPatients(patients, excerpts, "e", 4, "skin", "carcinoma", 2018);
    schema.getTable(PATIENTS).insert(patients);
    schema.getTable("Excerpts").insert(excerpts);
    schema.addMember(new Username(USER_PALGA), "Aggregator");
  }

  private static void addPalgaPatients(
      List<org.molgenis.emx2.Row> patients,
      List<org.molgenis.emx2.Row> excerpts,
      String prefix,
      int size,
      String topography,
      String morphology,
      int year) {
    for (int i = 0; i < size; i++) {
      patients.add(row("id", prefix + i));
      excerpts.add(palgaExcerpt(prefix + i, 1, topography, morphology, year));
    }
  }

  private static org.molgenis.emx2.Row palgaExcerpt(
      String patient, int number, String topography, String morphology, int year) {
    return row(
        "id",
        patient + "-" + number,
        "patient",
        patient,
        "topography",
        topography,
        "morphology",
        morphology,
        "year",
        year);
  }

  private static Map<String, JsonNode> byPaths(JsonNode groups, String... paths) {
    Map<String, JsonNode> result = new LinkedHashMap<>();
    for (JsonNode group : groups) {
      List<String> key = new ArrayList<>();
      for (String path : paths) {
        key.add(group.at(path).asText());
      }
      result.put(String.join("/", key), group);
    }
    return result;
  }

  private static void assertRootsAndMembers(
      Map<String, JsonNode> groups, String key, int roots, String node, int members) {
    assertEquals(roots, groups.get(key).get(COUNT).asInt(), key);
    assertEquals(members, groups.get(key).at("/" + node + "/_count").asInt(), key);
  }

  @Test
  void lifelinesShaped_aggregatorGetsRecordsBySexAndInstrument_withoutGroupsUnderTenParticipants()
      throws IOException {
    String query = "{Participants_cube{sex _count records{instrument{name} _count}}}";
    String[] paths = {"/sex", "/records/instrument/name"};
    Map<String, JsonNode> manager =
        byPaths(
            execute(new GraphqlExecutor(database.getSchema(SCHEMA_NAME_LIFELINES)), query)
                .get(PARTICIPANTS_CUBE),
            paths);
    assertEquals(
        List.of(
            "female/BMI",
            "female/BP",
            "male/BMI",
            "male/BP",
            "male/waist",
            "other/BMI",
            "other/BP"),
        manager.keySet().stream().sorted().toList());
    assertRootsAndMembers(manager, "male/BMI", 7, "records", 7);
    assertRootsAndMembers(manager, "male/waist", 5, "records", 5);
    assertRootsAndMembers(manager, "other/BP", 3, "records", 3);
    asUser(
        SCHEMA_NAME_LIFELINES,
        USER_LIFELINES,
        graphql -> {
          Map<String, JsonNode> groups =
              byPaths(execute(graphql, query).get(PARTICIPANTS_CUBE), paths);
          assertEquals(
              List.of("female/BMI", "female/BP", "male/BP"),
              groups.keySet().stream().sorted().toList());
          assertRootsAndMembers(groups, "female/BMI", 24, "records", 24);
          assertRootsAndMembers(groups, "female/BP", 24, "records", 24);
          assertRootsAndMembers(groups, "male/BP", 12, "records", 12);
        });
  }

  @Test
  void lifelinesShaped_aggregatorFiltersOnAnInstrumentSubtreeAndOnAgeBins() throws IOException {
    asUser(
        SCHEMA_NAME_LIFELINES,
        USER_LIFELINES,
        graphql -> {
          Map<String, JsonNode> groups =
              byPaths(
                  execute(
                          graphql,
                          "{Participants_cube(filter:{sex:{equals:\"female\"},"
                              + "records:{instrument:{_match_any_including_children:[\"anthropometry\"]}}})"
                              + "{_count records(filter:{age:{between:[18,65]}})"
                              + "{event{name} instrument{name} _count}}}")
                      .get(PARTICIPANTS_CUBE),
                  "/records/event/name",
                  "/records/instrument/name");
          assertEquals(List.of("1a/BP", "2a/BMI"), groups.keySet().stream().sorted().toList());
          assertRootsAndMembers(groups, "1a/BP", 24, "records", 24);
          assertRootsAndMembers(groups, "2a/BMI", 12, "records", 12);
        });
  }

  @Test
  void palgaShaped_aggregatorRollsTopographyUp_andCountsAnExcerptOncePerTerm() throws IOException {
    asUser(
        SCHEMA_NAME_PALGA,
        USER_PALGA,
        graphql -> {
          Map<String, JsonNode> groups =
              byPaths(
                  execute(
                          graphql,
                          "{Patients_cube{_count excerpts{topography(level:1){name} _count}}}")
                      .get(CUBE_PATIENTS),
                  "/excerpts/topography/name");
          assertEquals(List.of("colon", "skin"), groups.keySet().stream().sorted().toList());
          assertRootsAndMembers(groups, "colon", 30, "excerpts", 45);
          assertRootsAndMembers(groups, "skin", 24, "excerpts", 24);
        });
  }

  @Test
  void palgaShaped_aggregatorCountsPatientsWithBothAColonAdenomaAndAColonCarcinoma()
      throws IOException {
    String colon = "topography:{_match_any_including_children:[\"colon\"]}";
    asUser(
        SCHEMA_NAME_PALGA,
        USER_PALGA,
        graphql -> {
          JsonNode both =
              execute(
                      graphql,
                      "{Patients_cube(filter:{_and:["
                          + "{excerpts:{"
                          + colon
                          + ",morphology:{name:{equals:\"adenoma\"}}}},"
                          + "{excerpts:{"
                          + colon
                          + ",morphology:{name:{equals:\"carcinoma\"}}}}]}){_count}}")
                  .get(CUBE_PATIENTS);
          assertEquals(1, both.size());
          assertEquals(15, both.get(0).get(COUNT).asInt());
        });
  }

  private static final String SCHEMA_NAME_CATALOGUE = SCHEMA_NAME + "_catalogue";
  private static final String USER_CATALOGUE = "TestGraphqlCubeCatalogueUser";
  private static final String USER_CATALOGUE_CLOSED = "TestGraphqlCubeCatalogueClosedUser";
  private static final String METADATA_READER = "MetadataReader";
  private static final String FEMALE = "{sex:{name:{equals:\"female\"}}}";

  /**
   * Shaped like the Lifelines catalogue: protocols list variables, and a participant protocol links
   * a participant to a protocol at a collection event. Women 0-19 are pregnant and have the
   * pregnancy protocol at T2; women 10-29 are mothers and have the respiratory protocol at T1;
   * women 0-9 also have the respiratory protocol at T2. Men 0-11 have the respiratory protocol at
   * T1. Smoking is in both protocols. Sex, age group and keywords are ontologies, the rest is data.
   */
  private static void createCatalogueSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_CATALOGUE);
    Schema schema = database.createSchema(SCHEMA_NAME_CATALOGUE);
    schema.create(
        table("Sex").setTableType(TableType.ONTOLOGIES),
        table("Keywords").setTableType(TableType.ONTOLOGIES));
    schema.getTable("Sex").insert(row(NAME, "female"), row(NAME, "male"));
    schema.getTable("Keywords").insert(row(NAME, "pregnancy"), row(NAME, "respiratory"));
    schema.create(
        table("Collection events", column(NAME).setPkey()),
        table("Subpopulations", column(NAME).setPkey()),
        table(
            "Variables",
            column(NAME).setPkey(),
            column("keywords").setType(ONTOLOGY_ARRAY).setRefTable("Keywords")),
        table(
            "Protocols",
            column(NAME).setPkey(),
            column("variables").setType(REF_ARRAY).setRefTable("Variables")),
        table(
            "Participants",
            column("id").setPkey(),
            column("sex").setType(ONTOLOGY).setRefTable("Sex"),
            column("subpopulations").setType(REF_ARRAY).setRefTable("Subpopulations")),
        table(
            "Participant protocols",
            column("participant").setType(REF).setRefTable("Participants").setPkey(),
            column("protocol").setType(REF).setRefTable("Protocols").setPkey(),
            column("collection event").setType(REF).setRefTable("Collection events").setPkey()));
    schema
        .getTable("Participants")
        .getMetadata()
        .add(
            column("records")
                .setType(REFBACK)
                .setRefTable("Participant protocols")
                .setRefBack("participant"));
    schema.getTable("Collection events").insert(row(NAME, "T1"), row(NAME, "T2"));
    schema.getTable("Subpopulations").insert(row(NAME, "pregnant"), row(NAME, "mothers"));
    schema
        .getTable("Variables")
        .insert(
            row(NAME, "gestation", "keywords", "pregnancy"),
            row(NAME, "parity", "keywords", "pregnancy"),
            row(NAME, "wheeze", "keywords", "respiratory"),
            row(NAME, "smoking", "keywords", "pregnancy,respiratory"));
    schema
        .getTable("Protocols")
        .insert(
            row(NAME, "pregnancy", "variables", "gestation,parity,smoking"),
            row(NAME, "respiratory", "variables", "wheeze,smoking"));
    List<org.molgenis.emx2.Row> participants = new ArrayList<>();
    List<org.molgenis.emx2.Row> records = new ArrayList<>();
    for (int i = 0; i < 30; i++) {
      String id = "f" + i;
      String subpopulations = i < 10 ? "pregnant" : i < 20 ? "pregnant,mothers" : "mothers";
      participants.add(row("id", id, "sex", "female", "subpopulations", subpopulations));
      if (i < 20) {
        records.add(participantProtocol(id, "pregnancy", "T2"));
      }
      if (i >= 10) {
        records.add(participantProtocol(id, "respiratory", "T1"));
      }
      if (i < 10) {
        records.add(participantProtocol(id, "respiratory", "T2"));
      }
    }
    for (int i = 0; i < 12; i++) {
      participants.add(row("id", "m" + i, "sex", "male"));
      records.add(participantProtocol("m" + i, "respiratory", "T1"));
    }
    schema.getTable("Participants").insert(participants);
    schema.getTable("Participant protocols").insert(records);
    schema.createRole(METADATA_READER);
    for (String metadata :
        List.of("Collection events", "Subpopulations", "Variables", "Protocols")) {
      schema.grant(METADATA_READER, new TablePermission(metadata).select(true));
    }
    schema.addMember(new Username(USER_CATALOGUE), "Aggregator");
    schema.addMember(new Username(USER_CATALOGUE), METADATA_READER);
    schema.addMember(new Username(USER_CATALOGUE_CLOSED), "Aggregator");
  }

  private static org.molgenis.emx2.Row participantProtocol(
      String participant, String protocol, String event) {
    return row("participant", participant, "protocol", protocol, "collection event", event);
  }

  private static Map<String, Integer> participantsPer(
      GraphqlExecutor graphql, String filter, String records, String... paths) throws IOException {
    Map<String, Integer> result = new java.util.TreeMap<>();
    byPaths(
            execute(graphql, "{Participants_cube" + filter + "{_count records" + records + "}}")
                .get(PARTICIPANTS_CUBE),
            paths)
        .forEach((key, group) -> result.put(key, group.get(COUNT).asInt()));
    return result;
  }

  @Test
  void catalogueShaped_viewerOnTheMetadataTablesGroupsWomenByProtocolAndEvent_andBySubpopulation()
      throws IOException {
    String grid = "{protocol{name} collectionEvent{name}}";
    String[] paths = {"/records/protocol/name", "/records/collectionEvent/name"};
    asUser(
        SCHEMA_NAME_CATALOGUE,
        USER_CATALOGUE,
        graphql -> {
          assertEquals(
              Map.of("pregnancy/T2", 20, "respiratory/T1", 20, "respiratory/T2", 10),
              participantsPer(graphql, "(filter:" + FEMALE + ")", grid, paths));
          String mothers =
              "(filter:{_and:[" + FEMALE + ",{subpopulations:{name:{equals:[\"mothers\"]}}}]})";
          assertEquals(
              Map.of("pregnancy/T2", 10, "respiratory/T1", 20),
              participantsPer(graphql, mothers, grid, paths));
        });
    asUser(
        SCHEMA_NAME_CATALOGUE,
        USER_CATALOGUE_CLOSED,
        graphql ->
            assertThrows(
                MolgenisException.class,
                () -> participantsPer(graphql, "(filter:" + FEMALE + ")", grid, paths)));
  }

  @Test
  void catalogueShaped_aParticipantCountsOncePerVariableAndEvent_whateverTheProtocolsListingIt()
      throws IOException {
    asUser(
        SCHEMA_NAME_CATALOGUE,
        USER_CATALOGUE,
        graphql ->
            assertEquals(
                Map.of(
                    "T1/smoking", 20,
                    "T1/wheeze", 20,
                    "T2/gestation", 20,
                    "T2/parity", 20,
                    "T2/smoking", 20,
                    "T2/wheeze", 10),
                participantsPer(
                    graphql,
                    "(filter:" + FEMALE + ")",
                    "{collectionEvent{name} protocol{variables{name}}}",
                    "/records/collectionEvent/name",
                    "/records/protocol/variables/name")));
  }

  @Test
  void catalogueShaped_countsTheWomenWithAllCellsOfACart_andRefusesTheParticipantKey()
      throws IOException {
    String cart =
        "(filter:{_and:["
            + FEMALE
            + ",{records:{collectionEvent:{name:{equals:\"T2\"}},"
            + "protocol:{variables:{name:{equals:\"gestation\"}}}}},"
            + "{records:{collectionEvent:{name:{equals:\"T1\"}},"
            + "protocol:{variables:{name:{equals:\"wheeze\"}}}}}]})";
    asUser(
        SCHEMA_NAME_CATALOGUE,
        USER_CATALOGUE,
        graphql -> {
          JsonNode total =
              execute(graphql, "{Participants_cube" + cart + "{_count}}").get(PARTICIPANTS_CUBE);
          assertEquals(10, total.get(0).get(COUNT).asInt());
          assertThrows(
              MolgenisException.class,
              () -> execute(graphql, "{Participants_cube{_count records{participant{id}}}}"));
        });
    asUser(
        SCHEMA_NAME_CATALOGUE,
        USER_CATALOGUE_CLOSED,
        graphql ->
            assertThrows(
                MolgenisException.class,
                () -> execute(graphql, "{Participants_cube" + cart + "{_count}}")));
  }

  private static final String SCHEMA_NAME_LOOKUPS = SCHEMA_NAME + "_lookups";
  private static final String USER_LOOKUP_CLINICS = "TestGraphqlCubeLookupClinicsUser";
  private static final String USER_LOOKUP_ANIMALS = "TestGraphqlCubeLookupAnimalsUser";

  /**
   * Clinics link to their director in Persons; Wards hold no link but Persons link to their ward.
   * 12 appointments at c1 in w1 and 12 at c2 in w2. 12 animals owned by p1, each with a first visit
   * and a second visit whose previous is the first.
   */
  private static void createLookupsSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_LOOKUPS);
    Schema schema = database.createSchema(SCHEMA_NAME_LOOKUPS);
    schema.create(
        table("Regions", column("id").setPkey()),
        table(
            "Wards", column("id").setPkey(), column("region").setType(REF).setRefTable("Regions")),
        table(
            "Persons",
            column("id").setPkey(),
            column("sex").setType(ENUM).setAllowedValues("f", "m"),
            column("ward").setType(REF).setRefTable("Wards")),
        table(
            "Clinics",
            column("id").setPkey(),
            column("director").setType(REF).setRefTable("Persons")),
        table(
            "Appointments",
            column("id").setPkey(),
            column("clinic").setType(REF).setRefTable("Clinics"),
            column("ward").setType(REF).setRefTable("Wards")),
        table(
            ANIMALS,
            column("id").setPkey(),
            column(KIND).setType(ENUM).setAllowedValues(CAT, DOG),
            column("owner").setType(REF).setRefTable("Persons")),
        table(
            VISITS,
            column("id").setPkey(),
            column("animal").setType(REF).setRefTable(ANIMALS),
            column("previous").setType(REF).setRefTable(VISITS)));
    schema
        .getTable("Wards")
        .getMetadata()
        .add(column("staff").setType(REFBACK).setRefTable("Persons").setRefBack("ward"));
    schema
        .getTable("Regions")
        .getMetadata()
        .add(column("manager").setType(REF).setRefTable("Persons"));
    schema
        .getTable(ANIMALS)
        .getMetadata()
        .add(column(VISITS_FIELD).setType(REFBACK).setRefTable(VISITS).setRefBack("animal"));
    schema.getTable("Regions").insert(row("id", "r1"));
    schema
        .getTable("Wards")
        .insert(row("id", "w1", "region", "r1"), row("id", "w2", "region", "r1"));
    schema
        .getTable("Persons")
        .insert(
            row("id", "p1", "sex", "f", "ward", "w1"), row("id", "p2", "sex", "m", "ward", "w2"));
    schema.getTable("Regions").save(row("id", "r1", "manager", "p1"));
    schema
        .getTable("Clinics")
        .insert(row("id", "c1", "director", "p1"), row("id", "c2", "director", "p2"));
    List<org.molgenis.emx2.Row> appointments = new ArrayList<>();
    List<org.molgenis.emx2.Row> animals = new ArrayList<>();
    List<org.molgenis.emx2.Row> visits = new ArrayList<>();
    for (int i = 0; i < 12; i++) {
      appointments.add(row("id", "x" + i, "clinic", "c1", "ward", "w1"));
      appointments.add(row("id", "y" + i, "clinic", "c2", "ward", "w2"));
      animals.add(row("id", "a" + i, KIND, CAT, "owner", "p1"));
      visits.add(row("id", "a" + i + "-v0", "animal", "a" + i));
      visits.add(row("id", "a" + i + "-v1", "animal", "a" + i, "previous", "a" + i + "-v0"));
    }
    schema.getTable("Appointments").insert(appointments);
    schema.getTable(ANIMALS).insert(animals);
    schema.getTable(VISITS).insert(visits);
    schema.createRole("ClinicsWardsReader");
    schema.grant("ClinicsWardsReader", new TablePermission("Clinics").select(true));
    schema.grant("ClinicsWardsReader", new TablePermission("Wards").select(true));
    schema.grant("ClinicsWardsReader", new TablePermission("Regions").select(true));
    schema.createRole("AnimalsVisitsReader");
    schema.grant("AnimalsVisitsReader", new TablePermission(ANIMALS).select(true));
    schema.grant("AnimalsVisitsReader", new TablePermission(VISITS).select(true));
    schema.addMember(new Username(USER_LOOKUP_CLINICS), "Aggregator");
    schema.addMember(new Username(USER_LOOKUP_CLINICS), "ClinicsWardsReader");
    schema.addMember(new Username(USER_LOOKUP_ANIMALS), "Count");
    schema.addMember(new Username(USER_LOOKUP_ANIMALS), "AnimalsVisitsReader");
  }

  @Test
  void aViewableTableThatLinksToATableYouCannotView_offersItsKey_butNotTheLinkedRow()
      throws IOException {
    asUser(
        SCHEMA_NAME_LOOKUPS,
        USER_LOOKUP_CLINICS,
        graphql -> {
          assertThrows(
              MolgenisException.class,
              () -> execute(graphql, "{Appointments_cube{_count clinic{id director{sex}}}}"));
          assertEquals(
              2,
              execute(graphql, "{Appointments_cube{_count clinic{id}}}")
                  .get("Appointments_cube")
                  .size());
        });
  }

  @Test
  void aLookupWithATableBelowItThatIsNoLookup_offersNoKey_andTheQueryIsAnsweredWithoutIt()
      throws IOException {
    asUser(
        SCHEMA_NAME_LOOKUPS,
        USER_LOOKUP_CLINICS,
        graphql -> {
          assertThrows(
              MolgenisException.class,
              () -> execute(graphql, "{Appointments_cube{_count ward{id staff{sex}}}}"));
          MolgenisException closed =
              assertThrows(
                  MolgenisException.class,
                  () ->
                      execute(
                          graphql, "{Appointments_cube{_count ward{id region{manager{sex}}}}}"));
          assertTrue(
              closed.getMessage().contains("also reads table Persons below it"),
              closed.getMessage());
          assertThrows(
              MolgenisException.class,
              () ->
                  execute(
                      graphql,
                      "{Appointments_cube(filter:{ward:{equals:[{id:\"w1\"}]}}){_count ward{region{manager{sex}}}}}"));
          assertEquals(
              24,
              execute(graphql, "{Appointments_cube{_count ward{region{manager{sex}}}}}")
                  .at("/Appointments_cube/0/_count")
                  .asInt());
          assertEquals(
              24,
              execute(
                      graphql,
                      "{Appointments_cube(filter:{ward:{region:{manager:{sex:{equals:\"f\"}}}}}){_count}}")
                  .at("/Appointments_cube/0/_count")
                  .asInt());
          assertEquals(
              12,
              execute(graphql, "{Appointments_cube(filter:{ward:{_search:\"w1\"}}){_count}}")
                  .at("/Appointments_cube/0/_count")
                  .asInt());
          JsonNode wards =
              execute(graphql, "{Appointments_cube{_count ward{id}}}").get("Appointments_cube");
          assertEquals(2, wards.size());
          assertEquals(12, wards.get(0).get(COUNT).asInt());
        });
  }

  @Test
  void aTableReachedThroughARefbackOnThePath_isNoLookupWhenReachedAgainThroughARef()
      throws IOException {
    asUser(
        SCHEMA_NAME_LOOKUPS,
        USER_LOOKUP_ANIMALS,
        graphql ->
            assertThrows(
                MolgenisException.class,
                () -> execute(graphql, "{Animals_cube{_count owner{sex} visits{previous{id}}}}")));
  }

  private static boolean isNothing(JsonNode node) {
    return node == null || node.isNull() || node.isMissingNode();
  }

  private static boolean containsField(JsonNode fields, String name) {
    for (JsonNode field : fields) {
      if (name.equals(field.get(NAME).asText())) {
        return true;
      }
    }
    return false;
  }

  private static JsonNode execute(GraphqlExecutor graphql, String query) throws IOException {
    String result = convertExecutionResultToJson(graphql.executeWithoutSession(query));
    JsonNode node = new ObjectMapper().readTree(result);
    if (node.get("errors") != null) {
      throw new MolgenisException(node.get("errors").get(0).get("message").asText());
    }
    return node.get("data");
  }
}
