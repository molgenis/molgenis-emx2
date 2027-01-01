package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.conf.ParamType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlGroupByCountPerSetTest {

  private static final String SCHEMA_NAME = SqlGroupByCountPerSetTest.class.getSimpleName();
  private static final String COUNT = "_count";
  private static final String ID = "id";
  private static final String PATIENTS = "Patients";
  private static final String RECORDS = "Records";
  private static final String INSTRUMENTS = "Instruments";
  private static final String VARIABLES = "Variables";
  private static final int VARIABLES_PER_SET = 20;
  private static final SelectColumn INSTRUMENT_WITH_VARIABLES =
      s("instrument", s("variables", s(ID)));

  private static Schema schema;

  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(PATIENTS, column(ID).setPkey()),
        table(INSTRUMENTS, column(ID).setPkey()),
        table("Topics", column(ID).setPkey()),
        table(
            VARIABLES,
            column(ID).setPkey(),
            column("topic").setType(REF).setRefTable("Topics"),
            column("instruments").setType(REF_ARRAY).setRefTable(INSTRUMENTS)),
        table(
            RECORDS,
            column(ID).setPkey(),
            column("patient").setType(REF).setRefTable(PATIENTS),
            column("instrument").setType(REF).setRefTable(INSTRUMENTS),
            column("score").setType(INT)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable(RECORDS).setRefBack("patient"));
    schema
        .getTable(INSTRUMENTS)
        .getMetadata()
        .add(column("variables").setType(REFBACK).setRefTable(VARIABLES).setRefBack("instruments"));
    schema
        .getTable("Topics")
        .getMetadata()
        .add(column("variables").setType(REFBACK).setRefTable(VARIABLES).setRefBack("topic"));

    schema.getTable(PATIENTS).insert(row(ID, "P1"), row(ID, "P2"), row(ID, "P3"), row(ID, "P4"));
    schema.getTable(INSTRUMENTS).insert(row(ID, "i1"), row(ID, "i2"), row(ID, "unused"));
    schema.getTable("Topics").insert(row(ID, "A"), row(ID, "B"));
    List<Row> variables = new ArrayList<>();
    for (int i = 0; i < VARIABLES_PER_SET; i++) {
      variables.add(
          row(ID, "a%02d".formatted(i), "topic", "A", "instruments", new String[] {"i1"}));
      variables.add(
          row(ID, "b%02d".formatted(i), "topic", "B", "instruments", new String[] {"i1", "i2"}));
      variables.add(
          row(ID, "c%02d".formatted(i), "topic", "B", "instruments", new String[] {"i2", "i1"}));
    }
    schema.getTable(VARIABLES).insert(variables);
    schema
        .getTable(RECORDS)
        .insert(
            row(ID, "r1", "patient", "P1", "instrument", "i1", "score", 1),
            row(ID, "r2", "patient", "P1", "instrument", "i2", "score", 2),
            row(ID, "r3", "patient", "P1", "instrument", "i2", "score", 6),
            row(ID, "r4", "patient", "P2", "instrument", "i2", "score", null),
            row(ID, "r5", "patient", "P2", "instrument", "unused", "score", 5),
            row(ID, "r6", "patient", "P3", "score", 7));
    createCompositeKeys();
    analyze(PATIENTS, INSTRUMENTS, VARIABLES, RECORDS);
  }

  private static void createCompositeKeys() {
    schema.create(
        table("Sites", column("region").setPkey(), column("nr").setType(INT).setPkey()),
        table(
            "Studies",
            column(ID).setPkey(),
            column("size").setType(INT),
            column("sites").setType(REF_ARRAY).setRefTable("Sites")),
        table(
            "Visits",
            column(ID).setPkey(),
            column("site").setType(REF).setRefTable("Sites"),
            column("visitor").setType(REF).setRefTable(PATIENTS)));
    schema
        .getTable("Sites")
        .getMetadata()
        .add(column("studies").setType(REFBACK).setRefTable("Studies").setRefBack("sites"));
    schema
        .getTable("Sites")
        .insert(
            row("region", "x", "nr", 1),
            row("region", "x", "nr", 2),
            row("region", "y", "nr", 1),
            row("region", "y", "nr", 2));
    String[] regions = {"x", "y"};
    schema
        .getTable("Studies")
        .insert(
            row(ID, "S1", "size", 1, "sites.region", regions, "sites.nr", new Integer[] {2, 1}),
            row(ID, "S2", "size", 10, "sites.region", regions, "sites.nr", new Integer[] {1, 2}),
            row(ID, "S3", "size", 2, "sites.region", regions, "sites.nr", new Integer[] {2, 1}),
            row(ID, "S4", "size", 20, "sites.region", regions, "sites.nr", new Integer[] {1, 2}));
    schema
        .getTable("Visits")
        .insert(
            row(ID, "v1", "site.region", "x", "site.nr", 2, "visitor", "P1"),
            row(ID, "v2", "site.region", "y", "site.nr", 1, "visitor", "P1"),
            row(ID, "v3", "site.region", "x", "site.nr", 1),
            row(ID, "v4", "visitor", "P1"));
  }

  private static void analyze(String... tables) {
    for (String table : tables) {
      jooq().execute("analyze {0}", name(SCHEMA_NAME, table));
    }
  }

  private static DSLContext jooq() {
    return ((SqlDatabase) schema.getDatabase()).getJooq();
  }

  private static List<String> groups(String table, SelectColumn... columns) throws IOException {
    String json = schema.groupBy(table).select(columns).retrieveJSON();
    List<String> found = new ArrayList<>();
    for (JsonNode group : new ObjectMapper().readTree(json).get(table + "_groupBy")) {
      JsonNode instrument = group.has("records") ? group.path("records") : group;
      String variable = instrument.path("instrument").path("variables").path(ID).asText();
      if (variable.isEmpty() || variable.endsWith("00")) {
        found.add(group.toString());
      }
    }
    return found;
  }

  @Test
  void theLookup_runsOncePerSet() throws IOException {
    GroupBy groupBy = new GroupBy((SqlTableMetadata) schema.getTable(PATIENTS).getMetadata());
    groupBy.select(s(COUNT), s("records", INSTRUMENT_WITH_VARIABLES));
    Select<Record> statement = groupBy.toJooqSelect();
    String plan =
        jooq()
            .fetchSingle("explain (analyze, format json) " + statement.getSQL(ParamType.INLINED))
            .get(0, String.class);
    List<Integer> runs = new ArrayList<>();
    collectRunsOfLookups(new ObjectMapper().readTree(plan), runs);
    assertEquals(List.of(2), runs, plan);
  }

  @Test
  void valuesThatShareNoSet_areCountedWithoutLookups() {
    GroupBy groupBy = new GroupBy((SqlTableMetadata) schema.getTable(RECORDS).getMetadata());
    groupBy.select(s(COUNT), s("instrument", s("variables", s("topic", s(ID)))));
    String sql = groupBy.toJooqSelect().getSQL(ParamType.INLINED);
    assertFalse(sql.contains("variables_sets"), sql);
  }

  @Test
  void aListTableWithAFilter_isReadOnce_alsoWhenTheGroupedCountUnnestsItsArray()
      throws IOException {
    GroupBy groupBy = new GroupBy((SqlTableMetadata) schema.getTable("Topics").getMetadata());
    groupBy.select(
        s(COUNT),
        s("variables", s("instruments", s(ID))).where(f(ID, EQUALS, "a00", "b00", "b01")));
    String plan =
        jooq()
            .fetchSingle(
                "explain (format json) " + groupBy.toJooqSelect().getSQL(ParamType.INLINED))
            .get(0, String.class);
    assertEquals(
        1,
        new ObjectMapper()
            .readTree(plan).findValuesAsText("Relation Name").stream()
                .filter(VARIABLES::equals)
                .count(),
        plan);
  }

  @Test
  void anArrayOfTheBaseTable_isUnnestedWithoutCte_soTheTableIsReadOnce() throws IOException {
    GroupBy groupBy = new GroupBy((SqlTableMetadata) schema.getTable(VARIABLES).getMetadata());
    groupBy.select(s(COUNT), s("instruments", s(ID)));
    String plan =
        jooq()
            .fetchSingle(
                "explain (format json) " + groupBy.toJooqSelect().getSQL(ParamType.INLINED))
            .get(0, String.class);
    assertEquals(
        1,
        new ObjectMapper()
            .readTree(plan).findValuesAsText("Relation Name").stream()
                .filter(VARIABLES::equals)
                .count(),
        plan);
  }

  @Test
  void aFilter_alsoLimitsTheRowsOfTheListBelowIt() {
    GroupBy groupBy = new GroupBy((SqlTableMetadata) schema.getTable(PATIENTS).getMetadata());
    groupBy.select(s(COUNT), s("records", s("instrument", s(ID)))).where(f(ID, EQUALS, "P1"));
    String sql = groupBy.toJooqSelect().getSQL(ParamType.INLINED);
    assertTrue(sql.contains("in (select \"id\" from \"Patients_rows\")"), sql);
  }

  @Test
  void aggregatesOfASharedTable_joinTheGroupsByHash() {
    GroupBy groupBy = new GroupBy((SqlTableMetadata) schema.getTable(RECORDS).getMetadata());
    groupBy.select(s(COUNT), s("patient", s(ID)), s("instrument", s(COUNT)));
    String sql = groupBy.toJooqSelect().getSQL(ParamType.INLINED);
    String plan =
        jooq()
            .transactionResult(
                tx -> {
                  tx.dsl().execute("set local enable_nestloop = off");
                  tx.dsl().execute("set local enable_mergejoin = off");
                  return tx.dsl().fetch("explain " + sql).formatCSV(false);
                });
    assertTrue(Pattern.compile("Hash Cond: .*instrument_aggregates").matcher(plan).find(), plan);
  }

  @Test
  void aggregatesOfSharedTables_joinGroupsOfACompositeKey() {
    assertEquals(
        "{\"Visits_groupBy\":["
            + "{\"_count\":1,\"site\":{\"region\":\"x\",\"nr\":1,\"studies\":{\"_sum\":{\"size\":30}}},\"visitor\":{\"_count\":0}},"
            + "{\"_count\":1,\"site\":{\"region\":\"x\",\"nr\":2,\"studies\":{\"_sum\":{\"size\":3}}},\"visitor\":{\"_count\":1}},"
            + "{\"_count\":1,\"site\":{\"region\":\"y\",\"nr\":1,\"studies\":{\"_sum\":{\"size\":3}}},\"visitor\":{\"_count\":1}},"
            + "{\"_count\":1,\"site\":null,\"visitor\":{\"_count\":1}}]}",
        schema
            .groupBy("Visits")
            .select(
                s(COUNT),
                s("site", s("region"), s("nr"), s("studies", s("_sum", s("size")))),
                s("visitor", s(COUNT)))
            .retrieveJSON());
  }

  private static void collectRunsOfLookups(JsonNode node, List<Integer> runs) {
    if ("Nested Loop".equals(node.path("Node Type").asText())) {
      JsonNode children = node.get("Plans");
      if (readsOnlySets(children.get(0)) && children.get(1).toString().contains("\"Records\"")) {
        runs.add(children.get(1).get("Actual Loops").asInt());
        return;
      }
    }
    node.forEach(child -> collectRunsOfLookups(child, runs));
  }

  private static boolean readsOnlySets(JsonNode plan) {
    return plan.toString().contains("variables_sets") && !plan.toString().contains("\"Records\"");
  }

  @Test
  void countsAndAveragesOfTheRecords_countEachRecordOncePerVariable() throws IOException {
    List<String> found =
        groups(
            PATIENTS,
            s(COUNT),
            s("records", s(COUNT), s("_avg", s("score")), INSTRUMENT_WITH_VARIABLES));
    assertEquals(
        List.of(
            "{\"_count\":1,\"records\":{\"_count\":1,\"_avg\":{\"score\":1.0},\"instrument\":{\"variables\":{\"id\":\"a00\"}}}}",
            "{\"_count\":2,\"records\":{\"_count\":4,\"_avg\":{\"score\":3.0},\"instrument\":{\"variables\":{\"id\":\"b00\"}}}}",
            "{\"_count\":2,\"records\":{\"_count\":4,\"_avg\":{\"score\":3.0},\"instrument\":{\"variables\":{\"id\":\"c00\"}}}}",
            "{\"_count\":1,\"records\":{\"_count\":1,\"_avg\":{\"score\":5.0},\"instrument\":{\"variables\":null}}}",
            "{\"_count\":1,\"records\":{\"_count\":1,\"_avg\":{\"score\":7.0},\"instrument\":null}}",
            "{\"_count\":1,\"records\":null}"),
        found);
  }

  @Test
  void aListBehindARefOfTheBaseTable_countsPerVariable() throws IOException {
    List<String> found =
        groups(RECORDS, s(COUNT), s("_sum", s("score")), INSTRUMENT_WITH_VARIABLES);
    assertEquals(
        List.of(
            "{\"_count\":1,\"_sum\":{\"score\":1},\"instrument\":{\"variables\":{\"id\":\"a00\"}}}",
            "{\"_count\":4,\"_sum\":{\"score\":9},\"instrument\":{\"variables\":{\"id\":\"b00\"}}}",
            "{\"_count\":4,\"_sum\":{\"score\":9},\"instrument\":{\"variables\":{\"id\":\"c00\"}}}",
            "{\"_count\":1,\"_sum\":{\"score\":5},\"instrument\":{\"variables\":null}}",
            "{\"_count\":1,\"_sum\":{\"score\":7},\"instrument\":null}"),
        found);
  }

  @Test
  void setsOfLinksWithACompositeKey_keepTheKeysOfALinkTogether() {
    assertEquals(
        "{\"Visits_groupBy\":["
            + "{\"_count\":2,\"site\":{\"studies\":{\"id\":\"S1\"}}},"
            + "{\"_count\":1,\"site\":{\"studies\":{\"id\":\"S2\"}}},"
            + "{\"_count\":2,\"site\":{\"studies\":{\"id\":\"S3\"}}},"
            + "{\"_count\":1,\"site\":{\"studies\":{\"id\":\"S4\"}}},"
            + "{\"_count\":1,\"site\":null}]}",
        schema.groupBy("Visits").select(s(COUNT), s("site", s("studies", s(ID)))).retrieveJSON());
  }

  @Test
  void aDimensionBelowTheListBehindARef_countsPerValue() {
    assertEquals(
        "{\"Patients_groupBy\":["
            + "{\"_count\":1,\"records\":{\"instrument\":{\"variables\":{\"topic\":{\"id\":\"A\"}}}}},"
            + "{\"_count\":2,\"records\":{\"instrument\":{\"variables\":{\"topic\":{\"id\":\"B\"}}}}},"
            + "{\"_count\":1,\"records\":{\"instrument\":{\"variables\":null}}},"
            + "{\"_count\":1,\"records\":{\"instrument\":null}},"
            + "{\"_count\":1,\"records\":null}]}",
        schema
            .groupBy(PATIENTS)
            .select(s(COUNT), s("records", s("instrument", s("variables", s("topic", s(ID))))))
            .retrieveJSON());
  }

  @Test
  void aCountOfTheRefRowsNextToTheirList_countsEachRefRowOnce() throws IOException {
    assertEquals(
        List.of(
            "{\"_count\":1,\"instrument\":{\"_count\":1,\"variables\":{\"id\":\"a00\"}}}",
            "{\"_count\":4,\"instrument\":{\"_count\":2,\"variables\":{\"id\":\"b00\"}}}",
            "{\"_count\":4,\"instrument\":{\"_count\":2,\"variables\":{\"id\":\"c00\"}}}",
            "{\"_count\":1,\"instrument\":{\"_count\":1,\"variables\":null}}",
            "{\"_count\":1,\"instrument\":null}"),
        groups(RECORDS, s(COUNT), s("instrument", s(COUNT), s("variables", s(ID)))));
  }
}
