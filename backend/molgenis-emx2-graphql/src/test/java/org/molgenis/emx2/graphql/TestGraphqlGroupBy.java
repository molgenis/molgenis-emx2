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
import java.util.HashMap;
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
import org.molgenis.emx2.PermissionDeniedException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.datamodels.test.CrossSchemaReferenceExample;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestGraphqlGroupBy {

  private static final String SCHEMA_NAME = TestGraphqlGroupBy.class.getSimpleName();
  private static final String SCHEMA_NAME_DIMS = SCHEMA_NAME + "_dims";
  private static final String SCHEMA_NAME_CROSS_1 = SCHEMA_NAME + "_cross1";
  private static final String SCHEMA_NAME_CROSS_2 = SCHEMA_NAME + "_cross2";
  private static final String SCHEMA_NAME_LONG = SCHEMA_NAME + "_long";
  private static final String SCHEMA_NAME_AGGREGATES = SCHEMA_NAME + "_aggregates";
  private static final String SCHEMA_NAME_FILTER = SCHEMA_NAME + "_filter";
  private static final String CROSS_USER = "TestGraphqlGroupByCrossUser";
  private static final String BASE_TABLE_READER = "TestGraphqlGroupByBaseTableReader";
  private static final String BASE_TABLE_ONLY_ROLE = "BaseTableOnly";
  private static final String COUNTER = "TestGraphqlGroupByCounter";
  private static final String NO_LEVEL_ROLE = "NoLevel";
  private static final String TIMEOUT_VIEWER = "TestGraphqlGroupByTimeoutViewer";
  private static final String TIMEOUT_MANAGER = "TestGraphqlGroupByTimeoutManager";
  private static final String GROUP_BY_PATIENTS = "Patients_groupBy";
  private static final String COUNT = "_count";
  private static final String SEARCH_ARGUMENT = "search";
  private static final String NAME = "name";
  private static final String SAMPLES = "samples";
  private static final String PATIENTS = "Patients";
  private static final String SAMPLE_TYPES = "SampleTypes";
  private static final String AUTHORS = "Authors";
  private static final String AUTHORS_GROUP_BY = "Authors_groupBy";
  private static final String COUNTRIES = "Countries";
  private static final String BOOKS = "Books";

  private static Database database;
  private static GraphqlExecutor patientsGraphql;
  private static GraphqlExecutor dimsGraphql;
  private static GraphqlExecutor crossSchemaGraphql;
  private static GraphqlExecutor longNamesGraphql;
  private static GraphqlExecutor aggregatesGraphql;
  private static GraphqlExecutor filterGraphql;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME);
    database.dropSchemaIfExists(SCHEMA_NAME_DIMS);
    database.setUserPassword(new Username(COUNTER), COUNTER);
    database.setUserPassword(new Username(BASE_TABLE_READER), BASE_TABLE_READER);
    database.setUserPassword(new Username(CROSS_USER), CROSS_USER);
    patientsGraphql = new GraphqlExecutor(createPatientsSchema());
    dimsGraphql = new GraphqlExecutor(createDimsSchema());
    crossSchemaGraphql = new GraphqlExecutor(createCrossSchemas());
    longNamesGraphql = new GraphqlExecutor(createLongNamesSchema());
    aggregatesGraphql = new GraphqlExecutor(createAggregatesSchema());
    filterGraphql = new GraphqlExecutor(createFilterSchema());
    createRolesSchema();
    createOneLevelSchemas();
    createLifelinesSchema();
    createPalgaSchema();
    createCatalogueSchema();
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
  private static final String BP_RECORDS = "{instrument:{name:{equals:\"BP\"}}}";
  private static final String BMI_RECORDS = "{instrument:{name:{equals:\"BMI\"}}}";
  private static final String PARTICIPANTS_GROUP_BY = "Participants_groupBy";

  private static JsonNode recordsPerInstrument(String baseTableFilter, String recordsFilter)
      throws IOException {
    String onParticipants = baseTableFilter.isEmpty() ? "" : "(filter:" + baseTableFilter + ")";
    String onRecords = recordsFilter.isEmpty() ? "" : "(filter:" + recordsFilter + ")";
    return execute(
            filterGraphql,
            "{Participants_groupBy"
                + onParticipants
                + "{_count records"
                + onRecords
                + "{instrument{name} _count}}}")
        .get(PARTICIPANTS_GROUP_BY);
  }

  private static void assertInstrumentGroup(
      JsonNode group, String instrument, int participants, int records) {
    assertEquals(instrument, group.at("/records/instrument/name").asText());
    assertEquals(participants, group.get(COUNT).asInt());
    assertEquals(records, group.at("/records/_count").asInt());
  }

  private static void assertGroupWithoutRecords(JsonNode group, int participants) {
    assertEquals(participants, group.get(COUNT).asInt());
    assertTrue(isNothing(group.get("records")));
  }

  @Test
  void baseTableFilterThroughAList_selectsBaseRowsAndKeepsEveryListRow() throws IOException {
    JsonNode groups = recordsPerInstrument(BP, "");
    assertEquals(2, groups.size());
    assertInstrumentGroup(groups.get(0), "BMI", 1, 2);
    assertInstrumentGroup(groups.get(1), "BP", 2, 4);
  }

  @Test
  void linkedTableFilterAtDepthOne_limitsListRowsAndBaseRowsWithoutMatchFallInTheNullGroup()
      throws IOException {
    JsonNode groups = recordsPerInstrument("", BP_RECORDS);
    assertEquals(2, groups.size());
    assertInstrumentGroup(groups.get(0), "BP", 2, 4);
    assertGroupWithoutRecords(groups.get(1), 2);
  }

  @Test
  void linkedTableFilterOnARefArray_sendsBaseRowsWithoutAMatchToTheNullGroup() throws IOException {
    JsonNode groups =
        execute(
                filterGraphql,
                "{Participants_groupBy{_count interests(filter:{name:{equals:\"BMI\"}}){name _count}}}")
            .get(PARTICIPANTS_GROUP_BY);
    assertEquals(2, groups.size());
    assertEquals("BMI", groups.at("/0/interests/name").asText());
    assertEquals(1, groups.at("/0/_count").asInt());
    assertEquals(1, groups.at("/0/interests/_count").asInt());
    assertEquals(3, groups.at("/1/_count").asInt());
    assertTrue(isNothing(groups.at("/1/interests")));
  }

  private static JsonNode diagnosisGroups(String termFilter) throws IOException {
    return execute(
            filterGraphql,
            "{Participants_groupBy{_count diagnoses(filter:" + termFilter + "){name}}}")
        .get(PARTICIPANTS_GROUP_BY);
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
  void ontologyOperatorInALinkedTableFilter_limitsGroupsToTheTermAndItsDescendants()
      throws IOException {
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
  void linkedTableFilterAtDepthTwo_limitsListRowsAtEachDepth() throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Patients_groupBy{_count samples(filter:{type:{name:{equals:\"tumour\"}}})"
                    + "{_count aliquots(filter:{assay:{equals:\"a\"}}){assay _count}}}}")
            .get(GROUP_BY_PATIENTS);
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
  void linkedTableFilterOnARef_limitsTheReferencedRowsAndOthersFallInTheNullGroup()
      throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Samples_groupBy{_count patient(filter:{id:{equals:\"P1\"}}){id _count}}}")
            .get("Samples_groupBy");
    assertEquals(2, groups.size());
    assertEquals("P1", groups.at("/0/patient/id").asText());
    assertEquals(2, groups.at("/0/_count").asInt());
    assertEquals(1, groups.at("/0/patient/_count").asInt());
    assertEquals(3, groups.at("/1/_count").asInt());
    assertTrue(isNothing(groups.at("/1/patient")));
  }

  @Test
  void oneListAliasedTwice_isTwoLinkedTablesAndABaseRowCountsOncePerCombinationOfListRows()
      throws IOException {
    JsonNode groups =
        execute(
                filterGraphql,
                "{Participants_groupBy{_count"
                    + " bp:records(filter:"
                    + BP_RECORDS
                    + "){event{name} _count}"
                    + " bmi:records(filter:"
                    + BMI_RECORDS
                    + "){event{name} _count}}}")
            .get(PARTICIPANTS_GROUP_BY);
    List<String> found = new ArrayList<>();
    groups.forEach(
        group ->
            found.add(
                group.get(COUNT).asInt()
                    + " "
                    + eventAndCount(group.get("bp"))
                    + " "
                    + eventAndCount(group.get("bmi"))));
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

  private static String eventAndCount(JsonNode node) {
    if (isNothing(node)) {
      return "none";
    }
    JsonNode event = node.get("event");
    return (isNothing(event) ? "noEvent" : event.get(NAME).asText())
        + ":"
        + node.get(COUNT).asInt();
  }

  @Test
  void isNullOnAValueOfAList_inALinkedTableFilterLimitsListRows() throws IOException {
    JsonNode withoutEvent = recordsPerInstrument("", "{event:{_is_null:true}}");
    assertEquals(3, withoutEvent.size());
    assertInstrumentGroup(withoutEvent.get(0), "BMI", 1, 1);
    assertInstrumentGroup(withoutEvent.get(1), "BP", 1, 1);
    assertGroupWithoutRecords(withoutEvent.get(2), 2);

    JsonNode withEvent = recordsPerInstrument("", "{event:{_is_null:false}}");
    assertEquals(3, withEvent.size());
    assertInstrumentGroup(withEvent.get(0), "BMI", 1, 2);
    assertInstrumentGroup(withEvent.get(1), "BP", 2, 3);
    assertGroupWithoutRecords(withEvent.get(2), 2);
  }

  @Test
  void isNullOnARefback_inTheBaseTableFilterSelectsBaseRowsAndLimitsNoListRows()
      throws IOException {
    JsonNode none =
        execute(filterGraphql, "{Participants_groupBy(filter:{records:{_is_null:true}}){_count}}")
            .get(PARTICIPANTS_GROUP_BY);
    assertEquals(1, none.size());
    assertEquals(1, none.at("/0/_count").asInt());

    JsonNode some = recordsPerInstrument("{records:{_is_null:false}}", "");
    assertEquals(2, some.size());
    assertInstrumentGroup(some.get(0), "BMI", 2, 3);
    assertInstrumentGroup(some.get(1), "BP", 2, 4);
  }

  @Test
  void isNullOnARefArray_inTheBaseTableFilterSelectsBaseRowsAndLimitsNoListRows()
      throws IOException {
    JsonNode none =
        execute(
                filterGraphql,
                "{Participants_groupBy(filter:{interests:{_is_null:true}}){_count interests{name}}}")
            .get(PARTICIPANTS_GROUP_BY);
    assertEquals(1, none.size());
    assertEquals(2, none.at("/0/_count").asInt());
    assertTrue(isNothing(none.at("/0/interests")));

    JsonNode some =
        execute(
                filterGraphql,
                "{Participants_groupBy(filter:{interests:{_is_null:false}}){_count interests{name}}}")
            .get(PARTICIPANTS_GROUP_BY);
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

  private static Schema createAggregatesSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME_AGGREGATES);
    Schema schema = database.createSchema(SCHEMA_NAME_AGGREGATES);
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
    return database.getSchema(SCHEMA_NAME_AGGREGATES);
  }

  @Test
  void linkedTablesWithOnlyAggregates_doNotSplitGroupsAndEachAggregatesItsOwnRows()
      throws IOException {
    JsonNode groups =
        execute(
                aggregatesGraphql,
                "{Participants_groupBy{_count _sum{weight big} _avg{weight}"
                    + " records{_count _sum{score} _avg{score}} notes{_count}}}")
            .get("Participants_groupBy");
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
                aggregatesGraphql,
                "{Participants_groupBy{_count _sum{weight} _avg{weight}"
                    + " records{instrument{name} _count _sum{score}}}}")
            .get("Participants_groupBy");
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
  void aListWithOnlyAggregates_withoutListRows_hasZeroCountAndNullForTheOthers()
      throws IOException {
    JsonNode groups =
        execute(
                aggregatesGraphql,
                "{Participants_groupBy(filter:{id:{equals:\"P3\"}}){_count"
                    + " records{_count _sum{score} _avg{score}}}}")
            .get("Participants_groupBy");
    assertEquals(1, groups.size());
    assertEquals(1, groups.get(0).get(COUNT).asInt());
    assertEquals(0, groups.get(0).at("/records/_count").asInt());
    assertTrue(isNothing(groups.get(0).at("/records/_sum/score")));
    assertTrue(isNothing(groups.get(0).at("/records/_avg/score")));
  }

  @Test
  void aggregateOnARefTable_countsEachReferencedRowOnce() throws IOException {
    JsonNode groups =
        execute(aggregatesGraphql, "{Records_groupBy{instrument{name} participant{_sum{weight}}}}")
            .get("Records_groupBy");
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
            longName("Base", 31),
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
        .getTable(longName("Base", 31))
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
            column("weight").setType(DECIMAL).setGroupBreaks("60.5"),
            column("rank").setType(INT).setGroupBreaks("3"),
            column("visits").setType(LONG).setGroupBreaks("100"),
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
  void patientsPerSampleType_countsEachPatientAndEachSampleOncePerGroup() throws IOException {
    JsonNode groups =
        execute(patientsGraphql, "{Patients_groupBy{_count samples{type{name} _count}}}")
            .get(GROUP_BY_PATIENTS);
    assertEquals(3, groups.size());
    assertGroup(groups.get(0), 1, "normal", 1);
    assertGroup(groups.get(1), 3, "tumour", 4);
    assertEquals(1, groups.get(2).get(COUNT).asInt());
    assertTrue(isNothing(groups.get(2).get(SAMPLES)));
    assertEquals(
        4,
        execute(patientsGraphql, "{Patients_groupBy{_count}}")
            .at("/Patients_groupBy/0/_count")
            .asInt());
    assertEquals(
        1, execute(patientsGraphql, "{Patients_groupBy{_count}}").get(GROUP_BY_PATIENTS).size());
  }

  private static void assertGroup(JsonNode group, int patients, String type, int samples) {
    assertEquals(patients, group.get(COUNT).asInt());
    assertEquals(type, group.at("/samples/type/name").asText());
    assertEquals(samples, group.at("/samples/_count").asInt());
  }

  @Test
  void orderbyCountWithLimitAndOffset_pagesGroups() throws IOException {
    JsonNode first =
        execute(
                patientsGraphql,
                "{Patients_groupBy(orderby:[{_count:DESC}],limit:1){_count samples{type{name}}}}")
            .get(GROUP_BY_PATIENTS);
    assertEquals(1, first.size());
    assertEquals("tumour", first.at("/0/samples/type/name").asText());
    JsonNode second =
        execute(
                patientsGraphql,
                "{Patients_groupBy(orderby:[{_count:DESC}],limit:1,offset:1){_count samples{type{name}}}}")
            .get(GROUP_BY_PATIENTS);
    assertEquals(1, second.size());
    assertEquals("normal", second.at("/0/samples/type/name").asText());
  }

  @Test
  void nestedOrderbyAndSearch_orderGroupsAndSelectBaseRows() throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Patients_groupBy(orderby:[{samples:{type:{name:DESC}}}]){samples{type{name}}}}")
            .get(GROUP_BY_PATIENTS);
    assertEquals("tumour", groups.at("/0/samples/type/name").asText());
    assertEquals("normal", groups.at("/1/samples/type/name").asText());
    assertTrue(isNothing(groups.at("/2/samples")));

    JsonNode searched =
        execute(patientsGraphql, "{Patients_groupBy(search:\"P1\"){_count}}")
            .get(GROUP_BY_PATIENTS);
    assertEquals(1, searched.at("/0/_count").asInt());
  }

  @Test
  void filterThroughRefToRefArrayWithTwoValues_countsEachBaseRowOnce() throws IOException {
    JsonNode result =
        execute(
            patientsGraphql,
            "{Visits_groupBy(filter:{client:{diagnoses:{name:{equals:[\"d1\",\"d2\"]}}}}){_count}}");
    assertEquals(3, result.at("/Visits_groupBy/0/_count").asInt());
    assertEquals(1, result.get("Visits_groupBy").size());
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
  void aText_isNoFieldOfTheBaseTable_andALabelOfALinkedRow() throws IOException {
    assertFalse(dimensionFields(dimsGraphql, "Countries_groupBy").contains(NAME));
    JsonNode ages = execute(dimsGraphql, "{Authors_groupBy{_count age}}").get(AUTHORS_GROUP_BY);
    Map<String, Integer> counts = new HashMap<>();
    ages.forEach(group -> counts.put(group.path("age").asText(), group.get(COUNT).asInt()));
    assertEquals(Map.of("40", 1, "50", 1, "", 1), counts);
    JsonNode labelled =
        execute(dimsGraphql, "{Authors_groupBy{_count country{name}}}").get(AUTHORS_GROUP_BY);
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
        execute(dimsGraphql, "{Authors_groupBy{_count country{name}}}").get(AUTHORS_GROUP_BY);
    assertEquals(3, groups.size());
    assertEquals("Georgia", groups.at("/0/country/name").asText());
    assertEquals("Georgia", groups.at("/1/country/name").asText());
    assertEquals(1, groups.at("/0/_count").asInt());
    assertEquals(1, groups.at("/1/_count").asInt());
    assertTrue(isNothing(groups.at("/2/country")));
  }

  @Test
  void noListRowsAndAListRowWithoutValue_areDifferentGroups() throws IOException {
    JsonNode groups =
        execute(dimsGraphql, "{Authors_groupBy{_count books{kind{name}}}}").get(AUTHORS_GROUP_BY);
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
    JsonNode statuses =
        execute(dimsGraphql, "{Authors_groupBy{_count status}}").get(AUTHORS_GROUP_BY);
    assertEquals(3, statuses.size());
    assertEquals("active", statuses.at("/0/status").asText());
    assertEquals("retired", statuses.at("/1/status").asText());
    assertTrue(isNothing(statuses.at("/2/status")));

    JsonNode alive = execute(dimsGraphql, "{Authors_groupBy{_count alive}}").get(AUTHORS_GROUP_BY);
    assertEquals(3, alive.size());
    assertFalse(alive.at("/0/alive").asBoolean());
    assertTrue(alive.at("/1/alive").asBoolean());

    JsonNode years =
        execute(dimsGraphql, "{Authors_groupBy{_count born{name label}}}").get(AUTHORS_GROUP_BY);
    assertEquals(2, years.size());
    assertEquals(2, years.at("/0/_count").asInt());
    assertEquals("2001-01-01,2002-01-01", years.at("/0/born/name").asText());
    assertEquals("2001", years.at("/0/born/label").asText());
    assertEquals("2003", years.at("/1/born/label").asText());

    JsonNode tags = execute(dimsGraphql, "{Authors_groupBy{_count tags}}").get(AUTHORS_GROUP_BY);
    assertEquals(3, tags.size());
    assertEquals(2, tags.at("/0/_count").asInt());
    assertEquals("a", tags.at("/0/tags").asText());
    assertEquals(1, tags.at("/1/_count").asInt());
    assertEquals("b", tags.at("/1/tags").asText());
  }

  @Test
  void binnedNumberColumns_answerNameAndLabel_andColumnWithoutBinsItsValue() throws IOException {
    JsonNode types =
        execute(dimsGraphql, "{__type(name:\"Authors_groupBy\"){fields{name type{name}}}}")
            .get("__type")
            .get("fields");
    for (String bin : List.of("weight", "rank", "visits", "born")) {
      assertEquals("GroupByGroup", fieldType(types, bin), bin);
    }
    assertEquals("Int", fieldType(types, "age"));

    JsonNode weights =
        execute(dimsGraphql, "{Authors_groupBy{_count weight{name label}}}").get(AUTHORS_GROUP_BY);
    assertEquals(3, weights.size());
    assertEquals(",60.5", weights.at("/0/weight/name").asText());
    assertEquals("under 60.5", weights.at("/0/weight/label").asText());
    assertEquals("60.5,", weights.at("/1/weight/name").asText());
    assertEquals("60.5 and over", weights.at("/1/weight/label").asText());
    assertTrue(isNothing(weights.at("/2/weight")));
  }

  @Test
  void inBin_takesTheNamesOfBins_inEveryTableQuery() throws IOException {
    String heavy = "(filter:{weight:{in_bin:[\"60.5,\"]}})";
    JsonNode result =
        execute(
            dimsGraphql,
            "{Authors_groupBy%1$s{_count} Authors_agg%1$s{count} Authors%1$s{weight}}"
                .formatted(heavy));
    int count = result.at("/Authors_groupBy/0/_count").asInt();
    assertEquals(1, count);
    assertEquals(count, result.at("/Authors_agg/count").asInt());
    assertEquals(count, result.get(AUTHORS).size());
  }

  @Test
  void by_takesIncludingParents_andAnswersTheParentAndTheDefinitionOfATerm() throws IOException {
    JsonNode result =
        execute(
            filterGraphql,
            "{Participants_groupBy{_count"
                + " d:_by(path:\"diagnoses\",includingParents:true){name p:parent definition}}}");
    assertEquals(
        "[{\"_count\":1,\"d\":{\"name\":\"arrhythmia\",\"p\":\"cardio\"}},"
            + "{\"_count\":3,\"d\":{\"name\":\"cardio\"}},"
            + "{\"_count\":2,\"d\":{\"name\":\"diabetes\"}},"
            + "{\"_count\":2,\"d\":{\"name\":\"hypertension\",\"p\":\"cardio\"}},"
            + "{\"_count\":1}]",
        result.get(PARTICIPANTS_GROUP_BY).toString());
  }

  @Test
  void by_takesAParent_andAnswersOnlyItsChildren() throws IOException {
    JsonNode result =
        execute(
            filterGraphql,
            "{Participants_groupBy{_count d:_by(path:\"diagnoses\",parent:\"cardio\"){name}}}");
    assertEquals(
        "[{\"_count\":1,\"d\":{\"name\":\"arrhythmia\"}},"
            + "{\"_count\":2,\"d\":{\"name\":\"hypertension\"}}]",
        result.get(PARTICIPANTS_GROUP_BY).toString());
  }

  @Test
  void by_takesPathsWithIdentifiers_andFollowsTheFilterOfTheQuery() throws IOException {
    JsonNode result =
        execute(
            patientsGraphql,
            "{Patients_groupBy{_count"
                + " types:_by(path:\"samples.type\"){name label}"
                + " assays:_by(path:\"samples.aliquots.assay\"){name}}"
                + " limited:Patients_groupBy(filter:{samples:{type:{name:{equals:\"normal\"}}}})"
                + "{_count types:_by(path:\"samples.type\"){name}}"
                + " selected:Patients_groupBy(filter:{_and:[{samples:{type:{name:{equals:\"normal\"}}}}]})"
                + "{_count types:_by(path:\"samples.type\"){name}}"
                + " Samples_groupBy{sampleTypes:_by(path:[\"type\"]){name} patient{_count}}}");
    assertEquals(
        "[{\"_count\":1,\"types\":{\"name\":\"normal\",\"label\":\"normal\"},\"assays\":{\"name\":\"a\"}},"
            + "{\"_count\":1,\"types\":{\"name\":\"normal\",\"label\":\"normal\"},\"assays\":{\"name\":\"b\"}},"
            + "{\"_count\":2,\"types\":{\"name\":\"tumour\",\"label\":\"tumour\"},\"assays\":{\"name\":\"a\"}},"
            + "{\"_count\":1,\"types\":{\"name\":\"tumour\",\"label\":\"tumour\"},\"assays\":{\"name\":\"b\"}},"
            + "{\"_count\":1,\"types\":{\"name\":\"tumour\",\"label\":\"tumour\"}},"
            + "{\"_count\":1}]",
        result.get(GROUP_BY_PATIENTS).toString());
    assertEquals(
        "[{\"_count\":1,\"types\":{\"name\":\"normal\"}}]", result.get("limited").toString());
    assertEquals(
        "[{\"_count\":1,\"types\":{\"name\":\"normal\"}},"
            + "{\"_count\":1,\"types\":{\"name\":\"tumour\"}}]",
        result.get("selected").toString());
    assertEquals(3, result.at("/Samples_groupBy/1/patient/_count").asInt());

    JsonNode shared =
        execute(
            filterGraphql,
            "{Participants_groupBy{_count"
                + " either:_by(path:[\"interests\",\"records.instrument\"]){name}}"
                + " top:Participants_groupBy{_count d:_by(path:\"diagnoses\",level:1){name}}}");
    assertEquals(
        "[{\"_count\":2,\"either\":{\"name\":\"BMI\"}},"
            + "{\"_count\":2,\"either\":{\"name\":\"BP\"}},{\"_count\":1}]",
        shared.get(PARTICIPANTS_GROUP_BY).toString());
    assertEquals(3, shared.at("/top/0/_count").asInt());
    assertEquals("cardio", shared.at("/top/0/d/name").asText());
  }

  @Test
  void by_takesNamedGroupsAndBreaks() throws IOException {
    JsonNode result =
        execute(
            patientsGraphql,
            "{Patients_groupBy{_count kind:_by(path:\"samples.type\", groups:["
                + "{name:\"cancer\",values:[\"tumour\"]},"
                + "{name:\"none\",values:[null]}]){name label}}}");
    assertEquals(
        "[{\"_count\":3,\"kind\":{\"name\":\"cancer\",\"label\":\"cancer\"}},"
            + "{\"_count\":1,\"kind\":{\"name\":\"none\",\"label\":\"none\"}},"
            + "{\"_count\":1,\"kind\":{\"name\":\"normal\",\"label\":\"normal\"}}]",
        result.get(GROUP_BY_PATIENTS).toString());

    JsonNode weights =
        execute(
            aggregatesGraphql,
            "{Participants_groupBy{_count weight:_by(path:\"weight\", breaks:[\"75\"]){name}}}");
    assertEquals(
        "[{\"_count\":2,\"weight\":{\"name\":\",75\"}},"
            + "{\"_count\":1,\"weight\":{\"name\":\"75,\"}},{\"_count\":1}]",
        weights.get(PARTICIPANTS_GROUP_BY).toString());
  }

  @Test
  void by_refusesAWrongPathOrArgument_andNamesIt() {
    Map<String, String> messages =
        Map.of(
            "path:\"samples.mutatons.gene\"",
            "samples.mutatons.gene: Samples has no column mutatons",
            "path:\"samples.sampleId\"",
            "Use an ontology or an enum",
            "path:[]",
            "needs at least one path",
            "level:1",
            "Missing field argument 'path'");
    messages.forEach(
        (arguments, message) -> {
          MolgenisException exception =
              assertThrows(
                  MolgenisException.class,
                  () ->
                      execute(
                          patientsGraphql,
                          "{Patients_groupBy{_count d:_by(" + arguments + "){name}}}"));
          assertTrue(exception.getMessage().contains(message), exception.getMessage());
        });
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
        execute(filterGraphql, "{Participants_groupBy{_count diagnoses(level:1){name}}}")
            .get(PARTICIPANTS_GROUP_BY);
    assertEquals(3, top.size());
    assertDiagnosisGroup(top.get(0), "cardio", 3);
    assertDiagnosisGroup(top.get(1), "diabetes", 2);
    assertDiagnosisGroup(top.get(2), null, 1);

    assertThrows(
        MolgenisException.class,
        () -> execute(dimsGraphql, "{Authors_groupBy{_count country(level:1){name}}}"));
    assertThrows(
        MolgenisException.class,
        () -> execute(filterGraphql, "{Participants_groupBy{diagnoses(level:0){name}}}"));
  }

  @Test
  void levelOnAnOntology_offersOnlyTheLabelsOfTheAncestor() {
    assertThrows(
        MolgenisException.class,
        () ->
            execute(
                filterGraphql,
                "{Participants_groupBy{_count diagnoses(level:1){name parent{name}}}}"));
  }

  private static String groupByTimeoutAs(String user, int seconds) throws IOException {
    try {
      database.setActiveUser(new Username(user));
      GraphqlExecutor executor = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));
      return execute(executor, "{Patients_groupBy(timeout:" + seconds + "){_count}}").toString();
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
    String expected = "{\"Patients_groupBy\":[{\"_count\":4}]}";
    assertEquals(expected, groupByTimeoutAs(TIMEOUT_VIEWER, 5));
    String viewerRefused = groupByTimeoutAs(TIMEOUT_VIEWER, 60);
    assertTrue(
        viewerRefused.startsWith("REFUSED") && viewerRefused.contains("Manager"), viewerRefused);
    assertEquals(expected, groupByTimeoutAs(TIMEOUT_MANAGER, 60));
    String aboveMaximum = groupByTimeoutAs(TIMEOUT_MANAGER, 601);
    assertTrue(aboveMaximum.startsWith("REFUSED") && aboveMaximum.contains("600"), aboveMaximum);
  }

  @Test
  void groupedCountThatTimesOut_namesTheLimitOfTheTimeoutArgument() throws Exception {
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
                        "{Patients_groupBy(timeout:2){_count}}"));
        assertTrue(
            exception.getMessage().contains("did not finish within 2 seconds"),
            exception.getMessage());
        assertTrue(
            exception
                .getMessage()
                .contains(
                    "A Manager of the schema or an admin can run the grouped count with a longer time"),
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
  void roleWithoutAnyAggregateLevel_hasNoGroupedCountField() throws IOException {
    JsonNode viewerSchemaFields =
        execute(patientsGraphql, "{__schema{queryType{fields{name}}}}")
            .at("/__schema/queryType/fields");
    assertTrue(containsField(viewerSchemaFields, GROUP_BY_PATIENTS));

    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.createRole(NO_LEVEL_ROLE);
    schema.addMember(new Username(COUNTER), NO_LEVEL_ROLE);
    try {
      database.setActiveUser(new Username(COUNTER));
      GraphqlExecutor counter = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));
      JsonNode counterFields =
          execute(counter, "{__schema{queryType{fields{name}}}}").at("/__schema/queryType/fields");
      assertFalse(containsField(counterFields, GROUP_BY_PATIENTS));
      assertThrows(MolgenisException.class, () -> execute(counter, "{Patients_groupBy{_count}}"));
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void listsAtTwoDepths_countEachPatientSampleAndAliquotOncePerGroup() throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Patients_groupBy{_count samples{_count aliquots{assay _count}}}}")
            .get(GROUP_BY_PATIENTS);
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
  void countedRefTableWithoutDimensions_countsDistinctReferencedRows() throws IOException {
    JsonNode samples =
        execute(patientsGraphql, "{Samples_groupBy{_count patient{_count}}}")
            .get("Samples_groupBy");
    assertEquals(1, samples.size());
    assertEquals(5, samples.at("/0/_count").asInt());
    assertEquals(3, samples.at("/0/patient/_count").asInt());

    JsonNode aliquots =
        execute(patientsGraphql, "{Aliquots_groupBy{_count sample{_count}}}")
            .get("Aliquots_groupBy");
    assertEquals(4, aliquots.at("/0/_count").asInt());
    assertEquals(3, aliquots.at("/0/sample/_count").asInt());
  }

  @Test
  void namesNearTheIdentifierLimitAtDepthThree_stillCountCorrectly() throws IOException {
    String query =
        "{%s_groupBy{_count %s{%s{%s{%s %s}}}}}"
            .formatted(
                longName("Base", 31),
                longName("linkone", 63),
                longName("linktwo", 63),
                longName("linkthree", 63),
                longName("enumone", 63),
                longName("enumtwo", 63));
    JsonNode groups = execute(longNamesGraphql, query).get(longName("Base", 31) + "_groupBy");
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
  void anAlias_namesTheFieldInTheAnswer_andOrderbyTakesTheFieldName() throws IOException {
    assertEquals(
        "[{'n':3,'s':{'t':{'name':'tumour'},'n':4,'m':4}},"
            + "{'n':1,'s':{'t':{'name':'normal'},'n':1,'m':1}},{'n':1}]",
        patientGroups(
            "{Patients_groupBy(orderby:[{samples:{type:{name:DESC}}}])"
                + "{n:_count s:samples{t:type{name} n:_count m:_count}}}"));
    assertEquals(
        "[{'s':{'type':{'name':'tumour'}}},{'s':{'type':{'name':'normal'}}},{}]",
        patientGroups("{Patients_groupBy(orderby:[{_count:DESC}]){s:samples{type{name}}}}"));
  }

  @Test
  void orderbyAFieldThatTheGroupedCountDoesNotSelect_isRefusedByName() {
    MolgenisException refused =
        assertThrows(
            MolgenisException.class,
            () -> patientGroups("{Patients_groupBy(orderby:[{samples:{_count:DESC}}]){_count}}"));
    assertTrue(refused.getMessage().contains(SAMPLES), refused.getMessage());
  }

  private static String patientGroups(String query) throws IOException {
    return execute(patientsGraphql, query).get(GROUP_BY_PATIENTS).toString().replace('"', '\'');
  }

  @Test
  void orderbyCountWithoutSelectingIt_andNullLimitAndOffset_work() throws IOException {
    JsonNode groups =
        execute(
                patientsGraphql,
                "{Patients_groupBy(orderby:[{_count:DESC}],limit:null,offset:null){samples{type{name}}}}")
            .get(GROUP_BY_PATIENTS);
    assertEquals(3, groups.size());
    assertEquals("tumour", groups.at("/0/samples/type/name").asText());
  }

  @Test
  void datetimeArrayYear_keepsTheTimePart() throws IOException {
    JsonNode groups =
        execute(dimsGraphql, "{Authors_groupBy{_count ats{name label}}}").get(AUTHORS_GROUP_BY);
    assertEquals("2001-01-01T00:00:00,2002-01-01T00:00:00", groups.at("/0/ats/name").asText());
    assertEquals("2001", groups.at("/0/ats/label").asText());
  }

  @Test
  void crossSchemaLinkWithOnlyCountInTheLinkedSchema_offersNoKeyAndNoLabel() throws IOException {
    Schema linked = database.getSchema(SCHEMA_NAME_CROSS_1);
    Schema base = database.getSchema(SCHEMA_NAME_CROSS_2);
    linked.addMember(new Username(CROSS_USER), "Count");
    base.addMember(new Username(CROSS_USER), "Viewer");
    try {
      database.setActiveUser(new Username(CROSS_USER));
      GraphqlExecutor user = new GraphqlExecutor(database.getSchema(SCHEMA_NAME_CROSS_2));
      List<String> fields = fieldNames(user, "Child_groupBy");
      assertTrue(fields.contains(COUNT));
      assertTrue(fields.contains("parent"));
      String parentType = linkTypeName(user, "Child_groupBy", "parent");
      List<String> parentFields = dimensionFields(user, parentType);
      assertEquals(List.of("mg_draft"), parentFields);
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void crossSchemaLinkWithOnlyExistsInTheLinkedSchema_offersNoCount_andOrdersByItsBooleans()
      throws IOException {
    database.getSchema(SCHEMA_NAME_CROSS_1).addMember(new Username(CROSS_USER), "Exists");
    database.getSchema(SCHEMA_NAME_CROSS_2).addMember(new Username(CROSS_USER), "Viewer");
    asUser(
        SCHEMA_NAME_CROSS_2,
        CROSS_USER,
        graphql -> {
          assertTrue(
              execute(graphql, "{Child_groupBy{_count parent{_exists}}}")
                  .at("/Child_groupBy/0/parent/_exists")
                  .asBoolean());
          assertRefused(graphql, "{Child_groupBy{parent{_count}}}");
          assertNotNull(
              execute(
                  graphql,
                  "{Child_groupBy(orderby:[{parent:{mg_draft:ASC}}]){_exists parent{mg_draft}}}"));
          for (JsonNode type :
              execute(graphql, "{__schema{types{name kind inputFields{name}}}}")
                  .at("/__schema/types")) {
            assertFalse(
                "INPUT_OBJECT".equals(type.get("kind").asText())
                    && type.get(NAME).asText().contains("_groupBy")
                    && type.path("inputFields").isEmpty(),
                type.toString());
          }
        });
  }

  @Test
  void tableLevelSelectOnTheBaseTableOnly_hidesLinkToTableWithoutSelect() throws IOException {
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.createRole(BASE_TABLE_ONLY_ROLE);
    schema.grant(BASE_TABLE_ONLY_ROLE, new TablePermission(PATIENTS).select(true));
    schema.addMember(new Username(BASE_TABLE_READER), BASE_TABLE_ONLY_ROLE);
    try {
      database.setActiveUser(new Username(BASE_TABLE_READER));
      GraphqlExecutor reader = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));
      List<String> fields = fieldNames(reader, GROUP_BY_PATIENTS);
      assertTrue(fields.contains(COUNT));
      assertFalse(fields.contains(SAMPLES));
      assertEquals(1, execute(reader, "{Patients_groupBy{_count}}").get(GROUP_BY_PATIENTS).size());
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void crossSchemaRefAndRefArray_groupByTheReferencedRow() throws IOException {
    JsonNode parents =
        execute(crossSchemaGraphql, "{Child_groupBy{_count parent{name}}}").get("Child_groupBy");
    assertEquals(1, parents.size());
    assertEquals("parent1", parents.at("/0/parent/name").asText());

    JsonNode species =
        execute(crossSchemaGraphql, "{PetLover_groupBy{_count pets{species}}}")
            .get("PetLover_groupBy");
    assertEquals(2, species.size());
    assertEquals("cat", species.at("/0/pets/species").asText());
    assertEquals(1, species.at("/0/_count").asInt());
    assertEquals("dog", species.at("/1/pets/species").asText());
    assertEquals(1, species.at("/1/_count").asInt());
  }

  private static final String SCHEMA_NAME_ROLES = SCHEMA_NAME + "_roles";
  private static final String ANIMALS = "Animals";
  private static final String ANIMALS_GROUP_BY = "Animals_groupBy";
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
  private static final String USER_ANIMALS_ONLY = "TestGraphqlGroupByAnimalsOnlyUser";
  private static final String SCHEMA_NAME_KEYS = SCHEMA_NAME + "_keys";
  private static final String KEYS_READER = "KeysReader";
  private static final String USER_KEYS = "TestGraphqlGroupByKeysUser";
  private static final String USER_COUNT_ROUNDS = "TestGraphqlGroupByCountRoundsUser";
  private static final String ANIMALS_READER = "AnimalsReader";
  private static final String KIND = "kind";
  private static final String EXISTS = "_exists";
  private static final String RANGE = "_range";
  private static final String SUM = "_sum";
  private static final String AVG = "_avg";
  private static final String USER_EXISTS = "TestGraphqlGroupByExistsUser";
  private static final String USER_RANGE = "TestGraphqlGroupByRangeUser";
  private static final String USER_AGGREGATOR = "TestGraphqlGroupByAggregatorUser";
  private static final String USER_COUNT = "TestGraphqlGroupByCountUser";
  private static final String USER_VIEWER = "TestGraphqlGroupByViewerUser";
  private static final String USER_COUNT_ANIMALS = "TestGraphqlGroupByCountAnimalsUser";
  private static final String USER_COUNT_VISITS = "TestGraphqlGroupByCountVisitsUser";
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
            column(AGE).setType(INT).setGroupBreaks("5", "10"),
            column(HERD_COUNT).setType(ENUM).setAllowedValues("small", "large"),
            column(DIAGNOSIS).setType(ONTOLOGY).setRefTable(DIAGNOSES),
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
    schema.addMember(new Username(USER_COUNT_ANIMALS), "Count");
    schema.addMember(new Username(USER_COUNT_ANIMALS), ANIMALS_READER);
    schema.addMember(new Username(USER_COUNT_VISITS), "Count");
    schema.addMember(new Username(USER_COUNT_VISITS), VISITS_READER);
    schema.addMember(new Username(USER_ANIMALS_ONLY), ANIMALS_READER);
    createKeysSchema();
    schema.addMember(new Username(USER_COUNT_ROUNDS), "Count");
    schema.addMember(new Username(USER_COUNT_ROUNDS), ROUNDS_READER);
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
    schema.addMember(new Username(USER_KEYS), "Count");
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

  @Test
  void existsRole_getsGroupsWithoutACount() throws IOException {
    asUser(
        USER_EXISTS,
        graphql -> {
          JsonNode groups =
              execute(graphql, "{Animals_groupBy{_exists kind}}").get(ANIMALS_GROUP_BY);
          assertEquals(4, groups.size());
          groups.forEach(group -> assertTrue(group.get(EXISTS).asBoolean()));
          List<String> fields = fieldNames(graphql, ANIMALS_GROUP_BY);
          for (String number : List.of(COUNT, RANGE, SUM, AVG, "_min", "_max")) {
            assertFalse(fields.contains(number), number);
          }
          assertRefused(
              graphql,
              "{Animals_groupBy{_count}}",
              "{Animals_groupBy(orderby:[{_count:ASC}]){_exists kind}}");
        });
  }

  @Test
  void countAndViewerRoles_getTheirDimensions_andCountGroupsByAnEnumToo() throws IOException {
    for (String user : List.of(USER_COUNT, USER_VIEWER)) {
      boolean viewer = USER_VIEWER.equals(user);
      asUser(
          user,
          graphql -> {
            assertDimension(graphql, true, "diagnosis{name}");
            assertEquals(
                4, execute(graphql, "{Animals_groupBy{_count kind}}").get(ANIMALS_GROUP_BY).size());
            assertDimension(graphql, viewer, "visits{reason}");
          });
    }
  }

  private static void assertDimension(GraphqlExecutor graphql, boolean allowed, String dimension)
      throws IOException {
    String groupBy = "{Animals_groupBy{_count " + dimension + "}}";
    if (allowed) {
      assertFalse(execute(graphql, groupBy).get(ANIMALS_GROUP_BY).isEmpty(), groupBy);
    } else {
      assertRefused(graphql, groupBy);
    }
  }

  @Test
  void aggregatorRole_getsTheFieldsOfCount_andSeesCountsRoundedUpToTens() throws IOException {
    List<List<String>> fields = new ArrayList<>();
    for (String user : List.of(USER_COUNT, USER_AGGREGATOR, USER_RANGE)) {
      asUser(user, graphql -> fields.add(fieldNames(graphql, ANIMALS_GROUP_BY)));
    }
    assertEquals(fields.get(0), fields.get(1));
    assertEquals(fields.get(0), fields.get(2));
    asUser(
        USER_AGGREGATOR,
        graphql -> {
          Map<String, JsonNode> groups =
              byKind(execute(graphql, "{Animals_groupBy{kind _count}}").get(ANIMALS_GROUP_BY));
          assertEquals(10, groups.get(CAT).get(COUNT).asInt());
          assertEquals(20, groups.get(BIRD).get(COUNT).asInt());
        });
  }

  @Test
  void countRole_getsCountsWithoutSumAndAverage() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          List<String> fields = fieldNames(graphql, ANIMALS_GROUP_BY);
          assertTrue(fields.containsAll(List.of(EXISTS, RANGE, COUNT)), fields.toString());
          for (String number : List.of(SUM, AVG, "_min", "_max", "weight")) {
            assertFalse(fields.contains(number), number);
          }
        });
  }

  @Test
  void viewerRole_getsMinimumsAndMaximums_andGroupsByANumber() throws IOException {
    asUser(
        USER_VIEWER,
        graphql -> {
          JsonNode total =
              execute(
                  graphql,
                  "{Animals_groupBy{_min{weight} _max{weight}} Animals_agg{min{weight} max{weight}}}");
          for (String function : List.of("min", "max")) {
            assertEquals(
                total.at("/Animals_agg/" + function), total.at("/Animals_groupBy/0/_" + function));
          }
          assertDimension(graphql, true, "weight");
          assertFalse(fieldNames(graphql, ANIMALS_GROUP_BY).contains("nickname"));
        });
  }

  @Test
  void viewerRole_getsExactNumbersForEveryGroup() throws IOException {
    asUser(
        USER_VIEWER,
        graphql -> {
          Map<String, JsonNode> groups =
              byKind(
                  execute(
                          graphql,
                          "{Animals_groupBy(orderby:[{_count:DESC}]){kind _count _sum{weight}"
                              + " _avg{weight}}}")
                      .get(ANIMALS_GROUP_BY));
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

  @Test
  void search_needsViewer() throws IOException {
    String search = "{Animals_groupBy(search:\"name-cat1\"){_count}}";
    asUser(
        USER_COUNT,
        graphql -> {
          assertFalse(argumentNames(graphql, ANIMALS_GROUP_BY).contains(SEARCH_ARGUMENT));
          assertRefused(graphql, search);
        });
    asUser(
        USER_VIEWER,
        graphql -> {
          assertTrue(argumentNames(graphql, ANIMALS_GROUP_BY).contains(SEARCH_ARGUMENT));
          assertEquals(1, execute(graphql, search).at("/Animals_groupBy/0/_count").asInt());
        });
  }

  @Test
  void viewerRole_groupsBaseRowsByAValueOfALinkedTableWithExactCounts() throws IOException {
    asUser(
        USER_VIEWER,
        graphql -> {
          JsonNode groups =
              execute(graphql, "{Animals_groupBy{_count visits{urgency _count}}}")
                  .get(ANIMALS_GROUP_BY);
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
  void countRole_offersALinkToADataTable_andNoLabel() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          List<String> visits = fieldNames(graphql, "Visits_groupBy");
          assertFalse(visits.contains("id"));
          assertFalse(visits.contains("reason"));
          assertTrue(visits.contains("animal"));
          assertRefused(
              graphql,
              "{Animals_groupBy{_count visits{reason}}}",
              "{Visits_groupBy{_count animal{name}}}");
        });
  }

  @Test
  void aRefToATableAtCount_offersNoKeyAndNoLabel() throws IOException {
    asUser(
        USER_COUNT_VISITS,
        graphql -> {
          String animal = linkTypeName(graphql, "Visits_groupBy", "animal");
          assertEquals(
              List.of(KIND, AGE, HERD_COUNT, DIAGNOSIS, "visits", "mg_draft"),
              dimensionFields(graphql, animal));
          assertTrue(fieldNames(graphql, animal).contains(COUNT));
          assertFalse(fieldNames(graphql, animal).contains(SUM));
          assertRefused(
              graphql,
              "{Visits_groupBy{_count animal{id name}}}",
              "{Visits_groupBy{_count animal{nickname}}}");
          JsonNode groups =
              execute(graphql, "{Visits_groupBy{_count animal{diagnosis{name}}}}")
                  .get("Visits_groupBy");
          assertEquals(2, groups.size());
          assertEquals(17, groups.at("/0/_count").asInt());
          assertEquals(4, groups.at("/1/_count").asInt());
        });
  }

  private static void assertRefused(GraphqlExecutor graphql, String... queries) {
    for (String query : queries) {
      assertThrows(MolgenisException.class, () -> execute(graphql, query), query);
    }
  }

  @Test
  void searchInAFilter_needsViewerOnTheTableItSearches() throws IOException {
    String base = "{Animals_groupBy(filter:{_search:\"name-cat1\"}){_count}}";
    String linked = "{Animals_groupBy(filter:{visits:{_search:\"reason-cat1\"}}){_count}}";
    String list = "{Animals_groupBy{visits(filter:{_search:\"reason-cat1\"}){_count}}}";
    asUser(
        USER_VIEWER,
        graphql -> {
          assertEquals(1, execute(graphql, base).at("/Animals_groupBy/0/_count").asInt());
          assertFalse(isNothing(execute(graphql, linked).at("/Animals_groupBy/0/_count")));
          assertFalse(isNothing(execute(graphql, list).at("/Animals_groupBy/0/visits/_count")));
        });
    asUser(
        USER_COUNT_ANIMALS,
        graphql -> {
          assertEquals(1, execute(graphql, base).at("/Animals_groupBy/0/_count").asInt());
          assertRefused(graphql, linked, list);
        });
    asUser(USER_COUNT, graphql -> assertRefused(graphql, base, linked));
  }

  @Test
  void aRefbackToATableAtCount_offersItsCountsAndEnums_andNoKey() throws IOException {
    asUser(
        USER_COUNT_ANIMALS,
        graphql -> {
          assertEquals(
              List.of("animal", URGENCY, "mg_draft"),
              dimensionFields(graphql, linkTypeName(graphql, ANIMALS_GROUP_BY, "visits")));
          assertRefused(
              graphql,
              "{Animals_groupBy{visits{id _exists}}}",
              "{Animals_groupBy{visits{reason}}}");
          JsonNode byUrgency =
              execute(graphql, "{Animals_groupBy{_count visits{urgency}}}").get(ANIMALS_GROUP_BY);
          assertEquals(3, byUrgency.size());
          assertEquals(18, byUrgency.at("/0/_count").asInt());
          JsonNode total =
              execute(graphql, "{Animals_groupBy{_count visits{_count}}}").get(ANIMALS_GROUP_BY);
          assertEquals(1, total.size());
          assertEquals(54, total.at("/0/_count").asInt());
          assertEquals(21, total.at("/0/visits/_count").asInt());
        });
  }

  @Test
  void aRefArrayToATableAtCount_offersNoKeyAndNoLabel() throws IOException {
    asUser(
        USER_COUNT_ROUNDS,
        graphql -> {
          List<String> animals =
              dimensionFields(graphql, linkTypeName(graphql, "Rounds_groupBy", "animals"));
          assertEquals(List.of(KIND, AGE, HERD_COUNT, DIAGNOSIS, "visits", "mg_draft"), animals);
          assertRefused(
              graphql,
              "{Rounds_groupBy{animals{id name}}}",
              "{Rounds_groupBy{animals{id kind}}}",
              "{Rounds_groupBy{animals{id diagnosis{name}}}}");
        });
  }

  @Test
  void aSumOfABinnedColumn_takesTheExactValues() throws IOException {
    asUser(
        USER_VIEWER,
        graphql ->
            assertEquals(
                490,
                execute(graphql, "{Animals_groupBy{_sum{age}}}")
                    .at("/Animals_groupBy/0/_sum/age")
                    .asInt()));
  }

  @Test
  void aFilter_takesAnyColumnAtViewer_andAnEnumAtCount() throws IOException {
    String cats = "{Animals_groupBy(filter:{kind:{equals:\"cat\"}}){_count}}";
    String oneFish = "{Animals_groupBy(filter:{id:{equals:\"fish5\"}}){_count}}";
    String fishOfFive =
        "{Animals_groupBy(filter:{age:{equals:5}, kind:{equals:\"fish\"}}){_count}}";
    asUser(
        USER_COUNT,
        graphql -> {
          assertEquals(3, execute(graphql, cats).at("/Animals_groupBy/0/_count").asInt());
          assertRefused(graphql, oneFish, fishOfFive);
        });
    asUser(
        USER_VIEWER,
        graphql -> {
          assertEquals(3, execute(graphql, cats).at("/Animals_groupBy/0/_count").asInt());
          assertEquals(1, execute(graphql, oneFish).at("/Animals_groupBy/0/_count").asInt());
          assertEquals(1, execute(graphql, fishOfFive).at("/Animals_groupBy/0/_count").asInt());
        });
  }

  @Test
  void aFilterOnALinkAtCount_needsViewerOnTheLinkedTable() throws IOException {
    String visited = "{Animals_groupBy(filter:{visits:{_is_null:false}}){_count}}";
    String visitReason =
        "{Animals_groupBy(filter:{visits:{reason:{like:\"reason-cat1\"}}}){_count}}";
    asUser(
        USER_COUNT_VISITS,
        graphql -> {
          assertEquals(18, execute(graphql, visited).at("/Animals_groupBy/0/_count").asInt());
          assertEquals(1, execute(graphql, visitReason).at("/Animals_groupBy/0/_count").asInt());
        });
    asUser(USER_COUNT, graphql -> assertRefused(graphql, visited, visitReason));
  }

  @Test
  void aFilterOnATableAtCount_takesItsEnum_andNoTextOrKey() throws IOException {
    asUser(
        USER_COUNT_VISITS,
        graphql -> {
          assertRefused(
              graphql,
              "{Visits_groupBy(filter:{animal:{kind:{equals:\"cat\"}}}){animal{id} _count}}",
              "{Visits_groupBy{animal(filter:{kind:{equals:\"cat\"}}){id} _count}}",
              "{Visits_groupBy(filter:{animal:{name:{equals:\"name-cat1\"}}}){_count}}",
              "{Visits_groupBy(filter:{animal:{id:{equals:\"cat1\"}}}){_count}}");
          assertEquals(
              6,
              execute(graphql, "{Visits_groupBy(filter:{animal:{kind:{equals:\"cat\"}}}){_count}}")
                  .at("/Visits_groupBy/0/_count")
                  .asInt());
          assertEquals(
              2,
              execute(graphql, "{Visits_groupBy(filter:{reason:{like:\"reason-cat1\"}}){_count}}")
                  .at("/Visits_groupBy/0/_count")
                  .asInt());
        });
  }

  @Test
  void isNullOnAList_selectsTheBaseRowsWithoutListRows() throws IOException {
    asUser(
        USER_VIEWER,
        graphql -> {
          JsonNode with =
              execute(graphql, "{Animals_groupBy(filter:{visits:{_is_null:false}}){kind _count}}")
                  .get(ANIMALS_GROUP_BY);
          assertEquals(3, with.size());
          JsonNode without =
              execute(graphql, "{Animals_groupBy(filter:{visits:{_is_null:true}}){kind _count}}")
                  .get(ANIMALS_GROUP_BY);
          assertEquals(2, without.size());
        });
  }

  @Test
  void filtersOnAnOntologyAnEnumAndABinnedColumn_combineWithADimensionOfALink() throws IOException {
    asUser(
        USER_VIEWER,
        graphql -> {
          JsonNode groups =
              execute(
                      graphql,
                      "{Animals_groupBy(filter:{kind:{equals:\"cat\"}, diagnosis:{_match_any_including_children:[\"flu\"]}}){_count visits{urgency _count}}}")
                  .get(ANIMALS_GROUP_BY);
          assertEquals(2, groups.size());
          assertEquals(ROUTINE, groups.at("/0/visits/urgency").asText());
          assertEquals(2, groups.at("/0/_count").asInt());
          assertEquals(2, groups.at("/0/visits/_count").asInt());
          assertEquals(URGENT, groups.at("/1/visits/urgency").asText());
          assertEquals(2, groups.at("/1/_count").asInt());
          JsonNode ranged =
              execute(graphql, "{Animals_groupBy(filter:{age:{between:[5,10]}}){_count kind}}")
                  .get(ANIMALS_GROUP_BY);
          assertEquals(3, ranged.size());
        });
  }

  @Test
  void aRangeOnABinnedColumn_includesBothEndsAtViewer_andIsRefusedAtCount() throws IOException {
    asUser(
        USER_VIEWER,
        graphql -> {
          assertEquals(6, fishInRange(graphql, "between", 5, 10));
          assertEquals(21, fishInRange(graphql, "not_between", 5, 10));
        });
    asUser(
        USER_COUNT,
        graphql ->
            assertRefused(graphql, "{Animals_groupBy(filter:{age:{between:[5,10]}}){_count}}"));
  }

  private static int fishInRange(GraphqlExecutor graphql, String operator, int from, Integer to)
      throws IOException {
    return execute(
            graphql,
            "{Animals_groupBy(filter:{kind:{equals:\"fish\"}, age:{"
                + operator
                + ":["
                + from
                + ","
                + to
                + "]}}){_count}}")
        .at("/Animals_groupBy/0/_count")
        .asInt();
  }

  @Test
  void aKeyOfATableAtCount_isNotOffered() throws IOException {
    try {
      database.setActiveUser(new Username(USER_KEYS));
      GraphqlExecutor graphql = new GraphqlExecutor(database.getSchema(SCHEMA_NAME_KEYS));
      assertEquals(
          List.of("mg_draft"),
          dimensionFields(graphql, linkTypeName(graphql, "Things_groupBy", "chip")));
      assertEquals(
          List.of("mg_draft"),
          dimensionFields(graphql, linkTypeName(graphql, "Pets_groupBy", "owner")));
      assertRefused(
          graphql, "{Things_groupBy{chip{code}}}", "{Pets_groupBy{owner{ownerId fullName}}}");
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void anOldQueryWithCount_getsTheErrorForAnUnknownField() {
    GraphqlExecutor graphql = new GraphqlExecutor(database.getSchema(SCHEMA_NAME));

    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () -> execute(graphql, "{Patients_groupBy{count diagnosis{name}}}"));

    assertTrue(
        exception.getMessage().contains("Field 'count' in type 'Patients_groupBy' is undefined"),
        exception.getMessage());
  }

  @Test
  void aFilterOnARefbackToATableWithoutARole_isNotOffered_inAnyQuery() throws IOException {
    asUser(
        USER_ANIMALS_ONLY,
        graphql -> {
          for (String filter : List.of("{_is_null:false}", "{reason:{equals:\"reason-cat1\"}}")) {
            for (String query :
                List.of(
                    "{Animals(filter:{visits:" + filter + "}){id}}",
                    "{Animals_agg(filter:{visits:" + filter + "}){count}}",
                    "{Animals_groupBy(filter:{visits:" + filter + "}){_count}}",
                    "{Animals_groupBy{visits{_count}}}")) {
              assertThrows(GraphqlException.class, () -> execute(graphql, query), query);
            }
          }
        });
    asUser(
        USER_COUNT_ANIMALS,
        graphql -> {
          for (String filter : List.of("{_is_null:false}", "{reason:{equals:\"reason-cat1\"}}")) {
            String query = "{Animals(filter:{visits:" + filter + "}){id}}";
            assertThrows(PermissionDeniedException.class, () -> execute(graphql, query), query);
          }
          String groupBy = "{Animals_groupBy(filter:{visits:{_is_null:false}}){_count}}";
          assertEquals(18, execute(graphql, groupBy).at("/Animals_groupBy/0/_count").asInt());
        });
  }

  @Test
  void isNullOnABinnedColumn_selectsBaseRows() throws IOException {
    asUser(
        USER_VIEWER,
        graphql -> {
          assertEquals(
              54,
              execute(graphql, "{Animals_groupBy(filter:{age:{is_null:false}}){_count}}")
                  .at("/Animals_groupBy/0/_count")
                  .asInt());
          assertNotNull(execute(graphql, "{Animals_groupBy(filter:{age:{is_null:true}}){_count}}"));
        });
  }

  @Test
  void aDimensionNamedLikeACount_isOrderable() throws IOException {
    asUser(
        USER_VIEWER,
        graphql -> {
          JsonNode descending =
              execute(graphql, "{Animals_groupBy(orderby:{herd_count:DESC}){herd_count _count}}")
                  .get(ANIMALS_GROUP_BY);
          JsonNode ascending =
              execute(graphql, "{Animals_groupBy(orderby:{herd_count:ASC}){herd_count _count}}")
                  .get(ANIMALS_GROUP_BY);
          assertEquals(2, descending.size());
          assertEquals(descending.at("/0/herd_count"), ascending.at("/1/herd_count"));
          assertNotEquals(descending.at("/0/herd_count"), descending.at("/1/herd_count"));
        });
  }

  private static final String SCHEMA_NAME_ONE = SCHEMA_NAME + "_one";
  private static final String ONE_THINGS_ROLE = "OneThings";
  private static final String ONE_VISITS_ROLE = "OneVisits";
  private static final String ONE_COUNT_VISITS = "TestGraphqlGroupByOneCountVisitsUser";
  private static final String ONE_VISITS_CLINICS_ROLE = "OneVisitsClinics";
  private static final String ONE_VIEWER_VISITS_CLINICS =
      "TestGraphqlGroupByOneViewerVisitsClinicsUser";
  private static final String ONE_VISITS_ANIMALS_ROLE = "OneVisitsAnimals";
  private static final String ONE_VISITS_ANIMALS = "TestGraphqlGroupByOneVisitsAnimalsUser";
  private static final String ONE_COUNT = "TestGraphqlGroupByOneCountUser";
  private static final String ONE_COUNT_THINGS = "TestGraphqlGroupByOneCountThingsUser";
  private static final String VISITS_FIELD = "visits";
  private static final String THINGS_GROUP_BY = "Things_groupBy";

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
        table("Days", column("day").setType(DATE).setPkey()),
        table("Sizes", column("size").setType(ENUM).setAllowedValues("small", "large").setPkey()),
        table("Codes", column("code").setType(INT).setPkey().setGroupBreaks("5", "10")),
        table(
            "Beasts",
            column("id").setPkey(),
            column(NAME),
            column(KIND).setType(ENUM).setAllowedValues(CAT, DOG),
            column("born").setType(DATE),
            column(AGE).setType(INT).setGroupBreaks("5", "10"),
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
    schema.createRole(ONE_VISITS_ROLE);
    schema.grant(ONE_VISITS_ROLE, new TablePermission(VISITS).select(true));
    schema.addMember(new Username(ONE_COUNT_VISITS), "Count");
    schema.addMember(new Username(ONE_COUNT_VISITS), ONE_VISITS_ROLE);
    schema.createRole(ONE_VISITS_CLINICS_ROLE);
    schema.grant(ONE_VISITS_CLINICS_ROLE, new TablePermission(VISITS).select(true));
    schema.grant(ONE_VISITS_CLINICS_ROLE, new TablePermission("Clinics").select(true));
    schema.addMember(new Username(ONE_VIEWER_VISITS_CLINICS), "Count");
    schema.addMember(new Username(ONE_VIEWER_VISITS_CLINICS), ONE_VISITS_CLINICS_ROLE);
    schema.createRole(ONE_VISITS_ANIMALS_ROLE);
    schema.grant(ONE_VISITS_ANIMALS_ROLE, new TablePermission(VISITS).select(true));
    schema.grant(ONE_VISITS_ANIMALS_ROLE, new TablePermission(ANIMALS).select(true));
    schema.addMember(new Username(ONE_VISITS_ANIMALS), "Count");
    schema.addMember(new Username(ONE_VISITS_ANIMALS), ONE_VISITS_ANIMALS_ROLE);
    schema.createRole(ONE_THINGS_ROLE);
    schema.grant(ONE_THINGS_ROLE, new TablePermission("Things").select(true));
    schema.addMember(new Username(ONE_COUNT_THINGS), "Count");
    schema.addMember(new Username(ONE_COUNT_THINGS), ONE_THINGS_ROLE);
    createOntologyEdgeSchema();
    createInheritanceAcrossSchemas();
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

  @Test
  void aLinkToATableAtCount_offersNoKeyWhateverItsType() throws IOException {
    asOneUser(
        ONE_COUNT_THINGS,
        graphql -> {
          for (String link : List.of("day", "size", "code")) {
            assertEquals(
                List.of("mg_draft"),
                dimensionFields(graphql, linkTypeName(graphql, THINGS_GROUP_BY, link)));
          }
          assertEquals(
              List.of(KIND, AGE, "neutered", "mg_draft"),
              dimensionFields(graphql, linkTypeName(graphql, THINGS_GROUP_BY, "beast")));
        });
  }

  @Test
  void aGroupByTheKeyOfALinkedTable_needsViewerOnThatTable() throws IOException {
    asOneUser(
        ONE_COUNT_VISITS,
        graphql ->
            assertRefused(
                graphql,
                "{Visits_groupBy{_count clinic{id}}}",
                "{Visits_groupBy{clinic{id region}}}",
                "{Visits_groupBy(filter:{clinic:{id:{equals:\"c1\"}}}){_count}}"));
    asOneUser(
        ONE_VISITS_ANIMALS,
        graphql -> {
          assertEquals(
              15,
              execute(graphql, "{Visits_groupBy{_count animal{id}}}").get("Visits_groupBy").size());
          assertRefused(graphql, "{Visits_groupBy{_count animal{id} clinic{id}}}");
        });
    asOneUser(
        ONE_VIEWER_VISITS_CLINICS,
        graphql -> {
          JsonNode byClinic =
              execute(graphql, "{Visits_groupBy{_count clinic{id}}}").get("Visits_groupBy");
          assertEquals(2, byClinic.size());
          assertEquals(3, byClinic.at("/0/_count").asInt());
          assertEquals(12, byClinic.at("/1/_count").asInt());
        });
  }

  private static final String SCHEMA_NAME_ONTO = SCHEMA_NAME + "_onto";
  private static final String SCHEMA_NAME_PARENT = SCHEMA_NAME + "_parent";
  private static final String SCHEMA_NAME_CHILD = SCHEMA_NAME + "_child";
  private static final String ONTO_COUNT = "TestGraphqlGroupByOntoCountUser";
  private static final String PARENT_COUNT_CHILD_VIEWER =
      "TestGraphqlGroupByParentCountChildViewerUser";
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
    schema.addMember(new Username(ONTO_COUNT), "Count");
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
    parent.addMember(new Username(PARENT_COUNT_CHILD_VIEWER), "Count");
    child.addMember(new Username(PARENT_COUNT_CHILD_VIEWER), "Viewer");
  }

  @Test
  void anOntologyTable_givesExactCountsPerAnyOfItsColumnsAtCount() throws IOException {
    asUser(
        USER_COUNT,
        graphql -> {
          JsonNode groups =
              execute(graphql, "{Animals_groupBy{_count diagnosis{name label}}}")
                  .get(ANIMALS_GROUP_BY);
          assertEquals(2, groups.size());
          assertEquals("Influenza", groups.at("/0/diagnosis/label").asText());
          assertEquals(50, groups.at("/0/_count").asInt());
          assertEquals(4, groups.at("/1/_count").asInt());
        });
  }

  @Test
  void anOntologyTable_offersOrderAsALabelThatOrderbyTakes() throws IOException {
    for (String user : List.of(USER_COUNT, USER_VIEWER)) {
      asUser(
          user,
          graphql -> {
            JsonNode groups =
                execute(
                        graphql,
                        "{Animals_groupBy(orderby:[{diagnosis:{order:DESC}}]){_exists diagnosis{name order}}}")
                    .get(ANIMALS_GROUP_BY);
            assertEquals(2, groups.size(), user);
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
            "{Animals_groupBy(orderby:[{diagnosis:{order:"
                + direction
                + "}}]){_count diagnosis{name order}}}")
        .get(ANIMALS_GROUP_BY)
        .forEach(group -> names.add(group.get(DIAGNOSIS).get(NAME).asText()));
    return names;
  }

  @Test
  void aSubtreeOperator_worksInALinkedTableFilterAtCount() throws IOException {
    asOneUser(
        ONE_COUNT,
        graphql -> {
          JsonNode terms =
              execute(
                      graphql,
                      "{Visits_groupBy{_exists reason(filter:{_match_any_including_children:[\"care\"]}){name}}}")
                  .get("Visits_groupBy");
          assertTrue(terms.toString().contains("checkup"), terms.toString());
          assertTrue(
              execute(
                      graphql,
                      "{Visits_groupBy(filter:{reason:{_match_any_including_parents:[\"checkup\"]}}){_exists}}")
                  .at("/Visits_groupBy/0/_exists")
                  .asBoolean());
        });
  }

  private static void asOnto(AsUser body) throws IOException {
    asUser(SCHEMA_NAME_ONTO, ONTO_COUNT, body);
  }

  @Test
  void aColumnOfADataSubclassOfAnOntology_needsViewerOnTheSubclass() throws IOException {
    asOnto(
        graphql ->
            assertRefused(
                graphql,
                "{Terms_groupBy{_exists parent{name secret}}}",
                "{Terms_groupBy{_exists children{name secret}}}"));
  }

  @Test
  void anOntologyColumnThatPointsAtADataTable_needsViewerForItsLabels() throws IOException {
    asOnto(graphql -> assertRefused(graphql, "{Things_groupBy{_count plains{name}}}"));
  }

  @Test
  void aLinkOutOfAnOntologyToADataTable_needsViewerForItsTexts() throws IOException {
    asOnto(
        graphql -> {
          assertNotNull(execute(graphql, "{Things_groupBy{_exists term{name label}}}"));
          assertNotNull(execute(graphql, "{Things_groupBy{_exists term{name owner{grade}}}}"));
          assertRefused(graphql, "{Things_groupBy{_exists term{name owner{secret}}}}");
        });
  }

  @Test
  void anOntologyReachedThroughARefback_isOfferedAtCount_becauseEveryRoleMayViewAnOntology()
      throws IOException {
    asOnto(
        graphql ->
            assertEquals(
                "t1",
                execute(graphql, "{Plain_groupBy{_exists terms{name}}}")
                    .at("/Plain_groupBy/0/terms/name")
                    .asText()));
  }

  @Test
  void aDataSubclassOfAnOntology_offersItsKeyOnlyWhereYouCanViewIt() throws IOException {
    asOnto(
        graphql -> {
          assertRefused(
              graphql,
              "{Things_groupBy{_exists rare{name}}}",
              "{Things_groupBy(filter:{rare:{name:{equals:\"rare1\"}}}){_exists}}",
              "{RareTerm_groupBy{_exists name}}",
              "{RareTerm_groupBy{_sum{order}}}");
          assertNotNull(execute(graphql, "{RareTerm_groupBy{_exists}}"));
        });
  }

  @Test
  void aLinkOutOfAnOntologyTable_touchesItsTarget() throws IOException {
    asOnto(graphql -> assertRefused(graphql, "{Things_groupBy{_exists term{owner{name}}}}"));
  }

  @Test
  void aColumnInheritedFromAnotherSchema_followsTheRoleInThatSchema() throws IOException {
    asUser(
        SCHEMA_NAME_CHILD,
        PARENT_COUNT_CHILD_VIEWER,
        graphql -> {
          assertRefused(graphql, "{Employee_groupBy(filter:{id:{equals:\"e0\"}}){_count}}");
          assertEquals(
              "f",
              execute(graphql, "{Employee_groupBy{_count sex}}")
                  .at("/Employee_groupBy/0/sex")
                  .asText());
          assertEquals(
              "x",
              execute(graphql, "{Employee_groupBy{_count dept}}")
                  .at("/Employee_groupBy/0/dept")
                  .asText());
        });
  }

  private static final String SCHEMA_NAME_LIFELINES = SCHEMA_NAME + "_lifelines";
  private static final String SCHEMA_NAME_PALGA = SCHEMA_NAME + "_palga";
  private static final String USER_LIFELINES = "TestGraphqlGroupByLifelinesUser";
  private static final String USER_PALGA = "TestGraphqlGroupByPalgaUser";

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
            column(AGE).setType(INT).setGroupBreaks("18", "65")));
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
    schema.addMember(new Username(USER_LIFELINES), "Viewer");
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
            column("year").setType(INT).setGroupBreaks("2000", "2010", "2020"),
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
    schema.addMember(new Username(USER_PALGA), "Viewer");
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

  private static void assertBaseRowsAndListRows(
      Map<String, JsonNode> groups, String key, int baseRows, String list, int listRows) {
    assertEquals(baseRows, groups.get(key).get(COUNT).asInt(), key);
    assertEquals(listRows, groups.get(key).at("/" + list + "/_count").asInt(), key);
  }

  @Test
  void lifelinesShaped_countsRecordsBySexAndInstrument() throws IOException {
    String query = "{Participants_groupBy{sex _count records{instrument{name} _count}}}";
    String[] paths = {"/sex", "/records/instrument/name"};
    Map<String, JsonNode> groups =
        byPaths(
            execute(new GraphqlExecutor(database.getSchema(SCHEMA_NAME_LIFELINES)), query)
                .get(PARTICIPANTS_GROUP_BY),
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
        groups.keySet().stream().sorted().toList());
    assertBaseRowsAndListRows(groups, "male/BMI", 7, "records", 7);
    assertBaseRowsAndListRows(groups, "male/waist", 5, "records", 5);
    assertBaseRowsAndListRows(groups, "other/BP", 3, "records", 3);
  }

  @Test
  void lifelinesShaped_viewerFiltersOnAnInstrumentSubtreeAndOnAgeBins() throws IOException {
    asUser(
        SCHEMA_NAME_LIFELINES,
        USER_LIFELINES,
        graphql -> {
          Map<String, JsonNode> groups =
              byPaths(
                  execute(
                          graphql,
                          "{Participants_groupBy(filter:{sex:{equals:\"female\"},"
                              + "records:{instrument:{_match_any_including_children:[\"anthropometry\"]}}})"
                              + "{_count records(filter:{age:{between:[18,65]}})"
                              + "{event{name} instrument{name} _count}}}")
                      .get(PARTICIPANTS_GROUP_BY),
                  "/records/event/name",
                  "/records/instrument/name");
          assertEquals(List.of("1a/BP", "2a/BMI"), groups.keySet().stream().sorted().toList());
          assertBaseRowsAndListRows(groups, "1a/BP", 24, "records", 24);
          assertBaseRowsAndListRows(groups, "2a/BMI", 12, "records", 12);
        });
  }

  @Test
  void palgaShaped_viewerRollsTopographyUp_andCountsAnExcerptOncePerTerm() throws IOException {
    asUser(
        SCHEMA_NAME_PALGA,
        USER_PALGA,
        graphql -> {
          Map<String, JsonNode> groups =
              byPaths(
                  execute(
                          graphql,
                          "{Patients_groupBy{_count excerpts{topography(level:1){name} _count}}}")
                      .get(GROUP_BY_PATIENTS),
                  "/excerpts/topography/name");
          assertEquals(List.of("colon", "skin"), groups.keySet().stream().sorted().toList());
          assertBaseRowsAndListRows(groups, "colon", 30, "excerpts", 45);
          assertBaseRowsAndListRows(groups, "skin", 24, "excerpts", 24);
        });
  }

  @Test
  void palgaShaped_viewerCountsPatientsWithBothAColonAdenomaAndAColonCarcinoma()
      throws IOException {
    String colon = "topography:{_match_any_including_children:[\"colon\"]}";
    asUser(
        SCHEMA_NAME_PALGA,
        USER_PALGA,
        graphql -> {
          JsonNode both =
              execute(
                      graphql,
                      "{Patients_groupBy(filter:{_and:["
                          + "{excerpts:{"
                          + colon
                          + ",morphology:{name:{equals:\"adenoma\"}}}},"
                          + "{excerpts:{"
                          + colon
                          + ",morphology:{name:{equals:\"carcinoma\"}}}}]}){_count}}")
                  .get(GROUP_BY_PATIENTS);
          assertEquals(1, both.size());
          assertEquals(15, both.get(0).get(COUNT).asInt());
        });
  }

  private static final String SCHEMA_NAME_CATALOGUE = SCHEMA_NAME + "_catalogue";
  private static final String USER_CATALOGUE = "TestGraphqlGroupByCatalogueUser";
  private static final String USER_CATALOGUE_CLOSED = "TestGraphqlGroupByCatalogueClosedUser";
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
    schema.addMember(new Username(USER_CATALOGUE), "Viewer");
    schema.addMember(new Username(USER_CATALOGUE_CLOSED), "Count");
    schema.addMember(new Username(USER_CATALOGUE_CLOSED), METADATA_READER);
  }

  private static org.molgenis.emx2.Row participantProtocol(
      String participant, String protocol, String event) {
    return row("participant", participant, "protocol", protocol, "collection event", event);
  }

  private static Map<String, Integer> participantsPer(
      GraphqlExecutor graphql, String filter, String records, String... paths) throws IOException {
    Map<String, Integer> result = new java.util.TreeMap<>();
    byPaths(
            execute(graphql, "{Participants_groupBy" + filter + "{_count records" + records + "}}")
                .get(PARTICIPANTS_GROUP_BY),
            paths)
        .forEach((key, group) -> result.put(key, group.get(COUNT).asInt()));
    return result;
  }

  @Test
  void catalogueShaped_groupsWomenByProtocolAndEvent_andBySubpopulation() throws IOException {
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
            assertEquals(
                Map.of("pregnancy/T2", 20, "respiratory/T1", 20, "respiratory/T2", 10),
                participantsPer(graphql, "(filter:" + FEMALE + ")", grid, paths)));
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
  void catalogueShaped_countsTheWomenWithAllCellsOfACart_alsoAtCount() throws IOException {
    String cart =
        "(filter:{_and:["
            + FEMALE
            + ",{records:{collectionEvent:{name:{equals:\"T2\"}},"
            + "protocol:{variables:{name:{equals:\"gestation\"}}}}},"
            + "{records:{collectionEvent:{name:{equals:\"T1\"}},"
            + "protocol:{variables:{name:{equals:\"wheeze\"}}}}}]})";
    for (String user : List.of(USER_CATALOGUE, USER_CATALOGUE_CLOSED)) {
      asUser(
          SCHEMA_NAME_CATALOGUE,
          user,
          graphql ->
              assertEquals(
                  10,
                  execute(graphql, "{Participants_groupBy" + cart + "{_count}}")
                      .at("/Participants_groupBy/0/_count")
                      .asInt()));
    }
    asUser(
        SCHEMA_NAME_CATALOGUE,
        USER_CATALOGUE_CLOSED,
        graphql ->
            assertRefused(graphql, "{Participants_groupBy{_count records{participant{id}}}}"));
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
