package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ENUM_ARRAY;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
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
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlCubeSubtotalsTest {

  private static final String SCHEMA_NAME = SqlCubeSubtotalsTest.class.getSimpleName();
  private static final String SCHEMA_NAME_TX = SCHEMA_NAME + "_tx";
  private static final String SCHEMA_NAME_HIDDEN = SCHEMA_NAME + "_hidden";
  private static final String SCHEMA_NAME_BUSY = SCHEMA_NAME + "_busy";
  private static final String TEAM = "Team";
  private static final String PATIENTS = "Patients";
  private static final String COUNT = "_count";
  private static final String TOTAL_OVER = "_totalOver";
  private static final String ID = "id";
  private static final String NAME = "name";
  private static final String SITE = "site";
  private static final String ALIVE = "alive";
  private static final String STAGES = "stages";
  private static final String AGE = "age";
  private static final String WEIGHT = "weight";
  private static final String DIAGNOSIS = "diagnosis";
  private static final String SAMPLES = "samples";
  private static final String TYPE = "type";
  private static final String FROZEN = "frozen";
  private static final String VOLUME = "volume";
  private static final String KIT = "kit";
  private static final String KITS = "kits";
  private static final String VARIABLES = "variables";
  private static final String ALIQUOTS = "aliquots";
  private static final String STATE = "state";
  private static final String PATIENT = "patient";
  private static final String GRONINGEN = "Groningen";
  private static final String BLOOD = "blood";

  private static Database database;
  private static Schema schema;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    schema = createModel(SCHEMA_NAME);
    fill(schema);
    createModel(SCHEMA_NAME_TX);
  }

  private static Schema createModel(String schemaName) {
    Schema created = database.dropCreateSchema(schemaName);
    created.create(
        table("Diagnoses").setTableType(TableType.ONTOLOGIES),
        table("Sites", column(NAME).setPkey()),
        table("Kits", column(NAME).setPkey()),
        table(
            "Variables",
            column(NAME).setPkey(),
            column(KITS).setType(REF_ARRAY).setRefTable("Kits")),
        table(
            PATIENTS,
            column(ID).setPkey(),
            column(SITE).setType(REF).setRefTable("Sites"),
            column(ALIVE).setType(BOOL),
            column(STAGES).setType(ENUM_ARRAY).setAllowedValues("a", "b"),
            column(AGE).setType(INT).setCubeBins("50"),
            column(WEIGHT).setType(INT),
            column(DIAGNOSIS).setType(ONTOLOGY).setRefTable("Diagnoses")),
        table(
            "Samples",
            column(ID).setPkey(),
            column(PATIENT).setType(REF).setRefTable(PATIENTS),
            column(TYPE).setType(ENUM).setAllowedValues(BLOOD, "tissue"),
            column(FROZEN).setType(BOOL),
            column(VOLUME).setType(INT),
            column(KIT).setType(REF).setRefTable("Kits")),
        table(
            "Aliquots",
            column(ID).setPkey(),
            column("sample").setType(REF).setRefTable("Samples"),
            column(STATE).setType(ENUM).setAllowedValues("stored", "used")));
    addRefback(created, PATIENTS, SAMPLES, "Samples", PATIENT);
    addRefback(created, "Samples", ALIQUOTS, "Aliquots", "sample");
    addRefback(created, "Kits", VARIABLES, "Variables", KITS);
    return created;
  }

  private static void addRefback(
      Schema schema, String table, String name, String refTable, String refBack) {
    schema
        .getTable(table)
        .getMetadata()
        .add(column(name).setType(REFBACK).setRefTable(refTable).setRefBack(refBack));
  }

  private static void fill(Schema schema) {
    schema
        .getTable("Diagnoses")
        .insert(row(NAME, "cancer"), row(NAME, "lung", "parent", "cancer"), row(NAME, "infection"));
    schema.getTable("Sites").insert(row(NAME, GRONINGEN), row(NAME, "Utrecht"));
    schema.getTable("Kits").insert(row(NAME, "k1"), row(NAME, "k2"));
    schema
        .getTable("Variables")
        .insert(
            row(NAME, "v1", KITS, "k1"),
            row(NAME, "v2", KITS, "k1"),
            row(NAME, "v3", KITS, "k1,k2"));
    schema
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", SITE, GRONINGEN, ALIVE, true, STAGES, "a,b", AGE, 40, WEIGHT, 60)
                .setString(DIAGNOSIS, "lung"),
            row(ID, "P2", SITE, GRONINGEN, ALIVE, false, STAGES, "a", AGE, 60, WEIGHT, 80)
                .setString(DIAGNOSIS, "infection"),
            row(ID, "P3", SITE, "Utrecht", AGE, 60, WEIGHT, 70),
            row(ID, "P4", SITE, GRONINGEN, ALIVE, true, STAGES, "b", WEIGHT, 90)
                .setString(DIAGNOSIS, "cancer"));
    schema
        .getTable("Samples")
        .insert(
            row(ID, "s1", PATIENT, "P1", TYPE, BLOOD, FROZEN, true, VOLUME, 5, KIT, "k1"),
            row(ID, "s2", PATIENT, "P2", TYPE, BLOOD, FROZEN, false, VOLUME, 7, KIT, "k2"),
            row(ID, "s3", PATIENT, "P2", TYPE, "tissue", FROZEN, true, VOLUME, 9, KIT, "k1"));
    schema
        .getTable("Aliquots")
        .insert(
            row(ID, "a1", "sample", "s1", STATE, "stored"),
            row(ID, "a2", "sample", "s1", STATE, "used"),
            row(ID, "a3", "sample", "s3", STATE, "stored"));
  }

  @Test
  void subtotalsFollowTheGroups_andTheOverallTotalIsLast() {
    assertAnswer(
        cube(s(COUNT), s(SITE, s(NAME)), s(SAMPLES, s(TYPE), s(COUNT)), s(TOTAL_OVER)),
        """
        {_count:2,site:{name:Groningen},samples:{type:blood,_count:2}}
        {_count:1,site:{name:Groningen},samples:{type:tissue,_count:1}}
        {_count:1,site:{name:Groningen}}
        {_count:1,site:{name:Utrecht}}
        {_count:3,site:{name:Groningen},samples:{_count:3},_totalOver:[samples.type]}
        {_count:1,site:{name:Utrecht},samples:{_count:0},_totalOver:[samples.type]}
        {_count:2,samples:{type:blood,_count:2},_totalOver:[site]}
        {_count:1,samples:{type:tissue,_count:1},_totalOver:[site]}
        {_count:2,_totalOver:[site]}
        {_count:4,samples:{_count:3},_totalOver:[site,samples.type]}
        """,
        Map.of(
            "samples.type", cube(s(COUNT), s(SITE, s(NAME)), s(SAMPLES, s(COUNT))),
            "site", cube(s(COUNT), s(SAMPLES, s(TYPE), s(COUNT))),
            "site,samples.type", cube(s(COUNT), s(SAMPLES, s(COUNT)))));
  }

  @Test
  void aSumTakesEachRowOnce_alsoWhenItIsInTwoGroups() {
    assertAnswer(
        cube(
            s("_sum", s(WEIGHT)),
            s("_avg", s(WEIGHT)),
            s(SAMPLES, s(TYPE), s("_sum", s(VOLUME)), s("_avg", s(VOLUME))),
            s(TOTAL_OVER)),
        """
        {_sum:{weight:140},_avg:{weight:70},samples:{type:blood,_sum:{volume:12},_avg:{volume:6}}}
        {_sum:{weight:80},_avg:{weight:80},samples:{type:tissue,_sum:{volume:9},_avg:{volume:9}}}
        {_sum:{weight:160},_avg:{weight:80}}
        {_sum:{weight:300},_avg:{weight:75},samples:{_sum:{volume:21},_avg:{volume:7}},_totalOver:[samples.type]}
        """,
        Map.of(
            "samples.type",
            cube(
                s("_sum", s(WEIGHT)),
                s("_avg", s(WEIGHT)),
                s(SAMPLES, s("_sum", s(VOLUME)), s("_avg", s(VOLUME))))));
  }

  @Test
  void twoDimensionsInOneListTable_areAddedTogetherOneByOne() {
    assertAnswer(
        cube(s(COUNT), s(SAMPLES, s(TYPE), s(FROZEN), s(COUNT)), s(TOTAL_OVER)),
        """
        {_count:1,samples:{type:blood,frozen:false,_count:1}}
        {_count:1,samples:{type:blood,frozen:true,_count:1}}
        {_count:1,samples:{type:tissue,frozen:true,_count:1}}
        {_count:2}
        {_count:2,samples:{type:blood,_count:2},_totalOver:[samples.frozen]}
        {_count:1,samples:{type:tissue,_count:1},_totalOver:[samples.frozen]}
        {_count:2,_totalOver:[samples.frozen]}
        {_count:1,samples:{frozen:false,_count:1},_totalOver:[samples.type]}
        {_count:2,samples:{frozen:true,_count:2},_totalOver:[samples.type]}
        {_count:2,_totalOver:[samples.type]}
        {_count:4,samples:{_count:3},_totalOver:[samples.type,samples.frozen]}
        """,
        Map.of(
            "samples.frozen", cube(s(COUNT), s(SAMPLES, s(TYPE), s(COUNT))),
            "samples.type", cube(s(COUNT), s(SAMPLES, s(FROZEN), s(COUNT))),
            "samples.type,samples.frozen", cube(s(COUNT), s(SAMPLES, s(COUNT)))));
  }

  @Test
  void aListTableBelowAListTable_keepsItsCounts() {
    assertAnswer(
        cube(
            s(COUNT),
            s(SAMPLES, s(COUNT), s(TYPE), s(ALIQUOTS, s(STATE), s(COUNT))),
            s(TOTAL_OVER)),
        """
        {_count:1,samples:{_count:1,type:blood,aliquots:{state:stored,_count:1}}}
        {_count:1,samples:{_count:1,type:blood,aliquots:{state:used,_count:1}}}
        {_count:1,samples:{_count:1,type:blood}}
        {_count:1,samples:{_count:1,type:tissue,aliquots:{state:stored,_count:1}}}
        {_count:2}
        {_count:2,samples:{_count:2,type:blood,aliquots:{_count:2}},_totalOver:[samples.aliquots.state]}
        {_count:1,samples:{_count:1,type:tissue,aliquots:{_count:1}},_totalOver:[samples.aliquots.state]}
        {_count:2,_totalOver:[samples.aliquots.state]}
        {_count:2,samples:{_count:2,aliquots:{state:stored,_count:2}},_totalOver:[samples.type]}
        {_count:1,samples:{_count:1,aliquots:{state:used,_count:1}},_totalOver:[samples.type]}
        {_count:1,samples:{_count:1},_totalOver:[samples.type]}
        {_count:2,_totalOver:[samples.type]}
        {_count:4,samples:{_count:3,aliquots:{_count:3}},_totalOver:[samples.type,samples.aliquots.state]}
        """,
        Map.of(
            "samples.aliquots.state",
            cube(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE), s(ALIQUOTS, s(COUNT)))),
            "samples.type",
            cube(s(COUNT), s(SAMPLES, s(COUNT), s(ALIQUOTS, s(STATE), s(COUNT)))),
            "samples.type,samples.aliquots.state",
            cube(s(COUNT), s(SAMPLES, s(COUNT), s(ALIQUOTS, s(COUNT))))));
  }

  @Test
  void aBooleanAndAnArray_countARowOnceInTheirSubtotals() {
    assertAnswer(
        cube(s(COUNT), s(ALIVE), s(STAGES), s(TOTAL_OVER)),
        """
        {_count:1,alive:false,stages:a}
        {_count:1,alive:true,stages:a}
        {_count:2,alive:true,stages:b}
        {_count:1}
        {_count:1,alive:false,_totalOver:[stages]}
        {_count:2,alive:true,_totalOver:[stages]}
        {_count:1,_totalOver:[stages]}
        {_count:2,stages:a,_totalOver:[alive]}
        {_count:2,stages:b,_totalOver:[alive]}
        {_count:1,_totalOver:[alive]}
        {_count:4,_totalOver:[alive,stages]}
        """,
        Map.of(
            "stages", cube(s(COUNT), s(ALIVE)),
            "alive", cube(s(COUNT), s(STAGES)),
            "alive,stages", cube(s(COUNT))));
  }

  @Test
  void aBinAndALevel_areAddedTogether() {
    assertAnswer(
        cube(s(COUNT), s(AGE), s(DIAGNOSIS, s(NAME), s(COUNT)).level(1), s(TOTAL_OVER)),
        """
        {_count:1,age:{to:50},diagnosis:{name:cancer,_count:1}}
        {_count:1,age:{from:50},diagnosis:{name:infection,_count:1}}
        {_count:1,age:{from:50}}
        {_count:1,diagnosis:{name:cancer,_count:1}}
        {_count:1,age:{to:50},diagnosis:{_count:1},_totalOver:[diagnosis]}
        {_count:2,age:{from:50},diagnosis:{_count:1},_totalOver:[diagnosis]}
        {_count:1,diagnosis:{_count:1},_totalOver:[diagnosis]}
        {_count:2,diagnosis:{name:cancer,_count:2},_totalOver:[age]}
        {_count:1,diagnosis:{name:infection,_count:1},_totalOver:[age]}
        {_count:1,_totalOver:[age]}
        {_count:4,diagnosis:{_count:3},_totalOver:[age,diagnosis]}
        """,
        Map.of(
            "diagnosis", cube(s(COUNT), s(AGE), s(DIAGNOSIS, s(COUNT))),
            "age", cube(s(COUNT), s(DIAGNOSIS, s(NAME), s(COUNT)).level(1)),
            "age,diagnosis", cube(s(COUNT), s(DIAGNOSIS, s(COUNT)))));
  }

  @Test
  void filtersOnTheBaseTableAndOnALinkedTable_holdInTheSubtotals() {
    assertAnswer(
        cube(s(COUNT), s(SAMPLES, s(TYPE), s(COUNT)).where(f(TYPE, EQUALS, BLOOD)), s(TOTAL_OVER))
            .where(f(SITE, f(NAME, EQUALS, GRONINGEN))),
        """
        {_count:2,samples:{type:blood,_count:2}}
        {_count:1}
        {_count:3,samples:{_count:2},_totalOver:[samples.type]}
        """,
        Map.of(
            "samples.type",
            cube(s(COUNT), s(SAMPLES, s(COUNT)).where(f(TYPE, EQUALS, BLOOD)))
                .where(f(SITE, f(NAME, EQUALS, GRONINGEN)))));
  }

  @Test
  void aListBehindARef_countsPerVariableAndOverAllVariables() {
    SelectColumn variables = s(KIT, s(VARIABLES, s(NAME)));
    assertAnswer(
        cube(s(COUNT), s(SAMPLES, s(TYPE), variables), s(TOTAL_OVER)),
        """
        {_count:1,samples:{type:blood,kit:{variables:{name:v1}}}}
        {_count:1,samples:{type:blood,kit:{variables:{name:v2}}}}
        {_count:2,samples:{type:blood,kit:{variables:{name:v3}}}}
        {_count:1,samples:{type:tissue,kit:{variables:{name:v1}}}}
        {_count:1,samples:{type:tissue,kit:{variables:{name:v2}}}}
        {_count:1,samples:{type:tissue,kit:{variables:{name:v3}}}}
        {_count:2}
        {_count:2,samples:{type:blood},_totalOver:[samples.kit.variables]}
        {_count:1,samples:{type:tissue},_totalOver:[samples.kit.variables]}
        {_count:2,_totalOver:[samples.kit.variables]}
        {_count:2,samples:{kit:{variables:{name:v1}}},_totalOver:[samples.type]}
        {_count:2,samples:{kit:{variables:{name:v2}}},_totalOver:[samples.type]}
        {_count:2,samples:{kit:{variables:{name:v3}}},_totalOver:[samples.type]}
        {_count:2,_totalOver:[samples.type]}
        {_count:4,_totalOver:[samples.type,samples.kit.variables]}
        """,
        Map.of(
            "samples.kit.variables", cube(s(COUNT), s(SAMPLES, s(TYPE))),
            "samples.type", cube(s(COUNT), s(SAMPLES, variables)),
            "samples.type,samples.kit.variables", cube(s(COUNT))));
  }

  @Test
  void aLinkedRowThatTwoGroupsShare_countsOnceInTheirSubtotal() {
    assertAnswer(
        cube(s(COUNT), s(SAMPLES, s(TYPE), s(KIT, s(COUNT))), s(TOTAL_OVER)),
        """
        {_count:2,samples:{type:blood,kit:{_count:2}}}
        {_count:1,samples:{type:tissue,kit:{_count:1}}}
        {_count:2}
        {_count:4,samples:{kit:{_count:2}},_totalOver:[samples.type]}
        """,
        Map.of("samples.type", cube(s(COUNT), s(SAMPLES, s(KIT, s(COUNT))))));
  }

  @Test
  void orderby_sortsTheRowsWithinEachCombination() {
    assertAnswer(
        cube(s(COUNT), s(SITE, s(NAME)), s(ALIVE), s(TOTAL_OVER))
            .orderBy(Map.of("site.name", Order.DESC)),
        """
        {_count:1,site:{name:Utrecht}}
        {_count:1,site:{name:Groningen},alive:false}
        {_count:2,site:{name:Groningen},alive:true}
        {_count:1,site:{name:Utrecht},_totalOver:[alive]}
        {_count:3,site:{name:Groningen},_totalOver:[alive]}
        {_count:1,alive:false,_totalOver:[site]}
        {_count:2,alive:true,_totalOver:[site]}
        {_count:1,_totalOver:[site]}
        {_count:4,_totalOver:[site,alive]}
        """,
        Map.of());
  }

  @Test
  void aCubeWithoutAnAggregate_stillGivesItsSubtotals() {
    assertAnswer(
        cube(s(ALIVE), s(TOTAL_OVER)),
        """
        {alive:false}
        {alive:true}
        {}
        {_totalOver:[alive]}
        """,
        Map.of());
  }

  @Test
  void aCubeWithoutDimensions_givesItsOneRow() {
    assertAnswer(cube(s(COUNT), s(TOTAL_OVER)), "{_count:4}\n", Map.of());
  }

  @Test
  void aCubeInATransaction_countsTheRowsThatItAdded() {
    database.tx(
        db -> {
          Schema inTransaction = db.getSchema(SCHEMA_NAME_TX);
          inTransaction.getTable(PATIENTS).insert(row(ID, "P1", ALIVE, true));
          assertAnswer(
              inTransaction.cube(PATIENTS).select(s(COUNT), s(ALIVE), s(TOTAL_OVER)),
              """
              {_count:1,alive:true}
              {_count:1,_totalOver:[alive]}
              """,
              Map.of());
        });
  }

  @Test
  void aSubtotal_countsOnlyTheRowsThatTheUserMaySee() {
    Schema hidden = database.dropCreateSchema(SCHEMA_NAME_HIDDEN);
    hidden.create(table(PATIENTS, column(ID).setPkey(), column(ALIVE).setType(BOOL)));
    hidden.createRole(TEAM);
    hidden.createRole("Other");
    hidden.grant(TEAM, new TablePermission(PATIENTS).select(true).rowLevel(true));
    hidden
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", ALIVE, true).set(Constants.MG_ROLES, new String[] {TEAM}),
            row(ID, "P2", ALIVE, true).set(Constants.MG_ROLES, new String[] {"Other"}));
    Username user = new Username("sqlcubesubtotals_user");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    hidden.addMember(user, TEAM);
    try {
      database.setActiveUser(user);
      assertAnswer(
          database
              .getSchema(SCHEMA_NAME_HIDDEN)
              .cube(PATIENTS)
              .select(s(COUNT), s(ALIVE), s(TOTAL_OVER)),
          """
          {_count:1,alive:true}
          {_count:1,_totalOver:[alive]}
          """,
          Map.of());
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void groupsAndSubtotals_showTheSameMoment_whileRowsAreAdded() throws Exception {
    Schema busy = database.dropCreateSchema(SCHEMA_NAME_BUSY);
    busy.create(table(PATIENTS, column(ID).setPkey(), column(ALIVE).setType(BOOL)));
    AtomicBoolean isDone = new AtomicBoolean();
    try (ExecutorService writer = Executors.newSingleThreadExecutor()) {
      Future<Integer> written =
          writer.submit(
              () -> {
                int count = 0;
                while (!isDone.get()) {
                  busy.getTable(PATIENTS).insert(row(ID, "P" + count++, ALIVE, true));
                }
                return count;
              });
      try {
        for (int i = 0; i < 100; i++) {
          List<String> answer = rows(busy.cube(PATIENTS).select(s(COUNT), s(ALIVE), s(TOTAL_OVER)));
          if (answer.size() == 2) {
            assertEquals(
                answer.getFirst().replace(",alive:true", ""),
                answer.getLast().replace(",_totalOver:[alive]", ""));
          }
        }
      } finally {
        isDone.set(true);
      }
      assertTrue(written.get() > 100, "too few rows were added during the cubes");
    }
  }

  @Test
  void aFourthDimension_isRefused() {
    assertRefused(
        cube(s(COUNT), s(SITE, s(NAME)), s(ALIVE), s(STAGES), s(AGE), s(TOTAL_OVER)),
        "at most 3 dimensions");
  }

  @Test
  void limitAndOffset_areRefused() {
    assertRefused(cube(s(COUNT), s(ALIVE), s(TOTAL_OVER)).limit(1), "limit");
    assertRefused(cube(s(COUNT), s(ALIVE), s(TOTAL_OVER)).offset(1), "offset");
  }

  private static Query cube(SelectColumn... columns) {
    return schema.cube(PATIENTS).select(columns);
  }

  private static void assertRefused(Query cube, String message) {
    MolgenisException exception = assertThrows(MolgenisException.class, cube::retrieveJSON);
    assertTrue(exception.getMessage().contains(TOTAL_OVER), exception.getMessage());
    assertTrue(exception.getMessage().contains(message), exception.getMessage());
  }

  private static void assertAnswer(
      Query cube, String expected, Map<String, Query> cubesWithFewerDimensions) {
    List<String> answer = rows(cube);
    assertEquals(expected, String.join("\n", answer) + "\n");
    cubesWithFewerDimensions.forEach(
        (totalOver, cubeWithFewerDimensions) -> {
          String suffix = "," + TOTAL_OVER + ":[" + totalOver + "]}";
          List<String> subtotals =
              answer.stream()
                  .filter(row -> row.endsWith(suffix))
                  .map(row -> row.replace(suffix, "}"))
                  .toList();
          assertEquals(rows(cubeWithFewerDimensions), subtotals, totalOver);
        });
  }

  private static List<String> rows(Query cube) {
    try {
      List<String> result = new ArrayList<>();
      new ObjectMapper()
          .readTree(cube.retrieveJSON())
          .get(PATIENTS + "_cube")
          .forEach(row -> result.add(withoutNulls(row)));
      return result;
    } catch (IOException e) {
      throw new MolgenisException("The answer is not JSON", e);
    }
  }

  private static String withoutNulls(JsonNode node) {
    List<String> parts = new ArrayList<>();
    if (node.isObject()) {
      node.properties().stream()
          .filter(field -> !field.getValue().isNull())
          .forEach(field -> parts.add(field.getKey() + ":" + withoutNulls(field.getValue())));
      return "{" + String.join(",", parts) + "}";
    }
    if (node.isArray()) {
      node.forEach(element -> parts.add(withoutNulls(element)));
      return "[" + String.join(",", parts) + "]";
    }
    return node.isNumber()
        ? node.decimalValue().stripTrailingZeros().toPlainString()
        : node.asText();
  }
}
