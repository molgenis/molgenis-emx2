package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.BOOL_ARRAY;
import static org.molgenis.emx2.ColumnType.DATE;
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
import static org.molgenis.emx2.Operator.NOT_EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.Property;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

/**
 * Checks the shape of the SQL the cube engine generates (statement count, grouping, joins, filter
 * placement), the cubeIndexes and the time-out behaviour, next to the answers that the statements
 * give.
 */
class SqlCubePlanTest {

  private static final String SCHEMA_NAME = SqlCubePlanTest.class.getSimpleName();
  private static final String INDEXED_SCHEMA_NAME = SCHEMA_NAME + "_indexed";
  private static final String SLOW_SCHEMA_NAME = SCHEMA_NAME + "_slow";
  private static final String LONG_TABLE = "Instrument records";
  private static final String LONG_COLUMN = "collection event";
  private static final String PATIENTS = "Patients";
  private static final String RECORDS = "Records";
  private static final String COUNT = "_count";
  private static final String INSTRUMENT = "instrument";
  private static final String EVENT = "event";
  private static final String PATIENT = "patient";
  private static final String ID = "id";
  private static final String CUBE_LOGGER = SqlCubeQuery.class.getName();
  private static final String GROUP_BY = "group by";
  private static final String REWRITE_SCHEMA_NAME = SCHEMA_NAME + "_rewrite";
  private static final String SELECT_DISTINCT = "select distinct";
  private static final String NODE_LOOKUP = "(select \"name\" from";
  private static final int EVENT_POSITION = 2;
  private static final int INSTRUMENT_POSITION = 3;
  private static final String SAMPLES = "samples";
  private static final String WEIGHT = "weight";
  private static final String WARD = "ward";
  private static final String NAME = "name";
  private static final String VISITS = "Visits";
  private static final String PARTICIPANTS = "Participants";
  private static final String IS_TRUE = ")) is true";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    createFixture(SCHEMA_NAME);
    createFixture(INDEXED_SCHEMA_NAME);
    createFixture(SLOW_SCHEMA_NAME);
    addBulkRecords(database.getSchema(SLOW_SCHEMA_NAME));
    createRewriteFixture();
  }

  private static void createRewriteFixture() {
    database.dropSchemaIfExists(REWRITE_SCHEMA_NAME);
    Schema schema = database.createSchema(REWRITE_SCHEMA_NAME);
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

  private static void addBulkRecords(Schema schema) {
    List<Row> patients = new ArrayList<>();
    List<Row> records = new ArrayList<>();
    for (int patient = 0; patient < 200; patient++) {
      patients.add(row(ID, "B" + patient));
      for (int instrument = 0; instrument < 10; instrument++) {
        for (int event = 0; event < 10; event++) {
          records.add(
              row(PATIENT, "B" + patient, INSTRUMENT, "x" + instrument, EVENT, "x" + event));
        }
      }
    }
    List<Row> instruments = new ArrayList<>();
    List<Row> events = new ArrayList<>();
    for (int code = 0; code < 10; code++) {
      instruments.add(row(ID, "x" + code));
      events.add(row(ID, "x" + code));
    }
    schema.getTable(PATIENTS).insert(patients);
    schema.getTable("Instruments").insert(instruments);
    schema.getTable("Events").insert(events);
    schema.getTable(RECORDS).insert(records);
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
  void expandedTermsAndKeyFilters_reachTheDatabaseAsConstantsAndStoredColumns() {
    Schema schema = database.getSchema(REWRITE_SCHEMA_NAME);
    SelectColumn[] select = {s(COUNT), s("alive")};
    Query engine =
        schema
            .cube(PATIENTS)
            .select(select)
            .where(
                f("terms", MATCH_ANY_INCLUDING_CHILDREN, "root"),
                f(WARD, f(NAME, EQUALS, "w1", "w2")));
    CapturedSql resolved = new CapturedSql();
    String json = resolved.run(engine);
    String resolvedSql = resolved.only(REWRITE_SCHEMA_NAME).toLowerCase();
    assertEquals(SqlCubeDifferentialTest.stored("expandedTermsAndKeyFilters"), json);
    assertEquals(
        "{\"Patients_cube\":[{\"_count\":1,\"alive\":false},{\"_count\":1,\"alive\":true}]}", json);
    assertFalse(resolvedSql.contains("get_terms_including_children"), resolvedSql);
    assertFalse(resolvedSql.contains("\"wards\""), resolvedSql);
    assertNodeFilterReachesTheDatabaseAsConstants(schema, select);
  }

  private void assertNodeFilterReachesTheDatabaseAsConstants(Schema schema, SelectColumn[] top) {
    SelectColumn samples =
        s(SAMPLES, s(COUNT), s(WARD, s(NAME))).where(f(WARD, f(NAME, EQUALS, "w1", "w2")));
    CapturedSql resolved = new CapturedSql();
    String json = resolved.run(schema.cube(PATIENTS).select(s(COUNT), top[1], samples));
    assertEquals(SqlCubeDifferentialTest.stored("expandedTermsAndKeyFilters#node"), json);
    String resolvedSql = String.join("\n", resolved.all(REWRITE_SCHEMA_NAME)).toLowerCase();
    assertFalse(resolvedSql.contains("get_terms_including_children"), resolvedSql);
    assertFalse(resolvedSql.contains(NODE_LOOKUP), resolvedSql);
  }

  @Test
  void expansionTooLargeToBind_keepsTheFunctionCall() {
    Schema schema = database.getSchema(REWRITE_SCHEMA_NAME);
    CapturedSql captured = new CapturedSql();
    String json =
        captured.run(
            schema
                .cube(PATIENTS)
                .select(s(COUNT), s("alive"))
                .where(f("bulk", MATCH_ANY_INCLUDING_CHILDREN, "top")));
    assertEquals("{\"Patients_cube\":[{\"_count\":1,\"alive\":true}]}", json);
    assertTrue(captured.only(REWRITE_SCHEMA_NAME).contains("get_terms_including_children"));
  }

  @Test
  void membersThatHoldTheirWholeKey_areNotMadeDistinct() {
    Schema schema = database.getSchema(REWRITE_SCHEMA_NAME);
    for (String list : List.of("samples", "tumours")) {
      CapturedSql captured = new CapturedSql();
      String json =
          captured.run(
              schema
                  .cube(PATIENTS)
                  .select(s(COUNT), s("alive"), s(list, s(COUNT), s("_sum", s(WEIGHT)))));
      assertEquals(SqlCubeDifferentialTest.stored("membersThatHoldTheirWholeKey#" + list), json);
      captured
          .all(REWRITE_SCHEMA_NAME)
          .forEach(sql -> assertFalse(sql.toLowerCase().contains(SELECT_DISTINCT), sql));
    }
  }

  @Test
  void membersWithoutKeyOfTheirOwn_butACountedListBelow_areNotMadeDistinct() {
    Schema schema = database.getSchema(REWRITE_SCHEMA_NAME);
    SelectColumn[] select = {
      s(COUNT), s("alive"), s("visits", s("results", s(COUNT), s("_sum", s("score"))))
    };
    CapturedSql captured = new CapturedSql();
    String json = captured.run(schema.cube(PATIENTS).select(select));
    assertEquals(SqlCubeDifferentialTest.stored("membersWithoutKeyOfTheirOwn"), json);
    captured
        .all(REWRITE_SCHEMA_NAME)
        .forEach(sql -> assertFalse(sql.toLowerCase().contains(SELECT_DISTINCT), sql));
  }

  @Test
  void membersThatAreNotCounted_orRepeatedByAJoin_stayDistinct() {
    Schema schema = database.getSchema(REWRITE_SCHEMA_NAME);
    List<SelectColumn[]> selections =
        List.of(
            new SelectColumn[] {s(COUNT), s("alive"), s(SAMPLES, s(WARD, s(NAME)))},
            new SelectColumn[] {s(COUNT), s("alive"), s("visits", s("results", s(WARD, s(NAME))))},
            new SelectColumn[] {
              s(COUNT), s("alive"), s(SAMPLES, s(COUNT), s("_sum", s(WEIGHT)), s("marks"))
            },
            new SelectColumn[] {
              s(COUNT), s("alive"), s(SAMPLES, s(COUNT), s("wards", s(COUNT), s(NAME)))
            });
    for (SelectColumn[] selection : selections) {
      CapturedSql captured = new CapturedSql();
      String json = captured.run(schema.cube(PATIENTS).select(selection));
      assertEquals(
          SqlCubeDifferentialTest.stored(
              "membersThatAreNotCounted#" + selections.indexOf(selection)),
          json);
      List<String> statements = captured.all(REWRITE_SCHEMA_NAME);
      assertTrue(
          statements.stream()
              .allMatch(
                  sql -> sql.toLowerCase().contains(GROUP_BY) && !sql.contains(SELECT_DISTINCT)),
          statements.toString());
    }
  }

  @Test
  void aColumnTheNodeFilterPinsToOneValue_countsAsAKeyOfTheRecords() {
    SelectColumn records =
        s("records", s(COUNT), s(INSTRUMENT, s(ID))).where(f(EVENT, f(ID, EQUALS, "e1")));
    CapturedSql captured = new CapturedSql();
    String json = captured.run(cube(SCHEMA_NAME, s(COUNT), records));
    assertEquals(SqlCubeDifferentialTest.stored("aColumnTheNodeFilterPinsToOneValue"), json);
    List<String> statements = captured.all(SCHEMA_NAME);
    assertEquals(1, statements.size());
    assertEquals(1, count(statements.get(0), GROUP_BY), statements.get(0));
  }

  @Test
  void aCompositeReferencePinnedToOneRow_countsAsAKeyOfTheRecords() {
    Schema schema = createCompositeKeyFixture();
    SelectColumn pinned =
        s("records", s(COUNT), s(INSTRUMENT, s(ID))).where(f(LONG_COLUMN, f(NAME, EQUALS, "1a")));
    SelectColumn notPinned =
        s("records", s(COUNT), s(INSTRUMENT, s(ID)))
            .where(f(LONG_COLUMN, f(NAME, EQUALS, "1a", "1b")));
    for (SelectColumn records : List.of(pinned, notPinned)) {
      CapturedSql captured = new CapturedSql();
      String json = captured.run(schema.cube(PARTICIPANTS).select(s(COUNT), records));
      assertEquals(
          SqlCubeDifferentialTest.stored(
              "aCompositeReferencePinnedToOneRow#" + (records == pinned)),
          json);
      int groups = count(captured.only(schema.getName()), GROUP_BY);
      assertEquals(records == pinned ? 1 : 2, groups, captured.only(schema.getName()));
    }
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
  void selectedRoots_areComputedOnceAndRead_whereverTheyAreNeeded() {
    SelectColumn[] select = {s(COUNT), s(SAMPLES, s(COUNT), s(WARD, s(NAME)))};
    CapturedSql captured = new CapturedSql();
    captured.run(
        database
            .getSchema(REWRITE_SCHEMA_NAME)
            .cube(PATIENTS)
            .select(select)
            .where(f("alive", EQUALS, true)));
    for (String sql : captured.all(REWRITE_SCHEMA_NAME)) {
      assertEquals(1, count(sql, "selected_roots\" as materialized"), sql);
      assertEquals(1, count(sql, "as \"r_patients_filter\""), sql);
    }
  }

  @Test
  void aFilterSetWithANestedPath_isComputedOnceAndRead_whereverTheFilterApplies() {
    Filter nested = f(PATIENT, f(WARD, f(NAME, EQUALS, "w1")));
    SelectColumn[] select = {
      s(COUNT), s("results", s(COUNT), s(WARD, s(NAME))).where(f("visit", nested))
    };
    CapturedSql captured = new CapturedSql();
    String json = captured.run(visitsCube(select));
    assertEquals(SqlCubeDifferentialTest.stored("aFilterSetWithANestedPath"), json);
    for (String sql : captured.all(REWRITE_SCHEMA_NAME)) {
      assertEquals(1, count(sql, "\"path_set_0\" as materialized"), sql);
      assertEquals(2, count(sql, "select \\* from \"path_set_0\""), sql);
      assertEquals(1, count(sql, "as \"n1_results_filter_filter_filter\""), sql);
    }
  }

  @Test
  void aFilterSetFromOneTable_staysInline() {
    SelectColumn[] select = {
      s(COUNT), s(SAMPLES, s(COUNT), s(WARD, s(NAME))).where(f(PATIENT, f("alive", EQUALS, true)))
    };
    CapturedSql captured = new CapturedSql();
    String json =
        captured.run(database.getSchema(REWRITE_SCHEMA_NAME).cube(PATIENTS).select(select));
    assertEquals(SqlCubeDifferentialTest.stored("aFilterSetFromOneTable"), json);
    for (String sql : captured.all(REWRITE_SCHEMA_NAME)) {
      assertEquals(0, count(sql, "path_set_"), sql);
      assertTrue(sql.contains("\"alive\""), sql);
    }
  }

  @Test
  void aMemberArm_meetsTheSelectedRootsAsASemiJoin() {
    String withPathSet =
        selectedRootsArm("withPathSet", f("visit", f(PATIENT, f(WARD, f(NAME, EQUALS, "w1")))));
    assertTrue(withPathSet.contains("path_set_0"), withPathSet);
    String withoutPathSet = selectedRootsArm("withoutPathSet", f("score", EQUALS, 1));
    assertFalse(withoutPathSet.contains("path_set_"), withoutPathSet);
    for (String sql : List.of(withPathSet, withoutPathSet)) {
      assertTrue(sql.contains("exists (select 1 from \"selected_roots\""), sql);
      assertFalse(sql.contains(IS_TRUE), sql);
    }
  }

  @Test
  void aLateralArmPerSetOfVariables_meetsTheSelectedRootsAsBefore() {
    Schema schema = createVariablesSchema();
    SelectColumn[] select = {s(COUNT), recordsToVariables()};
    Filter top = f(ID, EQUALS, "P1", "P3", "P5");
    CapturedSql captured = new CapturedSql();
    String json = captured.run(schema.cube(PATIENTS).select(select).where(top));
    assertEquals(SqlCubeDifferentialTest.stored("aLateralArmPerSetOfVariables"), json);
    String sql = String.join("\n", captured.all(schema.getName()));
    assertTrue(sql.toLowerCase().contains("lateral"), sql);
    assertTrue(sql.contains(") is true"), sql);
    assertFalse(sql.contains("exists (select 1 from \"selected_roots\""), sql);
  }

  private String selectedRootsArm(String key, Filter memberFilter) {
    SelectColumn[] select = {
      s(COUNT), s("results", s(COUNT), s(WARD, s(NAME))).where(memberFilter)
    };
    Filter top = f(ID, EQUALS, "v1", "v2", "v3");
    CapturedSql captured = new CapturedSql();
    String json = captured.run(visitsCube(select).where(top));
    assertEquals(SqlCubeDifferentialTest.stored("aMemberArm#" + key), json);
    return String.join("\n", captured.all(REWRITE_SCHEMA_NAME));
  }

  @Test
  void anArrayDimensionOfTheRoot_isDedupedInsideTheRow() {
    CapturedSql captured = new CapturedSql();
    String sql = termsPerPatient("deduped", captured, s("terms", s(NAME)));
    assertTrue(sql.contains("select distinct e0 from unnest"), sql);
    assertEquals(1, count(sql, GROUP_BY), sql);
  }

  @Test
  void anArrayDimensionOfTheRoot_withALevelAboveIt_isGroupedAfterTheUnnest() {
    CapturedSql captured = new CapturedSql();
    String sql = termsPerPatient("level2", captured, s("terms", s(NAME)).level(2));
    assertFalse(sql.contains("select distinct e0 from unnest"), sql);
    assertTrue(count(sql, GROUP_BY) >= 2, sql);
  }

  private static String termsPerPatient(String key, CapturedSql captured, SelectColumn terms) {
    Schema schema = database.getSchema(REWRITE_SCHEMA_NAME);
    SelectColumn[] select = {s(COUNT), terms};
    String json = captured.run(schema.cube(PATIENTS).select(select));
    assertEquals(SqlCubeDifferentialTest.stored("anArrayDimensionOfTheRoot#" + key), json);
    return captured.only(REWRITE_SCHEMA_NAME);
  }

  private static Query visitsCube(SelectColumn[] select) {
    return database.getSchema(REWRITE_SCHEMA_NAME).cube(VISITS).select(select);
  }

  @Test
  void aNullableRefBelowAListThatMayBeAbsent_isJoinedPerBranchNotThroughAUnion() {
    String schemaName = SCHEMA_NAME + "_split";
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
    CapturedSql captured = new CapturedSql();
    String json = captured.run(schema.cube("Samples").select(select));
    assertEquals(SqlCubeDifferentialTest.stored("aNullableRefBelowAListThatMayBeAbsent"), json);
    String sql = String.join("\n", captured.all(schemaName));
    String start = "join (select \"n2_variant\"";
    int from = sql.indexOf(start);
    assertTrue(from >= 0, sql);
    while (from >= 0) {
      int end = sql.indexOf("as \"b2_variant\"", from);
      assertFalse(sql.substring(from, end).contains("union all"), sql);
      from = sql.indexOf(start, end);
    }
  }

  @Test
  void keysThatMakeRecordsUnique_countRowsDirectly() {
    CapturedSql captured = new CapturedSql();
    String json = captured.run(cube(SCHEMA_NAME, recordsPerInstrumentAndEvent()));
    assertEquals(
        "{\"Patients_cube\":["
            + "{\"_count\":2,\"records\":{\"_count\":2,\"instrument\":{\"id\":\"i1\"},\"event\":{\"id\":\"e1\"}}},"
            + "{\"_count\":1,\"records\":{\"_count\":1,\"instrument\":{\"id\":\"i1\"},\"event\":{\"id\":\"e2\"}}},"
            + "{\"_count\":1,\"records\":{\"_count\":1,\"instrument\":{\"id\":\"i2\"},\"event\":{\"id\":\"e1\"}}},"
            + "{\"_count\":1,\"records\":null}]}",
        json);
    List<String> statements = captured.all(SCHEMA_NAME);
    assertEquals(1, statements.size());
    assertEquals(1, count(statements.get(0), GROUP_BY), statements.get(0));
  }

  @Test
  void measuresOnTwoNodes_runOneStatement() {
    CapturedSql captured = new CapturedSql();
    SelectColumn[] select = {
      s(COUNT), s("records", s(COUNT), s(INSTRUMENT, s(ID)), s(EVENT, s(ID)))
    };
    String json = captured.run(cube(SCHEMA_NAME, select));
    assertEquals(SqlCubeDifferentialTest.stored("measuresOnTwoNodes"), json);
    assertEquals(1, captured.all(SCHEMA_NAME).size());
  }

  @Test
  void countedListsWithoutDimensions_keepTheirOwnStatementAndAddNoUnionBranches() {
    CapturedSql captured = new CapturedSql();
    SelectColumn[] select = {
      s(COUNT),
      s("records", s(COUNT)).as("a"),
      s("records", s(COUNT)).as("b"),
      s("records", s(COUNT)).as("c")
    };
    String json = captured.run(cube(SCHEMA_NAME, select));
    assertEquals(SqlCubeDifferentialTest.stored("countedListsWithoutDimensions"), json);
    List<String> statements = captured.all(SCHEMA_NAME);
    assertEquals(4, statements.size());
    assertEquals(0, count(statements.get(0), "union all"), statements.get(0));
  }

  @Test
  void measuresOnThreeNodesOfOnePath_runOneStatement() {
    CapturedSql captured = new CapturedSql();
    SelectColumn[] select = {
      s(COUNT),
      s("visits", s(COUNT), s("results", s(COUNT), s(WARD, s(NAME)))),
      s(SAMPLES, s(COUNT), s(WARD, s(NAME)))
    };
    String json = captured.run(cube(REWRITE_SCHEMA_NAME, select));
    assertEquals(SqlCubeDifferentialTest.stored("measuresOnThreeNodesOfOnePath"), json);
    assertEquals(1, captured.all(REWRITE_SCHEMA_NAME).size());
  }

  @Test
  void keysThatLeaveRecordsRepeated_stillGroupBeforeCounting() {
    CapturedSql captured = new CapturedSql();
    String json = captured.run(cube(SCHEMA_NAME, recordsPerInstrument()));
    assertEquals(
        "{\"Patients_cube\":["
            + "{\"_count\":2,\"records\":{\"_count\":3,\"instrument\":{\"id\":\"i1\"}}},"
            + "{\"_count\":1,\"records\":{\"_count\":1,\"instrument\":{\"id\":\"i2\"}}},"
            + "{\"_count\":1,\"records\":null}]}",
        json);
    List<String> statements = captured.all(SCHEMA_NAME);
    assertEquals(1, statements.size());
    assertTrue(count(statements.get(0), GROUP_BY) >= 2, statements.get(0));
  }

  @Test
  void groupByFollowsADeclaredIndex_andOtherwiseTheSelectionOrder() {
    SelectColumn[] eventFirst = {
      s(COUNT), s("records", s(COUNT), s(EVENT, s(ID)), s(INSTRUMENT, s(ID)))
    };
    CapturedSql plain = new CapturedSql();
    plain.run(cube(INDEXED_SCHEMA_NAME, eventFirst));
    List<Integer> plainGroup = lastGroupOrdinals(plain.all(INDEXED_SCHEMA_NAME).get(0));
    assertTrue(plainGroup.indexOf(EVENT_POSITION) < plainGroup.indexOf(INSTRUMENT_POSITION));

    database.getSchema(INDEXED_SCHEMA_NAME).migrate(cubeIndexes("instrument,event,patient"));
    CapturedSql indexed = new CapturedSql();
    String json = indexed.run(cube(INDEXED_SCHEMA_NAME, eventFirst));
    List<Integer> indexedGroup = lastGroupOrdinals(indexed.all(INDEXED_SCHEMA_NAME).get(0));
    assertTrue(indexedGroup.indexOf(INSTRUMENT_POSITION) < indexedGroup.indexOf(EVENT_POSITION));
    assertEquals(plainResult(), json);
  }

  private static String plainResult() {
    return "{\"Patients_cube\":["
        + "{\"_count\":2,\"records\":{\"_count\":2,\"event\":{\"id\":\"e1\"},\"instrument\":{\"id\":\"i1\"}}},"
        + "{\"_count\":1,\"records\":{\"_count\":1,\"event\":{\"id\":\"e1\"},\"instrument\":{\"id\":\"i2\"}}},"
        + "{\"_count\":1,\"records\":{\"_count\":1,\"event\":{\"id\":\"e2\"},\"instrument\":{\"id\":\"i1\"}}},"
        + "{\"_count\":1,\"records\":null}]}";
  }

  @Test
  void cubeIndexes_createAndReplaceTheirIndexesOnSchemaSave() {
    String schemaName = SCHEMA_NAME + "_saved";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema.create(
        table(
            LONG_TABLE,
            column(PATIENT).setType(REF).setRefTable(PATIENTS).setPkey(),
            column(INSTRUMENT).setType(REF).setRefTable("Instruments").setPkey(),
            column(LONG_COLUMN).setType(REF).setRefTable("Events").setPkey()));
    assertEquals(Map.of(), cubeIndexColumns(schemaName));

    schema.migrate(cubeIndexes(RECORDS, "instrument,patient; event,instrument,patient"));
    schema.migrate(
        cubeIndexes(
            LONG_TABLE,
            "collection event,instrument,patient; instrument,collection event,patient"));
    assertEquals(
        Map.of(
            "Records_1_CUBEINDEX", "instrument,patient",
            "Records_2_CUBEINDEX", "event,instrument,patient",
            "Instrument records_1_CUBEINDEX", "collection event,instrument,patient",
            "Instrument records_2_CUBEINDEX", "instrument,collection event,patient"),
        cubeIndexColumns(schemaName));

    schema.migrate(cubeIndexes(RECORDS, "event,patient"));
    schema.migrate(cubeIndexes(LONG_TABLE, "instrument,collection event,patient"));
    assertEquals(
        Map.of(
            "Records_1_CUBEINDEX", "event,patient",
            "Instrument records_2_CUBEINDEX", "instrument,collection event,patient"),
        cubeIndexColumns(schemaName));

    schema.migrate(cubeIndexes(RECORDS, ""));
    schema.migrate(cubeIndexes(LONG_TABLE, ""));
    assertEquals(Map.of(), cubeIndexColumns(schemaName));
  }

  @Test
  void rootMeasuredThroughRefback_countsDirectly() {
    CapturedSql captured = new CapturedSql();
    String json =
        captured.run(
            cube(SCHEMA_NAME, s(COUNT), s("records", s(INSTRUMENT, s(ID)), s(EVENT, s(ID)))));
    assertEquals(
        "{\"Patients_cube\":["
            + "{\"_count\":2,\"records\":{\"instrument\":{\"id\":\"i1\"},\"event\":{\"id\":\"e1\"}}},"
            + "{\"_count\":1,\"records\":{\"instrument\":{\"id\":\"i1\"},\"event\":{\"id\":\"e2\"}}},"
            + "{\"_count\":1,\"records\":{\"instrument\":{\"id\":\"i2\"},\"event\":{\"id\":\"e1\"}}},"
            + "{\"_count\":1,\"records\":null}]}",
        json);
    assertEquals(1, count(captured.only(SCHEMA_NAME), GROUP_BY));
  }

  @Test
  void rootsWithoutMembers_doNotMultiplyTheCountsOfOtherNodes() {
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
        "{\"Patients_cube\":["
            + "{\"_count\":1,\"samples\":{\"name\":\"s1\"},\"site\":{\"_count\":1,\"_sum\":{\"size\":10},\"_avg\":{\"size\":10.0000000000000000}}},"
            + "{\"_count\":2,\"samples\":null,\"site\":{\"_count\":1,\"_sum\":{\"size\":10},\"_avg\":{\"size\":10.0000000000000000}}}]}",
        schema
            .cube(PATIENTS)
            .select(
                s(COUNT),
                s("samples", s("name")),
                s("site", s(COUNT), s("_sum", s("size")), s("_avg", s("size"))))
            .retrieveJSON());
    assertEquals(
        "{\"Patients_cube\":["
            + "{\"_count\":1,\"samples\":{\"name\":\"s1\"},\"tags\":{\"_count\":1}},"
            + "{\"_count\":2,\"samples\":null,\"tags\":{\"_count\":1}}]}",
        schema
            .cube(PATIENTS)
            .select(s(COUNT), s("samples", s("name")), s("tags", s(COUNT)))
            .retrieveJSON());
  }

  @Test
  void rootWithDuplicateArrayElement_countsOncePerGroup() {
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
        "{\"Tagged_cube\":[" + "{\"_count\":2,\"tags\":\"a\"}," + "{\"_count\":1,\"tags\":\"b\"}]}",
        schema.cube("Tagged").select(s(COUNT), s("tags")).retrieveJSON());
  }

  @Test
  void refbackOverARefArray_joinsTheUnnestedArrayOnEquality() {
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
    CapturedSql captured = new CapturedSql();
    String json = captured.run(schema.cube("Tags").select(s(COUNT), s("items", s(COUNT), s(ID))));
    assertEquals(
        "{\"Tags_cube\":["
            + "{\"_count\":2,\"items\":{\"_count\":1,\"id\":\"i1\"}},"
            + "{\"_count\":1,\"items\":{\"_count\":1,\"id\":\"i2\"}},"
            + "{\"_count\":1,\"items\":null}]}",
        json);
    String sql = String.join("\n", captured.all(schemaName));
    assertFalse(sql.toLowerCase().contains("any("), sql);
    assertFalse(sql.toLowerCase().contains(" left join "), sql);
  }

  @Test
  void refArrayDimension_isUnnestedAndTheTermTableIsOnlyReadForLabels() {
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
    CapturedSql captured = new CapturedSql();
    String json = captured.run(schema.cube(PATIENTS).select(s(COUNT), s("tags", s(ID))));
    assertEquals(
        "{\"Patients_cube\":["
            + "{\"_count\":2,\"tags\":{\"id\":\"t1\"}},"
            + "{\"_count\":1,\"tags\":{\"id\":\"t2\"}},"
            + "{\"_count\":1,\"tags\":null}]}",
        json);
    String sql = String.join("\n", captured.all(schemaName));
    assertFalse(sql.contains("ANY"), sql);
    assertTrue(sql.contains("unnest"), sql);
  }

  @Test
  void nodeFilterEqualToTheTopFilter_needsNoExistsAndNoOuterJoinToTheMembers() {
    String schemaName = SCHEMA_NAME + "_implied";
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
    CapturedSql captured = new CapturedSql();
    String json =
        captured.run(
            schema
                .cube(PATIENTS)
                .select(
                    s(COUNT),
                    s("alive"),
                    s("visits", s(COUNT), s("kind")).where(f("kind", EQUALS, "x")))
                .where(f("visits", f("kind", EQUALS, "x"))));
    assertEquals(
        "{\"Patients_cube\":["
            + "{\"_count\":1,\"alive\":false,\"visits\":{\"_count\":1,\"kind\":\"x\"}},"
            + "{\"_count\":1,\"alive\":true,\"visits\":{\"_count\":1,\"kind\":\"x\"}}]}",
        json);
    String sql = String.join("\n", captured.all(schemaName)).toLowerCase();
    assertFalse(sql.contains("exists"), sql);
    assertFalse(sql.contains("left outer join"), sql);
    CapturedSql soloCaptured = new CapturedSql();
    String solo =
        soloCaptured.run(
            schema
                .cube(PATIENTS)
                .select(s(COUNT), s("visits", s(COUNT), s("kind")).where(f("kind", EQUALS, "x")))
                .where(f("visits", f("kind", EQUALS, "x"))));
    assertEquals(
        "{\"Patients_cube\":[{\"_count\":2,\"visits\":{\"_count\":2,\"kind\":\"x\"}}]}", solo);
    String soloSql = String.join("\n", soloCaptured.all(schemaName)).toLowerCase();
    assertFalse(soloSql.contains("exists"), soloSql);
  }

  @Test
  void cubeIndexes_rebuildOnlyTheEntriesThatChanged() {
    String schemaName = SCHEMA_NAME + "_kept";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema.migrate(cubeIndexes("instrument,patient; event,instrument,patient"));
    Map<String, Long> before = cubeIndexIdentities(schemaName);
    assertEquals(2, before.size());

    schema.migrate(cubeIndexes("instrument,patient; event,patient"));
    Map<String, Long> changed = cubeIndexIdentities(schemaName);
    assertEquals(
        before.get("instrument,patient"), changed.get("instrument,patient"), "unchanged entry");
    assertEquals(2, changed.size());
    assertTrue(changed.containsKey("event,patient"));

    schema.migrate(cubeIndexes("instrument,patient; event,patient"));
    assertEquals(changed, cubeIndexIdentities(schemaName));
    schema.migrate(cubeIndexes("event,patient; instrument,patient"));
    assertEquals(changed, cubeIndexIdentities(schemaName));
  }

  @Test
  void renamedAndDroppedColumns_followTheirCubeIndexes() {
    String schemaName = SCHEMA_NAME + "_columns";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema
        .getTable(RECORDS)
        .getMetadata()
        .add(column("kind").setType(ENUM).setAllowedValues("x", "y"));
    schema.getTable(RECORDS).update(row(PATIENT, "P1", INSTRUMENT, "i1", EVENT, "e1", "kind", "x"));
    schema.migrate(cubeIndexes("kind,patient; instrument,patient"));

    schema
        .getTable(RECORDS)
        .getMetadata()
        .alterColumn("kind", column("type").setType(ENUM).setAllowedValues("x", "y"));
    assertEquals("type,patient; instrument,patient", cubeIndexesOf(schemaName));
    assertEquals(
        Map.of("Records_1_CUBEINDEX", "type,patient", "Records_2_CUBEINDEX", "instrument,patient"),
        cubeIndexColumns(schemaName));
    assertTrue(
        cube(schemaName, s("records", s("type"), s(COUNT)))
            .retrieveJSON()
            .contains("\"type\":\"x\""));

    schema.getTable(RECORDS).getMetadata().dropColumn("type");
    assertEquals("instrument,patient", cubeIndexesOf(schemaName));
    assertEquals(Map.of("Records_2_CUBEINDEX", "instrument,patient"), cubeIndexColumns(schemaName));
    assertTrue(
        cube(schemaName, s(COUNT), s("records", s(INSTRUMENT, s(ID)), s(COUNT)))
            .retrieveJSON()
            .contains("\"id\":\"i1\""));
  }

  private static String cubeIndexesOf(String schemaName) {
    return database.getSchema(schemaName).getTable(RECORDS).getMetadata().getCubeIndexes();
  }

  private static Map<String, Long> cubeIndexIdentities(String schemaName) {
    Map<String, Long> result = new TreeMap<>();
    ((SqlDatabase) database)
        .getJooq()
        .fetch(
            "select string_agg(a.attname, ',' order by k.ord) as columns, i.indexrelid::bigint as identity "
                + "from pg_index i join pg_class c on c.oid = i.indexrelid "
                + "join pg_class t on t.oid = i.indrelid "
                + "join pg_namespace n on n.oid = t.relnamespace "
                + "cross join lateral unnest(i.indkey) with ordinality as k(attnum, ord) "
                + "join pg_attribute a on a.attrelid = t.oid and a.attnum = k.attnum "
                + "where n.nspname = ? and c.relname like '%\\_CUBEINDEX' group by i.indexrelid",
            schemaName)
        .forEach(
            record ->
                result.put(
                    record.get("columns", String.class), record.get("identity", Long.class)));
    return result;
  }

  @Test
  void cubeIndexesNamingAnUnknownColumn_failTheSchemaSave() {
    String schemaName = SCHEMA_NAME + "_invalid";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    SchemaMetadata invalid = cubeIndexes("nothing,patient");
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> schema.migrate(invalid));
    assertTrue(exception.getMessage().contains("'nothing' is not a column"));
    assertEquals(Map.of(), cubeIndexColumns(schemaName));
  }

  @Test
  void cubeThatTimesOut_namesListStepsIndexEntryAndWaysOut() throws Exception {
    String message =
        timeoutMessage(database.getSchema(SLOW_SCHEMA_NAME), recordsPerInstrumentAndEvent());
    assertEquals(
        "Transaction failed: Cube on Patients did not finish within 10 seconds. List steps in"
            + " the query: Patients.records. A cubeIndexes entry would serve it: table Records:"
            + " instrument,event,patient. Add a filter to the cube, or split it per group: run"
            + " one cube per value of a dimension. A Manager of the schema or an admin can run the"
            + " cube with a longer time limit, up to the server maximum of 600 seconds, with the"
            + " timeout argument.",
        message);
  }

  @Test
  void rootsWithoutMembers_areOnlyTheRootsTheFilterSelects() {
    CapturedSql captured = new CapturedSql();
    String json =
        captured.run(cube(SCHEMA_NAME, recordsPerInstrument()).where(f(ID, EQUALS, "P1", "P2")));
    assertEquals(
        "{\"Patients_cube\":["
            + "{\"_count\":2,\"records\":{\"_count\":3,\"instrument\":{\"id\":\"i1\"}}},"
            + "{\"_count\":1,\"records\":{\"_count\":1,\"instrument\":{\"id\":\"i2\"}}}]}",
        json);
  }

  @Test
  void listWithAllTheDimensions_isGroupedOnItsOwnTableBeforeItMeetsTheRoots() {
    CapturedSql captured = new CapturedSql();
    captured.run(cube(SCHEMA_NAME, recordsPerInstrumentAndEvent()));
    String sql = captured.only(SCHEMA_NAME);
    assertFalse(sql.replace("left outer join", "").contains(" join "), sql);
    assertFalse(sql.toLowerCase().contains("distinct"), sql);
  }

  @Test
  void twoListsOnOneRoot_areReducedToDistinctKeysBeforeTheyMeetTheRoot() throws IOException {
    CapturedSql captured = new CapturedSql();
    String json =
        captured.run(
            cube(
                SCHEMA_NAME,
                s(COUNT),
                s("records", s(COUNT), s(INSTRUMENT, s(ID))).as("a"),
                s("records", s(COUNT), s(EVENT, s(ID))).as("b")));
    List<String> found = new ArrayList<>();
    for (JsonNode group : new ObjectMapper().readTree(json).get("Patients_cube")) {
      found.add(
          group.get(COUNT).asInt()
              + " a:"
              + member(group.get("a"), INSTRUMENT)
              + " b:"
              + member(group.get("b"), EVENT));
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
    List<String> statements = captured.all(SCHEMA_NAME);
    assertEquals(1, statements.size());
    statements.forEach(
        sql -> {
          assertEquals(0, count(sql, SELECT_DISTINCT));
          assertTrue(count(sql, GROUP_BY) >= 2, sql);
        });
  }

  private static String member(JsonNode node, String dimension) {
    if (node == null || node.isNull()) {
      return "none";
    }
    return node.get(dimension).get(ID).asText() + ":" + node.get(COUNT).asInt();
  }

  @Test
  void filterThroughAList_isOneCorrelatedExistsOnTheMemberTable() {
    CapturedSql captured = new CapturedSql();
    String json =
        captured.run(
            cube(SCHEMA_NAME, s(COUNT)).where(f("records", f(INSTRUMENT, f(ID, EQUALS, "i2")))));
    assertEquals("{\"Patients_cube\":[{\"_count\":1}]}", json);
    String sql = captured.only(SCHEMA_NAME).toLowerCase();
    assertTrue(sql.contains("where exists (select"), sql);
    assertFalse(sql.contains("select \"patient\" from"), sql);
  }

  @Test
  void cubeThatTimesOutOnADeclaredIndex_namesNoEntry() throws Exception {
    String schemaName = SCHEMA_NAME + "_hint";
    createFixture(schemaName);
    addBulkRecords(database.getSchema(schemaName));
    database.getSchema(schemaName).migrate(cubeIndexes("instrument,event,patient"));
    String message = timeoutMessage(database.getSchema(schemaName), recordsPerInstrumentAndEvent());
    assertTrue(message.contains("No cubeIndexes entry applies."), message);
    assertFalse(message.contains("declared"), message);
    assertFalse(message.contains("would serve it"), message);
  }

  @Test
  void cubeThatTimesOut_logsOneWarnWithTheNamesAndPathsAndNoFilterValue() {
    CapturedSql captured = new CapturedSql();
    captured.around(
        () ->
            assertThrows(
                MolgenisException.class,
                () ->
                    database.tx(
                        tx -> {
                          Query query =
                              cube(tx.getSchema(SLOW_SCHEMA_NAME), recordsPerInstrumentAndEvent())
                                  .where(
                                      f(
                                          "records",
                                          f(INSTRUMENT, f(ID, NOT_EQUALS, "SECRETVALUE"))));
                          ((SqlDatabase) tx)
                              .getJooq()
                              .execute("SET LOCAL statement_timeout = '1ms'");
                          query.retrieveJSON();
                        })));
    assertEquals(
        List.of(
            "Cube timed out: schema SqlCubePlanTest_slow, table Patients, limit 10 seconds,"
                + " dimensions [records.instrument.id,"
                + " records.event.id], filters [records.instrument.id]"),
        captured.timeouts());
  }

  @Test
  void cubeThatTimesOutOnAListWithoutAStoredKeyColumn_namesNoEntry() throws Exception {
    String schemaName = SCHEMA_NAME + "_nokey";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table(PATIENTS, column(ID).setPkey()),
        table(
            "Samples",
            column(PATIENT).setType(REF).setRefTable(PATIENTS).setPkey(),
            column("nr").setType(INT).setPkey(),
            column("name")));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("samples").setType(REFBACK).setRefTable("Samples").setRefBack(PATIENT));
    List<Row> patients = new ArrayList<>();
    List<Row> samples = new ArrayList<>();
    for (int patient = 0; patient < 200; patient++) {
      patients.add(row(ID, "B" + patient));
      for (int nr = 0; nr < 100; nr++) {
        samples.add(row(PATIENT, "B" + patient, "nr", nr, "name", "n" + nr));
      }
    }
    schema.getTable(PATIENTS).insert(patients);
    schema.getTable("Samples").insert(samples);
    String message = timeoutMessage(schema, s(COUNT), s("samples", s("name")));
    assertTrue(message.contains("No cubeIndexes entry applies."), message);
    assertFalse(message.contains("samples,patient"), message);
  }

  @Test
  void cubeThatTimesOutOnAYearDimensionOfTheList_namesNoEntry() throws Exception {
    String schemaName = SCHEMA_NAME + "_yearkey";
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table(PATIENTS, column(ID).setPkey()),
        table(
            "Samples",
            column(ID).setPkey(),
            column(PATIENT).setType(REF).setRefTable(PATIENTS),
            column("kind").setType(ENUM).setAllowedValues("blood", "urine"),
            column("taken").setType(DATE)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("samples").setType(REFBACK).setRefTable("Samples").setRefBack(PATIENT));
    List<Row> patients = new ArrayList<>();
    List<Row> samples = new ArrayList<>();
    for (int patient = 0; patient < 200; patient++) {
      patients.add(row(ID, "Y" + patient));
      for (int nr = 0; nr < 100; nr++) {
        samples.add(
            row(
                ID,
                "Y" + patient + "_" + nr,
                PATIENT,
                "Y" + patient,
                "kind",
                nr % 2 == 0 ? "blood" : "urine",
                "taken",
                "20" + (10 + nr % 10) + "-01-01"));
      }
    }
    schema.getTable(PATIENTS).insert(patients);
    schema.getTable("Samples").insert(samples);
    String message = timeoutMessage(schema, s(COUNT), s("samples", s("taken")));
    assertTrue(message.contains("did not finish within"), message);
    assertTrue(
        message.contains("No cubeIndexes entry applies.")
            || message.contains("while it was planned"),
        message);
    assertFalse(message.contains("taken"), message);
    String withKind = timeoutMessage(schema, s(COUNT), s("samples", s("kind"), s("taken")));
    assertTrue(withKind.contains("did not finish within"), withKind);
    assertFalse(withKind.contains("A cubeIndexes entry would serve it"), withKind);
  }

  /**
   * Another transaction locks the root table, so planning finishes within the 1 s limit and the
   * cube's own statement is the one that times out.
   */
  private static String timeoutMessage(Schema schema, SelectColumn... columns) throws Exception {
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
                                DSL.table(DSL.name(schema.getName(), PATIENTS)));
                        locked.countDown();
                        awaitRelease(release);
                      }));
      try {
        assertTrue(locked.await(30, TimeUnit.SECONDS));
        return assertThrows(
                MolgenisException.class,
                () ->
                    database.tx(
                        tx -> {
                          Schema inTx = tx.getSchema(schema.getName());
                          inTx.getTableNames();
                          Query query = cube(inTx, columns);
                          ((SqlDatabase) tx)
                              .getJooq()
                              .execute("SET LOCAL statement_timeout = '1s'");
                          query.retrieveJSON();
                        }))
            .getMessage();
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
    for (JsonNode group : new ObjectMapper().readTree(query.retrieveJSON()).get("Patients_cube")) {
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
              + " roots="
              + group.get(COUNT).asInt());
    }
    Collections.sort(found);
    return found;
  }

  private static Query variablesCube(Schema schema, SelectColumn records) {
    return schema.cube(PATIENTS).select(s(COUNT), s("sex"), records);
  }

  private static SelectColumn recordsToVariables() {
    return s("records", s(INSTRUMENT, s("variables", s(ID))));
  }

  @Test
  void rootsPerVariable_lookUpEachDistinctSetOnce_andCountEveryOtherGroupToo() throws IOException {
    Schema schema = createVariablesSchema();
    CapturedSql captured = new CapturedSql();
    Query query = variablesCube(schema, recordsToVariables());
    List<String> found = captured.runGroups(query);
    assertEquals(
        List.of(
            "F records=true instrument=false variable=none roots=1",
            "F records=true instrument=true variable=none roots=2",
            "F records=true instrument=true variable=v1 roots=1",
            "F records=true instrument=true variable=v2 roots=1",
            "F records=true instrument=true variable=v3 roots=1",
            "M records=false instrument=false variable=none roots=1",
            "M records=true instrument=true variable=v1 roots=1",
            "M records=true instrument=true variable=v2 roots=1",
            "M records=true instrument=true variable=v3 roots=1"),
        found);
    String sql = captured.only(schema.getName()).toLowerCase();
    assertTrue(sql.contains("lateral"), sql);
    assertFalse(sql.contains("distinct \"v"), sql);
  }

  @Test
  void rootsPerVariable_withMembersLimitedByAFilter_andSelectedRoots() throws IOException {
    Schema schema = createVariablesSchema();
    assertEquals(
        List.of(
            "F records=true instrument=false variable=none roots=1",
            "F records=true instrument=true variable=none roots=1",
            "F records=true instrument=true variable=v1 roots=1",
            "F records=true instrument=true variable=v2 roots=1",
            "F records=true instrument=true variable=v3 roots=1",
            "M records=false instrument=false variable=none roots=1",
            "M records=true instrument=true variable=v1 roots=1",
            "M records=true instrument=true variable=v2 roots=1",
            "M records=true instrument=true variable=v3 roots=1"),
        variableGroups(
            variablesCube(schema, recordsToVariables().where(f(EVENT, f(ID, EQUALS, "e1"))))));
    assertEquals(
        List.of(
            "F records=true instrument=false variable=none roots=1",
            "F records=true instrument=true variable=none roots=2",
            "F records=true instrument=true variable=v1 roots=1",
            "F records=true instrument=true variable=v2 roots=1",
            "F records=true instrument=true variable=v3 roots=1"),
        variableGroups(
            variablesCube(schema, recordsToVariables()).where(f(ID, EQUALS, "P1", "P3", "P5"))));
  }

  @Test
  void rootsPerVariable_withoutRootDimension_ignoreMembersWithoutARoot() throws IOException {
    Schema schema = createVariablesSchema();
    assertEquals(
        List.of(
            "- records=false instrument=false variable=none roots=1",
            "- records=true instrument=false variable=none roots=1",
            "- records=true instrument=true variable=none roots=2",
            "- records=true instrument=true variable=v1 roots=2",
            "- records=true instrument=true variable=v2 roots=2",
            "- records=true instrument=true variable=v3 roots=2"),
        variableGroups(schema.cube(PATIENTS).select(s(COUNT), recordsToVariables())));
  }

  @Test
  void aListWithSetsOfVariables_isCountedPerCellOverTheSetsOnce() {
    Schema schema = createVariablesSchema();
    CapturedSql captured = new CapturedSql();
    String json = captured.run(schema.cube(PATIENTS).select(s(COUNT), recordsToVariables()));
    assertEquals(SqlCubeDifferentialTest.stored("aListWithSetsOfVariables"), json);
    String sql = String.join("\n", captured.all(SCHEMA_NAME + "_variables"));
    assertTrue(sql.contains("\"set_source\""), sql);
  }

  @Test
  void rootsPerVariable_withRootSums_sumsTheRootsOfEachGroup() throws IOException {
    Schema schema = createVariablesSchema();
    JsonNode groups =
        new ObjectMapper()
            .readTree(
                schema
                    .cube(PATIENTS)
                    .select(s(COUNT), s("_sum", s("age")), recordsToVariables())
                    .retrieveJSON())
            .get("Patients_cube");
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
  void rootsPerVariable_withSharedKeyColumn_countsARootOnceAcrossSets() throws IOException {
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
                    .cube(PATIENTS)
                    .select(s(COUNT), s("records", s(INSTRUMENT, s("variables", s("name")))))
                    .retrieveJSON())
            .get("Patients_cube");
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
  void rootsPerVariable_withAnotherDimensionOfTheMembers_countsRootsPerEventAndVariable()
      throws IOException {
    Schema schema = createVariablesSchema();
    JsonNode groups =
        new ObjectMapper()
            .readTree(
                schema
                    .cube(PATIENTS)
                    .select(
                        s(COUNT),
                        s("records", s(EVENT, s(ID)), s(INSTRUMENT, s("variables", s(ID)))))
                    .retrieveJSON())
            .get("Patients_cube");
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

  private static SchemaMetadata cubeIndexes(String cubeIndexes) {
    return cubeIndexes(RECORDS, cubeIndexes);
  }

  private static SchemaMetadata cubeIndexes(String tableName, String cubeIndexes) {
    SchemaMetadata metadata = new SchemaMetadata();
    metadata.create(table(tableName).setCubeIndexes(cubeIndexes));
    return metadata;
  }

  private static Query cube(String schemaName, SelectColumn... columns) {
    return cube(database.getSchema(schemaName), columns);
  }

  private static Query cube(Schema schema, SelectColumn... columns) {
    return schema.cube(PATIENTS).select(columns);
  }

  private static int count(String text, String part) {
    return text.toLowerCase().split(part, -1).length - 1;
  }

  private static List<Integer> lastGroupOrdinals(String sql) {
    Matcher matcher = Pattern.compile("group by ((?:\\d+(?:, )?)+)").matcher(sql.toLowerCase());
    String last = null;
    while (matcher.find()) {
      last = matcher.group(1);
    }
    assertNotNull(last, sql);
    return Arrays.stream(last.split(", ")).map(Integer::valueOf).toList();
  }

  private static Map<String, String> cubeIndexColumns(String schemaName) {
    Map<String, String> result = new TreeMap<>();
    ((SqlDatabase) database)
        .getJooq()
        .fetch(
            "select c.relname as name, string_agg(a.attname, ',' order by k.ord) as columns "
                + "from pg_index i join pg_class c on c.oid = i.indexrelid "
                + "join pg_class t on t.oid = i.indrelid "
                + "join pg_namespace n on n.oid = t.relnamespace "
                + "cross join lateral unnest(i.indkey) with ordinality as k(attnum, ord) "
                + "join pg_attribute a on a.attrelid = t.oid and a.attnum = k.attnum "
                + "where n.nspname = ? and c.relname like '%\\_CUBEINDEX' group by c.relname",
            schemaName)
        .forEach(
            record ->
                result.put(record.get("name", String.class), record.get("columns", String.class)));
    return result;
  }

  private static final class CapturedSql {
    private final List<String> statements = new ArrayList<>();
    private final Appender appender =
        new AbstractAppender("cubeSql", null, null, true, Property.EMPTY_ARRAY) {
          @Override
          public void append(LogEvent event) {
            synchronized (statements) {
              statements.add(event.getMessage().getFormattedMessage());
            }
          }
        };

    String run(Query query) {
      return around(query::retrieveJSON);
    }

    @SuppressWarnings("PMD.CloseResource") // the shared logger context must stay open
    <T> T around(Supplier<T> action) {
      Configurator.setLevel(CUBE_LOGGER, Level.DEBUG);
      LoggerContext context = LoggerContext.getContext(false);
      appender.start();
      context
          .getConfiguration()
          .getLoggerConfig(CUBE_LOGGER)
          .addAppender(appender, Level.DEBUG, null);
      context.updateLoggers();
      try {
        return action.get();
      } finally {
        context.getConfiguration().getLoggerConfig(CUBE_LOGGER).removeAppender("cubeSql");
        context.updateLoggers();
        appender.stop();
      }
    }

    List<String> timeouts() {
      synchronized (statements) {
        return statements.stream().filter(line -> line.startsWith("Cube timed out")).toList();
      }
    }

    @SuppressWarnings("PMD.CloseResource") // the shared logger context must stay open
    List<String> runGroups(Query query) throws IOException {
      Configurator.setLevel(CUBE_LOGGER, Level.DEBUG);
      LoggerContext context = LoggerContext.getContext(false);
      appender.start();
      context
          .getConfiguration()
          .getLoggerConfig(CUBE_LOGGER)
          .addAppender(appender, Level.DEBUG, null);
      context.updateLoggers();
      try {
        return variableGroups(query);
      } finally {
        context.getConfiguration().getLoggerConfig(CUBE_LOGGER).removeAppender("cubeSql");
        context.updateLoggers();
        appender.stop();
      }
    }

    List<String> all(String schemaName) {
      synchronized (statements) {
        return statements.stream().filter(sql -> sql.contains("\"" + schemaName + "\".")).toList();
      }
    }

    String only(String schemaName) {
      synchronized (statements) {
        List<String> mine =
            statements.stream().filter(sql -> sql.contains("\"" + schemaName + "\".")).toList();
        assertEquals(1, mine.size());
        return mine.get(0);
      }
    }
  }
}
