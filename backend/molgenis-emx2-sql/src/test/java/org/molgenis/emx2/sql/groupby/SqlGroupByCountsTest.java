package org.molgenis.emx2.sql.groupby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.BOOL_ARRAY;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ENUM_ARRAY;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.MATCH_ANY_INCLUDING_CHILDREN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlGroupByCountsTest {

  private static final String SCHEMA_NAME = SqlGroupByCountsTest.class.getSimpleName();
  private static final String INDEXED_SCHEMA_NAME = SCHEMA_NAME + "_indexed";
  private static final String LONG_TABLE = "Instrument records";
  private static final String LONG_COLUMN = "collection event";
  private static final String PATIENTS = "Patients";
  private static final String RECORDS = "Records";
  private static final String COUNT = "_count";
  private static final String INSTRUMENT = "instrument";
  private static final String EVENT = "event";
  private static final String PATIENT = "patient";
  private static final String ID = "id";
  private static final String CLINIC_SCHEMA_NAME = SCHEMA_NAME + "_clinic";
  private static final String SAMPLES = "samples";
  private static final String WEIGHT = "weight";
  private static final String WARD = "ward";
  private static final String NAME = "name";
  private static final String VISITS = "Visits";
  private static final String PARTICIPANTS = "Participants";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    createFixture(SCHEMA_NAME);
    createFixture(INDEXED_SCHEMA_NAME);
    createClinicFixture();
  }

  private static void createClinicFixture() {
    database.dropSchemaIfExists(CLINIC_SCHEMA_NAME);
    Schema schema = database.createSchema(CLINIC_SCHEMA_NAME);
    schema.create(
        table("Terms").setTableType(TableType.ONTOLOGIES),
        table("Bulk").setTableType(TableType.ONTOLOGIES),
        table("Wards", column(NAME).setPkey()),
        table(
            PATIENTS,
            column(ID).setPkey(),
            column("alive").setType(BOOL),
            column("terms").setType(ONTOLOGY_ARRAY).setRefTable("Terms"),
            column("bulk").setType(ONTOLOGY).setRefTable("Bulk"),
            column(WARD).setType(REF).setRefTable("Wards")),
        table(
            "Samples",
            column(PATIENT).setType(REF).setRefTable(PATIENTS).setPkey(),
            column("nr").setType(INT).setPkey(),
            column(WEIGHT).setType(INT),
            column("marks").setType(BOOL_ARRAY),
            column("wards").setType(REF_ARRAY).setRefTable("Wards"),
            column(WARD).setType(REF).setRefTable("Wards")),
        table("Tumours", column("grade").setType(INT)).setInheritName("Samples"),
        table("Visits", column(ID).setPkey(), column(PATIENT).setType(REF).setRefTable(PATIENTS)),
        table(
            "Results",
            column(ID).setPkey(),
            column("visit").setType(REF).setRefTable("Visits"),
            column("score").setType(INT),
            column(WARD).setType(REF).setRefTable("Wards")));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable("Samples").setRefBack(PATIENT))
        .add(column("tumours").setType(REFBACK).setRefTable("Tumours").setRefBack(PATIENT))
        .add(column("visits").setType(REFBACK).setRefTable("Visits").setRefBack(PATIENT));
    schema
        .getTable("Visits")
        .getMetadata()
        .add(column("results").setType(REFBACK).setRefTable("Results").setRefBack("visit"));
    schema.getTable("Terms").insert(row(NAME, "root"), row(NAME, "other"));
    schema
        .getTable("Terms")
        .insert(row(NAME, "child", "parent", "root"), row(NAME, "leaf", "parent", "child"));
    List<Row> bulk = new ArrayList<>();
    bulk.add(row(NAME, "top"));
    for (int i = 0; i <= 10_000; i++) {
      bulk.add(row(NAME, "t" + i, "parent", "top"));
    }
    schema.getTable("Bulk").insert(bulk);
    schema.getTable("Wards").insert(row(NAME, "w1"), row(NAME, "w2"), row(NAME, "w3"));
    schema
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", "alive", true, "terms", "leaf", WARD, "w1", "bulk", "t5"),
            row(ID, "P2", "alive", false, "terms", "other", WARD, "w2"),
            row(ID, "P3", "alive", true, "terms", "child", WARD, "w3"),
            row(ID, "P4", "alive", false, "terms", "leaf", WARD, "w2"));
    schema
        .getTable("Samples")
        .insert(
            row(
                PATIENT,
                "P1",
                "nr",
                1,
                WEIGHT,
                5,
                WARD,
                "w1",
                "marks",
                "true,true,false",
                "wards",
                "w1,w1"),
            row(PATIENT, "P1", "nr", 2, WEIGHT, 6, WARD, "w1"),
            row(PATIENT, "P2", "nr", 1, WEIGHT, 7, WARD, "w2"),
            row(PATIENT, "P4", "nr", 1, WEIGHT, 8, WARD, "w2"));
    schema
        .getTable("Visits")
        .insert(
            row(ID, "v1", PATIENT, "P1"),
            row(ID, "v2", PATIENT, "P1"),
            row(ID, "v3", PATIENT, "P2"),
            row(ID, "v4", PATIENT, "P2"));
    schema
        .getTable("Results")
        .insert(
            row(ID, "r1", "visit", "v1", "score", 1, WARD, "w1"),
            row(ID, "r2", "visit", "v1", "score", 2, WARD, "w1"));
    schema
        .getTable("Tumours")
        .insert(
            row(PATIENT, "P1", "nr", 3, WEIGHT, 9, "grade", 2),
            row(PATIENT, "P4", "nr", 2, WEIGHT, 1, "grade", 3));
  }

  private static void createFixture(String schemaName) {
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table(PATIENTS, column(ID).setPkey()),
        table("Instruments", column(ID).setPkey()),
        table("Events", column(ID).setPkey()),
        table(
            RECORDS,
            column(PATIENT).setType(REF).setRefTable(PATIENTS).setPkey(),
            column(INSTRUMENT).setType(REF).setRefTable("Instruments").setPkey(),
            column(EVENT).setType(REF).setRefTable("Events").setPkey()));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable(RECORDS).setRefBack(PATIENT));
    schema.getTable(PATIENTS).insert(row(ID, "P1"), row(ID, "P2"), row(ID, "P3"));
    schema.getTable("Instruments").insert(row(ID, "i1"), row(ID, "i2"));
    schema.getTable("Events").insert(row(ID, "e1"), row(ID, "e2"));
    schema
        .getTable(RECORDS)
        .insert(
            row(PATIENT, "P1", INSTRUMENT, "i1", EVENT, "e1"),
            row(PATIENT, "P1", INSTRUMENT, "i1", EVENT, "e2"),
            row(PATIENT, "P1", INSTRUMENT, "i2", EVENT, "e1"),
            row(PATIENT, "P2", INSTRUMENT, "i1", EVENT, "e1"));
  }

  private static SelectColumn[] recordsPerInstrumentAndEvent() {
    return new SelectColumn[] {
      s(COUNT), s("records", s(COUNT), s(INSTRUMENT, s(ID)), s(EVENT, s(ID))),
    };
  }

  private static SelectColumn[] recordsPerInstrument() {
    return new SelectColumn[] {s(COUNT), s("records", s(COUNT), s(INSTRUMENT, s(ID)))};
  }

  @Test
  void aTermFilterAndAKeyFilter_selectBaseRowsAndListRows() {
    Schema schema = database.getSchema(CLINIC_SCHEMA_NAME);
    assertStored(
        "aTermFilterAndAKeyFilter",
        schema
            .groupBy(PATIENTS)
            .select(s(COUNT), s("alive"))
            .where(
                f("terms", MATCH_ANY_INCLUDING_CHILDREN, "root"),
                f(WARD, f(NAME, EQUALS, "w1", "w2"))));
    assertStored(
        "aKeyFilterOnAList",
        schema
            .groupBy(PATIENTS)
            .select(
                s(COUNT),
                s("alive"),
                s(SAMPLES, s(COUNT), s(WARD, s(NAME)))
                    .where(f(WARD, f(NAME, EQUALS, "w1", "w2")))));
  }

  @Test
  void aFilterOnATermWithThousandsOfChildren_selectsTheBaseRowsBelowIt() {
    assertEquals(
        "{\"Patients_groupBy\":[{\"_count\":1,\"alive\":true}]}",
        clinicGroupBy(PATIENTS, s(COUNT), s("alive"))
            .where(f("bulk", MATCH_ANY_INCLUDING_CHILDREN, "top"))
            .retrieveJSON());
  }

  @Test
  void aCountedAndSummedList_countsEachListRowOncePerGroup() {
    for (String list : List.of(SAMPLES, "tumours")) {
      assertStored(
          "aCountedAndSummedList#" + list,
          clinicGroupBy(PATIENTS, s(COUNT), s("alive"), s(list, s(COUNT), s("_sum", s(WEIGHT)))));
    }
  }

  @Test
  void aMinimumAndAMaximum_areOfTheRowsInTheGroup() {
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"alive\":false,\"samples\":{\"_min\":{\"weight\":1},\"_max\":{\"weight\":8}},"
            + "\"visits\":{\"results\":{\"_min\":{\"score\":null},\"_max\":{\"score\":null}}}},"
            + "{\"alive\":true,\"samples\":{\"_min\":{\"weight\":5},\"_max\":{\"weight\":9}},"
            + "\"visits\":{\"results\":{\"_min\":{\"score\":1},\"_max\":{\"score\":2}}}}]}",
        clinicGroupBy(
                PATIENTS,
                s("alive"),
                s(SAMPLES, s("_min", s(WEIGHT)), s("_max", s(WEIGHT))),
                s("visits", s("results", s("_min", s("score")), s("_max", s("score")))))
            .retrieveJSON());
    assertEquals(
        "{\"Samples_groupBy\":["
            + "{\"_min\":{\"weight\":5},\"_max\":{\"weight\":9},\"patient\":{\"id\":\"P1\"}},"
            + "{\"_min\":{\"weight\":7},\"_max\":{\"weight\":7},\"patient\":{\"id\":\"P2\"}},"
            + "{\"_min\":{\"weight\":1},\"_max\":{\"weight\":8},\"patient\":{\"id\":\"P4\"}}]}",
        clinicGroupBy("Samples", s("_min", s(WEIGHT)), s("_max", s(WEIGHT)), s(PATIENT, s(ID)))
            .retrieveJSON());
  }

  @Test
  void aSummedListBelowAList_countsEachListRowOncePerGroup() {
    assertStored(
        "aSummedListBelowAList",
        clinicGroupBy(
            PATIENTS,
            s(COUNT),
            s("alive"),
            s("visits", s("results", s(COUNT), s("_sum", s("score"))))));
  }

  @Test
  void repeatedListRows_doNotRepeatABaseRow() {
    List<SelectColumn> lists =
        List.of(
            s(SAMPLES, s(WARD, s(NAME))),
            s("visits", s("results", s(WARD, s(NAME)))),
            s(SAMPLES, s(COUNT), s("_sum", s(WEIGHT)), s("marks")),
            s(SAMPLES, s(COUNT), s("wards", s(COUNT), s(NAME))));
    for (int i = 0; i < lists.size(); i++) {
      assertStored(
          "repeatedListRows#" + i, clinicGroupBy(PATIENTS, s(COUNT), s("alive"), lists.get(i)));
    }
  }

  @Test
  void aListFilterOnOneEvent_countsTheRecordsOfThatEvent() {
    assertStored(
        "aListFilterOnOneEvent",
        groupBy(
            SCHEMA_NAME,
            s(COUNT),
            s("records", s(COUNT), s(INSTRUMENT, s(ID))).where(f(EVENT, f(ID, EQUALS, "e1")))));
  }

  @Test
  void aListFilterOnACompositeRef_countsTheRecordsOfThoseEvents() {
    Schema schema = createCompositeKeyFixture();
    assertStored("aListFilterOnACompositeRef#one", recordsOfEvents(schema, "1a"));
    assertStored("aListFilterOnACompositeRef#two", recordsOfEvents(schema, "1a", "1b"));
  }

  private static Query recordsOfEvents(Schema schema, String... events) {
    return schema
        .groupBy(PARTICIPANTS)
        .select(
            s(COUNT),
            s("records", s(COUNT), s(INSTRUMENT, s(ID)))
                .where(f(LONG_COLUMN, f(NAME, EQUALS, (Object[]) events))));
  }

  private static Schema createCompositeKeyFixture() {
    String schemaName = SCHEMA_NAME + "_pinned";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table("Resources", column(ID).setPkey()),
        table("Instruments", column(ID).setPkey()),
        table(
            "Collection events",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column(NAME).setPkey()),
        table(
            PARTICIPANTS,
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column(ID).setPkey()),
        table(
            LONG_TABLE,
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("participant")
                .setType(REF)
                .setRefTable(PARTICIPANTS)
                .setRefLink("resource")
                .setPkey(),
            column(INSTRUMENT).setType(REF).setRefTable("Instruments").setPkey(),
            column(LONG_COLUMN)
                .setType(REF)
                .setRefTable("Collection events")
                .setRefLink("resource")
                .setPkey()));
    schema
        .getTable(PARTICIPANTS)
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable(LONG_TABLE).setRefBack("participant"));
    schema.getTable("Resources").insert(row(ID, "R1"));
    schema.getTable("Instruments").insert(row(ID, "i1"), row(ID, "i2"));
    schema
        .getTable("Collection events")
        .insert(row("resource", "R1", NAME, "1a"), row("resource", "R1", NAME, "1b"));
    schema
        .getTable(PARTICIPANTS)
        .insert(row("resource", "R1", ID, "P1"), row("resource", "R1", ID, "P2"));
    schema
        .getTable(LONG_TABLE)
        .insert(
            row("resource", "R1", "participant", "P1", INSTRUMENT, "i1", LONG_COLUMN, "1a"),
            row("resource", "R1", "participant", "P1", INSTRUMENT, "i1", LONG_COLUMN, "1b"),
            row("resource", "R1", "participant", "P1", INSTRUMENT, "i2", LONG_COLUMN, "1a"),
            row("resource", "R1", "participant", "P2", INSTRUMENT, "i1", LONG_COLUMN, "1a"));
    return schema;
  }

  @Test
  void aListFilterThroughRefs_limitsTheListRows() {
    assertStored(
        "aListFilterThroughThreeRefs",
        clinicGroupBy(
            VISITS,
            s(COUNT),
            s("results", s(COUNT), s(WARD, s(NAME)))
                .where(f("visit", f(PATIENT, f(WARD, f(NAME, EQUALS, "w1")))))));
    assertStored(
        "aListFilterBackToTheBaseTable",
        clinicGroupBy(
            PATIENTS,
            s(COUNT),
            s(SAMPLES, s(COUNT), s(WARD, s(NAME))).where(f(PATIENT, f("alive", EQUALS, true)))));
  }

  @Test
  void aListFilterAndAFilterOnTheBaseTable_applyTogether() {
    Filter throughRefs = f("visit", f(PATIENT, f(WARD, f(NAME, EQUALS, "w1"))));
    assertStored("aListFilterThroughTwoRefs", resultsOfThreeVisits(throughRefs));
    assertStored("aListFilterOnAValue", resultsOfThreeVisits(f("score", EQUALS, 1)));
  }

  private static Query resultsOfThreeVisits(Filter listFilter) {
    return clinicGroupBy(
            VISITS, s(COUNT), s("results", s(COUNT), s(WARD, s(NAME))).where(listFilter))
        .where(f(ID, EQUALS, "v1", "v2", "v3"));
  }

  @Test
  void anArrayDimensionOfTheBaseTable_countsABaseRowOncePerTerm() {
    assertStored(
        "anArrayDimensionOfTheBaseTable", clinicGroupBy(PATIENTS, s(COUNT), s("terms", s(NAME))));
    assertStored(
        "anArrayDimensionOfTheBaseTable#level2",
        clinicGroupBy(PATIENTS, s(COUNT), s("terms", s(NAME)).level(2)));
  }

  @Test
  void anOptionalRefBelowAList_groupsListRowsWithoutItApart() {
    String schemaName = SCHEMA_NAME + "_optionalRef";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table(
            "Genes",
            column("symbol").setPkey(),
            column("panel").setType(ENUM).setAllowedValues("a", "b")),
        table("Variants", column(ID).setPkey(), column("gene").setType(REF).setRefTable("Genes")),
        table("Samples", column(ID).setPkey()),
        table(
            "Calls",
            column(ID).setPkey(),
            column("sample").setType(REF).setRefTable("Samples"),
            column("variant").setType(REF).setRefTable("Variants")));
    schema
        .getTable("Samples")
        .getMetadata()
        .add(column("calls").setType(REFBACK).setRefTable("Calls").setRefBack("sample"));
    schema
        .getTable("Genes")
        .insert(row("symbol", "g1", "panel", "a"), row("symbol", "g2", "panel", "b"));
    schema
        .getTable("Variants")
        .insert(row(ID, "v1", "gene", "g1"), row(ID, "v2", "gene", "g2"), row(ID, "v3"));
    schema.getTable("Samples").insert(row(ID, "s1"), row(ID, "s2"));
    schema
        .getTable("Calls")
        .insert(
            row(ID, "c1", "sample", "s1", "variant", "v1"),
            row(ID, "c2", "sample", "s1", "variant", "v3"),
            row(ID, "c3", "sample", "s2", "variant", "v2"));
    SelectColumn[] select = {s(COUNT), s("calls", s(COUNT), s("variant", s("gene", s("panel"))))};
    assertStored("anOptionalRefBelowAList", schema.groupBy("Samples").select(select));
  }

  @Test
  void recordsPerInstrumentAndEvent_countEachPatientAndRecordOnce() {
    String json = groupBy(SCHEMA_NAME, recordsPerInstrumentAndEvent()).retrieveJSON();
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":2,\"records\":{\"_count\":2,\"instrument\":{\"id\":\"i1\"},\"event\":{\"id\":\"e1\"}}},"
            + "{\"_count\":1,\"records\":{\"_count\":1,\"instrument\":{\"id\":\"i1\"},\"event\":{\"id\":\"e2\"}}},"
            + "{\"_count\":1,\"records\":{\"_count\":1,\"instrument\":{\"id\":\"i2\"},\"event\":{\"id\":\"e1\"}}},"
            + "{\"_count\":1,\"records\":null}]}",
        json);
  }

  @Test
  void aggregatesOnTwoTables_countEachRowOncePerGroup() {
    assertStored(
        "aggregatesOnTwoLinkedTables", groupBy(SCHEMA_NAME, recordsPerInstrumentAndEvent()));
    assertStored(
        "aggregatesOnThreeLinkedTables",
        clinicGroupBy(
            PATIENTS,
            s(COUNT),
            s("visits", s(COUNT), s("results", s(COUNT), s(WARD, s(NAME)))),
            s(SAMPLES, s(COUNT), s(WARD, s(NAME)))));
  }

  @Test
  void oneListUnderThreeAliases_isCountedUnderEach() {
    assertStored(
        "countedListsWithoutDimensions",
        groupBy(
            SCHEMA_NAME,
            s(COUNT),
            s("records", s(COUNT)).as("a"),
            s("records", s(COUNT)).as("b"),
            s("records", s(COUNT)).as("c")));
  }

  @Test
  void recordsPerInstrument_countAPatientOnceWithTwoRecords() {
    String json = groupBy(SCHEMA_NAME, recordsPerInstrument()).retrieveJSON();
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":2,\"records\":{\"_count\":3,\"instrument\":{\"id\":\"i1\"}}},"
            + "{\"_count\":1,\"records\":{\"_count\":1,\"instrument\":{\"id\":\"i2\"}}},"
            + "{\"_count\":1,\"records\":null}]}",
        json);
  }

  @Test
  void aDeclaredIndex_doesNotChangeTheAnswer() {
    SelectColumn[] eventFirst = {
      s(COUNT), s("records", s(COUNT), s(EVENT, s(ID)), s(INSTRUMENT, s(ID)))
    };
    assertEquals(plainResult(), groupBy(INDEXED_SCHEMA_NAME, eventFirst).retrieveJSON());
    database.getSchema(INDEXED_SCHEMA_NAME).migrate(indexes("instrument,event,patient"));
    assertEquals(plainResult(), groupBy(INDEXED_SCHEMA_NAME, eventFirst).retrieveJSON());
  }

  private static String plainResult() {
    return "{\"Patients_groupBy\":["
        + "{\"_count\":2,\"records\":{\"_count\":2,\"event\":{\"id\":\"e1\"},\"instrument\":{\"id\":\"i1\"}}},"
        + "{\"_count\":1,\"records\":{\"_count\":1,\"event\":{\"id\":\"e1\"},\"instrument\":{\"id\":\"i2\"}}},"
        + "{\"_count\":1,\"records\":{\"_count\":1,\"event\":{\"id\":\"e2\"},\"instrument\":{\"id\":\"i1\"}}},"
        + "{\"_count\":1,\"records\":null}]}";
  }

  @Test
  void aRenamedAndADroppedColumn_leaveTheGroupedCountWorking() {
    String schemaName = SCHEMA_NAME + "_columns";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema
        .getTable(RECORDS)
        .getMetadata()
        .add(column("kind").setType(ENUM).setAllowedValues("x", "y"));
    schema.getTable(RECORDS).update(row(PATIENT, "P1", INSTRUMENT, "i1", EVENT, "e1", "kind", "x"));
    schema.migrate(indexes("kind,patient; instrument,patient"));
    schema
        .getTable(RECORDS)
        .getMetadata()
        .alterColumn("kind", column("type").setType(ENUM).setAllowedValues("x", "y"));
    assertTrue(
        groupBy(schemaName, s("records", s("type"), s(COUNT)))
            .retrieveJSON()
            .contains("\"type\":\"x\""));
    schema.getTable(RECORDS).getMetadata().dropColumn("type");
    assertTrue(
        groupBy(schemaName, s(COUNT), s("records", s(INSTRUMENT, s(ID)), s(COUNT)))
            .retrieveJSON()
            .contains("\"id\":\"i1\""));
  }

  @Test
  void aListThatIsNotCounted_countsBaseRowsPerGroup() {
    String json =
        groupBy(SCHEMA_NAME, s(COUNT), s("records", s(INSTRUMENT, s(ID)), s(EVENT, s(ID))))
            .retrieveJSON();
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":2,\"records\":{\"instrument\":{\"id\":\"i1\"},\"event\":{\"id\":\"e1\"}}},"
            + "{\"_count\":1,\"records\":{\"instrument\":{\"id\":\"i1\"},\"event\":{\"id\":\"e2\"}}},"
            + "{\"_count\":1,\"records\":{\"instrument\":{\"id\":\"i2\"},\"event\":{\"id\":\"e1\"}}},"
            + "{\"_count\":1,\"records\":null}]}",
        json);
  }

  @Test
  void baseRowsWithoutListRows_doNotMultiplyTheCountsOfOtherLinkedTables() {
    String schemaName = SCHEMA_NAME + "_unmatched";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table("Sites", column(ID).setPkey(), column("size").setType(INT)),
        table("Tags", column(ID).setPkey()),
        table(
            PATIENTS,
            column(ID).setPkey(),
            column("site").setType(REF).setRefTable("Sites"),
            column("tags").setType(REF_ARRAY).setRefTable("Tags")),
        table(
            "Samples",
            column(PATIENT).setType(REF).setRefTable(PATIENTS).setPkey(),
            column("nr").setType(INT).setPkey(),
            column("name")));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("samples").setType(REFBACK).setRefTable("Samples").setRefBack(PATIENT));
    schema.getTable("Sites").insert(row(ID, "S1", "size", 10));
    schema.getTable("Tags").insert(row(ID, "T1"));
    schema
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", "site", "S1", "tags", "T1"),
            row(ID, "P2", "site", "S1", "tags", "T1"),
            row(ID, "P3", "site", "S1", "tags", "T1"));
    schema.getTable("Samples").insert(row(PATIENT, "P1", "nr", 1, "name", "s1"));

    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":1,\"samples\":{\"name\":\"s1\"},\"site\":{\"_count\":1,\"_sum\":{\"size\":10},\"_avg\":{\"size\":10.0000000000000000}}},"
            + "{\"_count\":2,\"samples\":null,\"site\":{\"_count\":1,\"_sum\":{\"size\":10},\"_avg\":{\"size\":10.0000000000000000}}}]}",
        schema
            .groupBy(PATIENTS)
            .select(
                s(COUNT),
                s("samples", s("name")),
                s("site", s(COUNT), s("_sum", s("size")), s("_avg", s("size"))))
            .retrieveJSON());
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":1,\"samples\":{\"name\":\"s1\"},\"tags\":{\"_count\":1}},"
            + "{\"_count\":2,\"samples\":null,\"tags\":{\"_count\":1}}]}",
        schema
            .groupBy(PATIENTS)
            .select(s(COUNT), s("samples", s("name")), s("tags", s(COUNT)))
            .retrieveJSON());
  }

  @Test
  void baseRowWithDuplicateArrayElement_countsOncePerGroup() {
    String schemaName = SCHEMA_NAME + "_array";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table(
            "Tagged",
            column(ID).setPkey(),
            column("tags").setType(ENUM_ARRAY).setAllowedValues("a", "b")));
    schema.getTable("Tagged").insert(row(ID, "T1", "tags", "a,a"), row(ID, "T2", "tags", "a,b"));
    assertEquals(
        "{\"Tagged_groupBy\":["
            + "{\"_count\":2,\"tags\":\"a\"},"
            + "{\"_count\":1,\"tags\":\"b\"}]}",
        schema.groupBy("Tagged").select(s(COUNT), s("tags")).retrieveJSON());
  }

  @Test
  void aRefbackOverARefArray_countsAListRowOncePerBaseRow() {
    String schemaName = SCHEMA_NAME + "_refbackarray";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table("Tags", column(ID).setPkey()),
        table(
            "Items", column(ID).setPkey(), column("tags").setType(REF_ARRAY).setRefTable("Tags")));
    schema
        .getTable("Tags")
        .getMetadata()
        .add(column("items").setType(REFBACK).setRefTable("Items").setRefBack("tags"));
    schema.getTable("Tags").insert(row(ID, "t1"), row(ID, "t2"), row(ID, "t3"));
    schema.getTable("Items").insert(row(ID, "i1", "tags", "t1,t2"), row(ID, "i2", "tags", "t1,t1"));
    String json =
        schema.groupBy("Tags").select(s(COUNT), s("items", s(COUNT), s(ID))).retrieveJSON();
    assertEquals(
        "{\"Tags_groupBy\":["
            + "{\"_count\":2,\"items\":{\"_count\":1,\"id\":\"i1\"}},"
            + "{\"_count\":1,\"items\":{\"_count\":1,\"id\":\"i2\"}},"
            + "{\"_count\":1,\"items\":null}]}",
        json);
  }

  @Test
  void aRefArrayDimension_countsABaseRowOncePerElement() {
    String schemaName = SCHEMA_NAME + "_arraydimension";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table("Tags", column(ID).setPkey()),
        table(
            PATIENTS, column(ID).setPkey(), column("tags").setType(REF_ARRAY).setRefTable("Tags")));
    schema.getTable("Tags").insert(row(ID, "t1"), row(ID, "t2"));
    schema
        .getTable(PATIENTS)
        .insert(row(ID, "P1", "tags", "t1,t1"), row(ID, "P2", "tags", "t1,t2"), row(ID, "P3"));
    String json = schema.groupBy(PATIENTS).select(s(COUNT), s("tags", s(ID))).retrieveJSON();
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":2,\"tags\":{\"id\":\"t1\"}},"
            + "{\"_count\":1,\"tags\":{\"id\":\"t2\"}},"
            + "{\"_count\":1,\"tags\":null}]}",
        json);
  }

  @Test
  void aListFilterEqualToTheFilterOnTheBaseTable_leavesNoGroupWithoutListRows() {
    String schemaName = SCHEMA_NAME + "_equalFilters";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table(PATIENTS, column(ID).setPkey(), column("alive").setType(BOOL)),
        table(
            "Visits",
            column(ID).setPkey(),
            column(PATIENT).setType(REF).setRefTable(PATIENTS),
            column("kind").setType(ENUM).setAllowedValues("x", "y")));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("visits").setType(REFBACK).setRefTable("Visits").setRefBack(PATIENT));
    schema
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", "alive", true),
            row(ID, "P2", "alive", true),
            row(ID, "P3", "alive", false),
            row(ID, "P4", "alive", false));
    schema
        .getTable("Visits")
        .insert(
            row(ID, "v1", PATIENT, "P1", "kind", "x"),
            row(ID, "v2", PATIENT, "P1", "kind", "y"),
            row(ID, "v3", PATIENT, "P2", "kind", "y"),
            row(ID, "v4", PATIENT, "P3", "kind", "x"));
    String json =
        schema
            .groupBy(PATIENTS)
            .select(
                s(COUNT),
                s("alive"),
                s("visits", s(COUNT), s("kind")).where(f("kind", EQUALS, "x")))
            .where(f("visits", f("kind", EQUALS, "x")))
            .retrieveJSON();
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":1,\"alive\":false,\"visits\":{\"_count\":1,\"kind\":\"x\"}},"
            + "{\"_count\":1,\"alive\":true,\"visits\":{\"_count\":1,\"kind\":\"x\"}}]}",
        json);
    String solo =
        schema
            .groupBy(PATIENTS)
            .select(s(COUNT), s("visits", s(COUNT), s("kind")).where(f("kind", EQUALS, "x")))
            .where(f("visits", f("kind", EQUALS, "x")))
            .retrieveJSON();
    assertEquals(
        "{\"Patients_groupBy\":[{\"_count\":2,\"visits\":{\"_count\":2,\"kind\":\"x\"}}]}", solo);
  }

  @Test
  void baseRowsWithoutListRows_areOnlyTheBaseRowsTheFilterSelects() {
    String json =
        groupBy(SCHEMA_NAME, recordsPerInstrument())
            .where(f(ID, EQUALS, "P1", "P2"))
            .retrieveJSON();
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":2,\"records\":{\"_count\":3,\"instrument\":{\"id\":\"i1\"}}},"
            + "{\"_count\":1,\"records\":{\"_count\":1,\"instrument\":{\"id\":\"i2\"}}}]}",
        json);
  }

  @Test
  void twoListsOnOneBaseTable_countABaseRowOncePerCombination() throws IOException {
    String json =
        groupBy(
                SCHEMA_NAME,
                s(COUNT),
                s("records", s(COUNT), s(INSTRUMENT, s(ID))).as("a"),
                s("records", s(COUNT), s(EVENT, s(ID))).as("b"))
            .retrieveJSON();
    List<String> found = new ArrayList<>();
    for (JsonNode group : new ObjectMapper().readTree(json).get("Patients_groupBy")) {
      found.add(
          group.get(COUNT).asInt()
              + " a:"
              + valueAndCount(group.get("a"), INSTRUMENT)
              + " b:"
              + valueAndCount(group.get("b"), EVENT));
    }
    Collections.sort(found);
    assertEquals(
        List.of(
            "1 a:i1:2 b:e2:1",
            "1 a:i2:1 b:e1:2",
            "1 a:i2:1 b:e2:1",
            "1 a:none b:none",
            "2 a:i1:3 b:e1:3"),
        found);
  }

  private static String valueAndCount(JsonNode list, String dimension) {
    if (list == null || list.isNull()) {
      return "none";
    }
    return list.get(dimension).get(ID).asText() + ":" + list.get(COUNT).asInt();
  }

  @Test
  void aFilterOnTheBaseTableThroughAList_selectsTheBaseRowsWithAMatch() {
    assertEquals(
        "{\"Patients_groupBy\":[{\"_count\":1}]}",
        groupBy(SCHEMA_NAME, s(COUNT))
            .where(f("records", f(INSTRUMENT, f(ID, EQUALS, "i2"))))
            .retrieveJSON());
  }

  private static Schema createVariablesSchema() {
    String schemaName = SCHEMA_NAME + "_variables";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table("Instruments", column(ID).setPkey()),
        table("Events", column(ID).setPkey()),
        table("Variables", column(ID).setPkey())
            .add(column("instruments").setType(REF_ARRAY).setRefTable("Instruments")),
        table(
            PATIENTS,
            column(ID).setPkey(),
            column("sex").setType(ENUM).setAllowedValues("F", "M"),
            column("age").setType(INT)),
        table(
            "Records",
            column(ID).setPkey(),
            column(PATIENT).setType(REF).setRefTable(PATIENTS),
            column(INSTRUMENT).setType(REF).setRefTable("Instruments"),
            column(EVENT).setType(REF).setRefTable("Events")));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable("Records").setRefBack(PATIENT));
    schema
        .getTable("Instruments")
        .getMetadata()
        .add(
            column("variables")
                .setType(REFBACK)
                .setRefTable("Variables")
                .setRefBack("instruments"));
    schema.getTable("Instruments").insert(row(ID, "i1"), row(ID, "i2"), row(ID, "i3"));
    schema.getTable("Events").insert(row(ID, "e1"), row(ID, "e2"));
    schema
        .getTable("Variables")
        .insert(
            row(ID, "v1", "instruments", "i1"),
            row(ID, "v2", "instruments", "i1"),
            row(ID, "v3", "instruments", "i1,i2"));
    schema
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", "age", 10, "sex", "F"),
            row(ID, "P2", "age", 20, "sex", "M"),
            row(ID, "P3", "age", 30, "sex", "F"),
            row(ID, "P4", "age", 40, "sex", "M"),
            row(ID, "P5", "age", 50, "sex", "F"));
    schema
        .getTable("Records")
        .insert(
            row(ID, "r1", PATIENT, "P1", INSTRUMENT, "i1", EVENT, "e1"),
            row(ID, "r2", PATIENT, "P1", INSTRUMENT, "i2", EVENT, "e1"),
            row(ID, "r3", PATIENT, "P1", INSTRUMENT, "i3", EVENT, "e2"),
            row(ID, "r4", PATIENT, "P2", INSTRUMENT, "i1", EVENT, "e1"),
            row(ID, "r5", PATIENT, "P3", INSTRUMENT, "i3", EVENT, "e1"),
            row(ID, "r6", PATIENT, "P5", EVENT, "e1"),
            row(ID, "r7", INSTRUMENT, "i1", EVENT, "e1"),
            row(ID, "r8", INSTRUMENT, "i3", EVENT, "e1"));
    return schema;
  }

  private static List<String> variableGroups(Query query) throws IOException {
    List<String> found = new ArrayList<>();
    for (JsonNode group :
        new ObjectMapper().readTree(query.retrieveJSON()).get("Patients_groupBy")) {
      JsonNode records = group.get("records");
      JsonNode instrument = records == null || records.isNull() ? null : records.get(INSTRUMENT);
      boolean hasInstrument = instrument != null && !instrument.isNull();
      JsonNode variables = hasInstrument ? instrument.get("variables") : null;
      found.add(
          (group.has("sex") ? group.get("sex").asText() : "-")
              + " records="
              + (records != null && !records.isNull())
              + " instrument="
              + hasInstrument
              + " variable="
              + (variables == null || variables.isNull() ? "none" : variables.get(ID).asText())
              + " patients="
              + group.get(COUNT).asInt());
    }
    Collections.sort(found);
    return found;
  }

  private static Query variablesGroupBy(Schema schema, SelectColumn records) {
    return schema.groupBy(PATIENTS).select(s(COUNT), s("sex"), records);
  }

  private static SelectColumn recordsToVariables() {
    return s("records", s(INSTRUMENT, s("variables", s(ID))));
  }

  @Test
  void patientsPerVariable_countEveryOtherGroupToo() throws IOException {
    Schema schema = createVariablesSchema();
    Query query = variablesGroupBy(schema, recordsToVariables());
    List<String> found = variableGroups(query);
    assertEquals(
        List.of(
            "F records=true instrument=false variable=none patients=1",
            "F records=true instrument=true variable=none patients=2",
            "F records=true instrument=true variable=v1 patients=1",
            "F records=true instrument=true variable=v2 patients=1",
            "F records=true instrument=true variable=v3 patients=1",
            "M records=false instrument=false variable=none patients=1",
            "M records=true instrument=true variable=v1 patients=1",
            "M records=true instrument=true variable=v2 patients=1",
            "M records=true instrument=true variable=v3 patients=1"),
        found);
  }

  @Test
  void patientsPerVariable_withRecordsLimitedByAFilter_andSelectedPatients() throws IOException {
    Schema schema = createVariablesSchema();
    assertEquals(
        List.of(
            "F records=true instrument=false variable=none patients=1",
            "F records=true instrument=true variable=none patients=1",
            "F records=true instrument=true variable=v1 patients=1",
            "F records=true instrument=true variable=v2 patients=1",
            "F records=true instrument=true variable=v3 patients=1",
            "M records=false instrument=false variable=none patients=1",
            "M records=true instrument=true variable=v1 patients=1",
            "M records=true instrument=true variable=v2 patients=1",
            "M records=true instrument=true variable=v3 patients=1"),
        variableGroups(
            variablesGroupBy(schema, recordsToVariables().where(f(EVENT, f(ID, EQUALS, "e1"))))));
    assertEquals(
        List.of(
            "F records=true instrument=false variable=none patients=1",
            "F records=true instrument=true variable=none patients=2",
            "F records=true instrument=true variable=v1 patients=1",
            "F records=true instrument=true variable=v2 patients=1",
            "F records=true instrument=true variable=v3 patients=1"),
        variableGroups(
            variablesGroupBy(schema, recordsToVariables()).where(f(ID, EQUALS, "P1", "P3", "P5"))));
  }

  @Test
  void patientsPerVariable_withoutPatientDimension_ignoreRecordsWithoutAPatient()
      throws IOException {
    Schema schema = createVariablesSchema();
    assertEquals(
        List.of(
            "- records=false instrument=false variable=none patients=1",
            "- records=true instrument=false variable=none patients=1",
            "- records=true instrument=true variable=none patients=2",
            "- records=true instrument=true variable=v1 patients=2",
            "- records=true instrument=true variable=v2 patients=2",
            "- records=true instrument=true variable=v3 patients=2"),
        variableGroups(schema.groupBy(PATIENTS).select(s(COUNT), recordsToVariables())));
  }

  @Test
  void patientsPerVariable_giveTheStoredAnswer() {
    Schema schema = createVariablesSchema();
    assertStored(
        "patientsPerVariable", schema.groupBy(PATIENTS).select(s(COUNT), recordsToVariables()));
    assertStored(
        "patientsPerVariable#filtered",
        schema
            .groupBy(PATIENTS)
            .select(s(COUNT), recordsToVariables())
            .where(f(ID, EQUALS, "P1", "P3", "P5")));
  }

  @Test
  void patientsPerVariable_withASum_sumsThePatientsOfEachGroup() throws IOException {
    Schema schema = createVariablesSchema();
    JsonNode groups =
        new ObjectMapper()
            .readTree(
                schema
                    .groupBy(PATIENTS)
                    .select(s(COUNT), s("_sum", s("age")), recordsToVariables())
                    .retrieveJSON())
            .get("Patients_groupBy");
    Map<String, Integer> sums = new TreeMap<>();
    for (JsonNode group : groups) {
      JsonNode records = group.get("records");
      JsonNode instrument = records == null || records.isNull() ? null : records.get(INSTRUMENT);
      JsonNode variables =
          instrument == null || instrument.isNull() ? null : instrument.get("variables");
      String name = variables == null || variables.isNull() ? "none" : variables.get(ID).asText();
      sums.merge(
          name
              + "/"
              + (records == null || records.isNull())
              + "/"
              + (instrument == null || instrument.isNull()),
          group.get("_sum").get("age").asInt(),
          Integer::sum);
    }
    assertEquals(
        Map.of(
            "none/false/false", 40,
            "none/false/true", 50,
            "none/true/true", 40,
            "v1/false/false", 30,
            "v2/false/false", 30,
            "v3/false/false", 30),
        sums);
  }

  @Test
  void patientsPerVariable_withSharedKeyColumn_countsAPatientOnceAcrossSets() throws IOException {
    String schemaName = SCHEMA_NAME + "_composite";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table("Resources", column(ID).setPkey()),
        table(
            "Instruments",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("name").setPkey()),
        table(
            "Variables",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("name").setPkey(),
            column("instruments")
                .setType(REF_ARRAY)
                .setRefTable("Instruments")
                .setRefLink("resource")),
        table(PATIENTS, column(ID).setPkey()),
        table(
            "Records",
            column(ID).setPkey(),
            column(PATIENT).setType(REF).setRefTable(PATIENTS),
            column(INSTRUMENT).setType(REF).setRefTable("Instruments")));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable("Records").setRefBack(PATIENT));
    schema
        .getTable("Instruments")
        .getMetadata()
        .add(
            column("variables")
                .setType(REFBACK)
                .setRefTable("Variables")
                .setRefBack("instruments"));
    schema.getTable("Resources").insert(row(ID, "R1"), row(ID, "R2"));
    schema
        .getTable("Instruments")
        .insert(
            row("resource", "R1", "name", "a"),
            row("resource", "R1", "name", "x"),
            row("resource", "R2", "name", "a"),
            row("resource", "R2", "name", "y"));
    schema
        .getTable("Variables")
        .insert(
            row("resource", "R1", "name", "V", "instruments", "a"),
            row("resource", "R2", "name", "W", "instruments", "a"));
    schema.getTable(PATIENTS).insert(row(ID, "P1"), row(ID, "P2"), row(ID, "P3"));
    schema
        .getTable("Records")
        .insert(
            row(ID, "r1", PATIENT, "P1", "instrument.resource", "R1", "instrument.name", "x"),
            row(ID, "r2", PATIENT, "P1", "instrument.resource", "R2", "instrument.name", "y"),
            row(ID, "r3", PATIENT, "P2", "instrument.resource", "R1", "instrument.name", "a"),
            row(ID, "r4", PATIENT, "P3", "instrument.resource", "R2", "instrument.name", "a"),
            row(ID, "r5", PATIENT, "P3", "instrument.resource", "R1", "instrument.name", "a"));
    JsonNode groups =
        new ObjectMapper()
            .readTree(
                schema
                    .groupBy(PATIENTS)
                    .select(s(COUNT), s("records", s(INSTRUMENT, s("variables", s("name")))))
                    .retrieveJSON())
            .get("Patients_groupBy");
    Map<String, Integer> counts = new TreeMap<>();
    for (JsonNode group : groups) {
      JsonNode variables = group.get("records").get(INSTRUMENT).get("variables");
      String name =
          variables == null || variables.isNull() ? "none" : variables.get("name").asText();
      counts.merge(name, group.get(COUNT).asInt(), Integer::sum);
    }
    assertEquals(Map.of("V", 2, "W", 1, "none", 1), counts);
  }

  @Test
  void patientsPerVariable_withAnotherDimensionOfTheRecords_countsPatientsPerEventAndVariable()
      throws IOException {
    Schema schema = createVariablesSchema();
    JsonNode groups =
        new ObjectMapper()
            .readTree(
                schema
                    .groupBy(PATIENTS)
                    .select(
                        s(COUNT),
                        s("records", s(EVENT, s(ID)), s(INSTRUMENT, s("variables", s(ID)))))
                    .retrieveJSON())
            .get("Patients_groupBy");
    List<String> found = new ArrayList<>();
    groups.forEach(group -> found.add(group.toString()));
    Collections.sort(found);
    assertEquals(
        List.of(
            "{\"_count\":1,\"records\":null}",
            "{\"_count\":1,\"records\":{\"event\":{\"id\":\"e1\"},\"instrument\":null}}",
            "{\"_count\":1,\"records\":{\"event\":{\"id\":\"e1\"},\"instrument\":{\"variables\":null}}}",
            "{\"_count\":1,\"records\":{\"event\":{\"id\":\"e2\"},\"instrument\":{\"variables\":null}}}",
            "{\"_count\":2,\"records\":{\"event\":{\"id\":\"e1\"},\"instrument\":{\"variables\":{\"id\":\"v1\"}}}}",
            "{\"_count\":2,\"records\":{\"event\":{\"id\":\"e1\"},\"instrument\":{\"variables\":{\"id\":\"v2\"}}}}",
            "{\"_count\":2,\"records\":{\"event\":{\"id\":\"e1\"},\"instrument\":{\"variables\":{\"id\":\"v3\"}}}}"),
        found);
  }

  private static void assertStored(String key, Query groupBy) {
    assertEquals(SqlGroupByAnswersTest.stored(key), groupBy.retrieveJSON());
  }

  private static Query clinicGroupBy(String baseTable, SelectColumn... columns) {
    return database.getSchema(CLINIC_SCHEMA_NAME).groupBy(baseTable).select(columns);
  }

  private static Query groupBy(String schemaName, SelectColumn... columns) {
    return database.getSchema(schemaName).groupBy(PATIENTS).select(columns);
  }

  private static SchemaMetadata indexes(String indexes) {
    SchemaMetadata metadata = new SchemaMetadata();
    metadata.create(table(RECORDS).setIndexes(indexes.split(";")));
    return metadata;
  }
}
