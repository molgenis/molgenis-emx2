package org.molgenis.emx2.sql.groupby;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.PERIOD;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IN_BIN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.SelectPath.path;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.SelectPath;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;

/** Twelve women in site A, three men in site B, and one patient without a sex or a site. */
class SqlGroupByPermissionsTest {

  private static final String SCHEMA_NAME = SqlGroupByPermissionsTest.class.getSimpleName();
  private static final String PATIENTS = "Patients";
  private static final String SITES = "Sites";
  private static final String REGIONS = "Regions";
  private static final String COUNT = "_count";
  private static final String ID = "id";
  private static final String NAME = "name";
  private static final String SEX = "sex";
  private static final String SITE = "site";
  private static final String REGION = "region";
  private static final String VISITS_TABLE = "Visits";
  private static final String VISITS = "visits";
  private static final String URGENT = "urgent";
  private static final String VIEWER_ROLE = "Viewer";
  private static final String COUNT_ROLE = "Count";
  private static final String AGGREGATOR_ROLE = "Aggregator";
  private static final String RANGE_ROLE = "Range";
  private static final String EXISTS_ROLE = "Exists";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(REGIONS, column(NAME).setPkey(), column("area").setType(INT)),
        table(
            SITES,
            column(NAME).setPkey(),
            column("size").setType(INT),
            column(REGION).setType(REF).setRefTable(REGIONS)),
        table(
            PATIENTS,
            column(ID).setPkey(),
            column(SEX).setType(ENUM).setAllowedValues("female", "male"),
            column("alive").setType(BOOL),
            column("age").setType(INT).setGroupBreaks("50"),
            column("born").setType(DATE),
            column("height").setType(INT),
            column("diagnosed").setType(DATE).setGroupBreaks("5 years"),
            column("ageAtDeath").setType(PERIOD).setGroupBreaks("P18Y", "P65Y"),
            column(SITE).setType(REF).setRefTable(SITES)),
        table(
            VISITS_TABLE,
            column(ID).setPkey(),
            column(URGENT).setType(BOOL),
            column("reason"),
            column("day").setType(DATE),
            column("minutes").setType(INT).setGroupBreaks("30"),
            column("sites").setType(REF_ARRAY).setRefTable(SITES),
            column("patient").setType(REF).setRefTable(PATIENTS)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(VISITS).setType(REFBACK).setRefTable(VISITS_TABLE).setRefBack("patient"));
    schema.getTable(REGIONS).insert(row(NAME, "north", "area", 5));
    schema.getTable(SITES).insert(row(NAME, "A", "size", 7, REGION, "north"), row(NAME, "B"));
    List<Row> patients = new ArrayList<>(List.of(row(ID, "x")));
    for (int i = 0; i < 12; i++) {
      patients.add(
          row(ID, "f" + i, SEX, "female", "alive", true, "age", 40, SITE, "A")
              .setString("born", "1980-01-01"));
    }
    for (int i = 0; i < 3; i++) {
      patients.add(row(ID, "m" + i, SEX, "male", "alive", false, "age", 60, SITE, "B"));
    }
    schema.getTable(PATIENTS).insert(patients);
    schema
        .getTable(VISITS_TABLE)
        .insert(
            row(ID, "v1", "patient", "f0", URGENT, true, "minutes", 40, "reason", "pain")
                .setString("day", "2020-01-01")
                .setString("sites", "A,B"));
    createRole(schema, SITES, SITES);
    createRole(schema, REGIONS, REGIONS);
    createRole(schema, SITES + REGIONS, SITES, REGIONS);
    createRole(schema, PATIENTS + REGIONS, PATIENTS, REGIONS);
    addMember(schema, "Only" + PATIENTS, "See" + PATIENTS + REGIONS);
    for (String role : List.of(VIEWER_ROLE, COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE)) {
      addMember(schema, role, role);
      addMember(schema, role + SITES, role, "See" + SITES);
      addMember(schema, role + REGIONS, role, "See" + REGIONS);
      addMember(schema, role + SITES + REGIONS, role, "See" + SITES + REGIONS);
      addMember(schema, role + PATIENTS + REGIONS, role, "See" + PATIENTS + REGIONS);
    }
  }

  private static void createRole(Schema schema, String name, String... tables) {
    schema.createRole("See" + name);
    for (String table : tables) {
      schema.grant("See" + name, new TablePermission(table).select(true));
    }
  }

  private static void addMember(Schema schema, String name, String... roles) {
    Username user = user(name);
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    for (String role : roles) {
      schema.addMember(user, role);
    }
  }

  private static Username user(String name) {
    return new Username(SCHEMA_NAME + "_" + name);
  }

  @Test
  void count_groupsByAnEnumABooleanAndABin_likeViewer() {
    assertEquals(
        "[{_count:12,sex:female},{_count:3,sex:male},{_count:1,sex:null}]",
        groupByAs(COUNT_ROLE, s(COUNT), s(SEX)));
    for (String column : List.of(SEX, "alive", "age")) {
      assertEquals(
          groupByAs(VIEWER_ROLE, s(COUNT), s(column)), groupByAs(COUNT_ROLE, s(COUNT), s(column)));
    }
  }

  @Test
  void aggregator_hasTheRightsOfCount_andSeesCountsRoundedUpToTens() {
    assertEquals(
        "[{_count:20,sex:female},{_count:10,sex:male},{_count:10,sex:null}]",
        groupByAs(AGGREGATOR_ROLE, s(COUNT), s(SEX)));
  }

  @Test
  void aggregator_cannotSeeInTheOrderWhichSmallGroupIsLarger() {
    UnaryOperator<Query> smallestFirst =
        q -> q.select(s(COUNT), s(SEX)).orderBy(Map.of(COUNT, Order.ASC));
    assertEquals(
        "[{_count:1,sex:null},{_count:3,sex:male},{_count:12,sex:female}]",
        groupByAs(COUNT_ROLE, smallestFirst));
    assertEquals(
        "[{_count:10,sex:male},{_count:10,sex:null},{_count:20,sex:female}]",
        groupByAs(AGGREGATOR_ROLE, smallestFirst));
  }

  @Test
  void aggregator_getsARangeThatEndsAtTheRoundedCount() {
    SelectColumn range = s("_range", s("from"), s("to"));
    UnaryOperator<Query> females = q -> q.select(range).where(f(SEX, EQUALS, "female"));
    UnaryOperator<Query> nobody = q -> q.select(range).where(f(SEX, EQUALS, "unknown"));
    assertEquals("[{_range:{from:10,to:19}}]", groupByAs(COUNT_ROLE, females));
    assertEquals("[{_range:{from:11,to:20}}]", groupByAs(AGGREGATOR_ROLE, females));
    assertEquals("[{_range:{from:0,to:0}}]", groupByAs(AGGREGATOR_ROLE, nobody));
  }

  @Test
  void aggregator_seesTheSameCountInAggAsInAGroupedCount_andZeroStaysZero() {
    assertEquals("[{_count:20}]", groupByAs(AGGREGATOR_ROLE, s(COUNT)));
    assertEquals("{Patients_agg:{count:20}}", aggAs(AGGREGATOR_ROLE, q -> q));
    UnaryOperator<Query> nobody = q -> q.where(f(ID, EQUALS, "nobody"));
    assertEquals("{Patients_agg:{count:0}}", aggAs(AGGREGATOR_ROLE, nobody));
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE})
  void aLabel_needsViewerOnItsOwnTable_andNotOnTheTablesOnItsPath(String role) {
    boolean isExact = COUNT_ROLE.equals(role);
    SelectColumn number = s(exists(role) ? "_exists" : COUNT);
    String women = exists(role) ? "[{_exists:true" : "[{_count:" + (isExact ? 12 : 20);
    String one = exists(role) ? "{_exists:true" : "{_count:" + (isExact ? 1 : 10);
    String others = exists(role) ? "{_exists:true" : "{_count:" + (isExact ? 15 : 20);
    SelectColumn site = s(SITE, s(NAME));
    SelectColumn region = s(SITE, s(REGION, s(NAME)));
    assertTrue(groupByAs(role + SITES, number, site).contains(",site:{name:A}}"));
    assertTrue(groupByAs(role + SITES, number, site).startsWith(women));
    for (String seesRegions : List.of(role + REGIONS, role + PATIENTS + REGIONS)) {
      assertTrue(groupByAs(seesRegions, number, region).contains(",site:{region:{name:north}}}"));
    }
    assertEquals(
        "["
            + one
            + ",visits:{sites:{name:A}}},"
            + one
            + ",visits:{sites:{name:B}}},"
            + others
            + ",visits:null}]",
        groupByAs(role + SITES, number, s(VISITS, s("sites", s(NAME)))));
    assertRefused(role, SITES, number, site);
    assertRefused(role + SITES, REGIONS, number, region);
  }

  private static boolean exists(String role) {
    return EXISTS_ROLE.equals(role);
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE})
  void aYearASumAnAverageAndAColumnOfALinkedTable_needViewer(String role) {
    assertRefused(role, PATIENTS, s(COUNT), s("born"));
    assertRefused(role, PATIENTS, s("_sum", s("age")));
    assertRefused(role, PATIENTS, s("_avg", s("age")));
    assertThrows(
        MolgenisException.class, () -> groupByAs(role, q -> q.select(s(COUNT)).search("f1")));
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE})
  void aTextSearchUnderAColumn_searchesTheWholeRow_andNeedsViewerOnItsTable(String role) {
    for (Operator search : List.of(Operator.TEXT_SEARCH, Operator.TRIGRAM_SEARCH)) {
      Filter underSex = f(SEX, search, "m2");
      assertEquals("[{_count:1}]", groupByAs(VIEWER_ROLE, q -> q.select(s(COUNT)).where(underSex)));
      assertFilterRefused(role, PATIENTS, underSex);
      assertFilterRefused(role, PATIENTS, or(f(SEX, EQUALS, "male"), underSex));
      assertFilterRefused(
          role + PATIENTS + REGIONS, VISITS_TABLE, f(VISITS, f(URGENT, search, "v1")));
    }
  }

  @Test
  void aLinkedTable_opensItsEnumsBooleansAndBins_asTheBaseTableDoes() {
    Filter urgent = f(URGENT, EQUALS, true);
    for (String column : List.of(URGENT, "minutes")) {
      SelectColumn[] visits = {s(COUNT), s(VISITS, s(column), s(COUNT))};
      assertEquals(groupByAs(VIEWER_ROLE, visits), groupByAs(COUNT_ROLE, visits));
    }
    assertEquals(
        "[{_count:10,visits:{urgent:true}},{_count:20,visits:null}]",
        groupByAs(AGGREGATOR_ROLE, s(COUNT), s(VISITS, s(URGENT))));
    assertEquals(
        "[{_exists:true,visits:{urgent:true}},{_exists:true,visits:null}]",
        groupByAs(EXISTS_ROLE, s("_exists"), s(VISITS, s(URGENT))));
    for (String role : List.of(COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE)) {
      String count = COUNT_ROLE.equals(role) ? "1" : "10";
      assertEquals(
          "[{_count:" + count + "}]",
          groupByAs(role, q -> q.select(s(COUNT)).where(f(VISITS, urgent))));
      assertEquals(
          "[{visits:{_count:" + count + "}}]", groupByAs(role, s(VISITS, s(COUNT)).where(urgent)));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE})
  void aTextAKeyAYearAndASearchOfALinkedTable_needViewerThere(String role) {
    for (String column : List.of(ID, "reason", "day")) {
      assertRefused(role, VISITS_TABLE, s("_exists"), s(VISITS, s(column)));
      assertFilterRefused(role, VISITS_TABLE, f(VISITS, f(column, EQUALS, "2020-01-01")));
    }
    assertRefused(role, VISITS_TABLE, q -> q.select(s("_exists")).where(f(VISITS, EQUALS, "v1")));
    assertFilterRefused(role, VISITS_TABLE, f(VISITS, f(URGENT, Operator.TEXT_SEARCH, "v1")));
  }

  @Test
  void theWeakestRole_decidesEachCountThatDependsOnItsTable() {
    String viewerOfPatients = AGGREGATOR_ROLE + PATIENTS + REGIONS;
    SelectColumn urgent = s(VISITS, s(URGENT));
    Filter isUrgent = f(URGENT, EQUALS, true);
    assertEquals("[{_count:16}]", groupByAs(viewerOfPatients, s(COUNT)));
    assertEquals(
        "[{_count:16,visits:{_count:10}}]",
        groupByAs(viewerOfPatients, s(COUNT), s(VISITS, s(COUNT)).where(isUrgent)));
    assertEquals(
        "[{_count:10,visits:{urgent:true}},{_count:20,visits:null}]",
        groupByAs(viewerOfPatients, s(COUNT), urgent));
    assertEquals(
        "[{_count:10,_range:{from:1,to:10}}]",
        groupByAs(
            viewerOfPatients,
            q -> q.select(s(COUNT), s("_range", s("from"), s("to"))).where(f(VISITS, isUrgent))));
    assertEquals(
        "[{_count:10,sex:female,visits:{urgent:true}},{_count:10,sex:male,visits:null},"
            + "{_count:10,sex:null,visits:null},{_count:20,sex:female,visits:null}]",
        groupByAs(
            viewerOfPatients,
            q -> q.select(s(COUNT), s(SEX), urgent).orderBy(Map.of(COUNT, Order.ASC))));
  }

  @Test
  void theRoleExists_onATableThatACountDependsOn_refusesTheCount() {
    String viewerOfPatients = EXISTS_ROLE + PATIENTS + REGIONS;
    SelectColumn urgent = s(VISITS, s(URGENT));
    assertEquals("[{_count:16}]", groupByAs(viewerOfPatients, s(COUNT)));
    assertEquals(
        "[{_count:16,visits:{_exists:true}}]",
        groupByAs(viewerOfPatients, s(COUNT), s(VISITS, s("_exists"))));
    assertRefused(viewerOfPatients, VISITS_TABLE, s(COUNT), urgent);
    assertFilterRefused(viewerOfPatients, VISITS_TABLE, f(VISITS, f(URGENT, EQUALS, true)));
    assertEquals(
        "[{_exists:true,visits:{urgent:true}},{_exists:true,visits:null}]",
        groupByAs(viewerOfPatients, s("_exists"), urgent));
  }

  @Test
  void aFilterOnARefbackItself_dependsOnTheTableThatItPointsTo() {
    Filter hasVisit = f(VISITS, Operator.IS_NULL, false);
    Map<String, String> counts =
        Map.of(VIEWER_ROLE, "1", COUNT_ROLE, "1", AGGREGATOR_ROLE, "10", RANGE_ROLE, "10");
    counts.forEach(
        (role, count) ->
            assertEquals(
                "[{_count:" + count + "}]",
                groupByAs(role + PATIENTS + REGIONS, q -> q.select(s(COUNT)).where(hasVisit))));
    assertFilterRefused(EXISTS_ROLE + PATIENTS + REGIONS, VISITS_TABLE, hasVisit);
    for (String role : List.of(COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE)) {
      assertRefused(
          role + PATIENTS + REGIONS,
          VISITS_TABLE,
          q -> q.select(s("_exists")).where(f(VISITS, EQUALS, "v1")));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE})
  void aPathOfBy_opensTheSameColumnsAsTheNestedSelection(String role) {
    SelectColumn number = s("_exists");
    String oneAndOthers = "[{_exists:true,by:{name:%s}},{_exists:true,by:null}]";
    assertEquals(
        oneAndOthers.formatted("true,label:true"), groupByAs(role, number, by("visits.urgent")));
    assertEquals(
        oneAndOthers.formatted("30,,label:x ≥ 30"), groupByAs(role, number, by("visits.minutes")));
    assertTrue(groupByAs(role + SITES, number, by("visits.sites")).contains("by:{name:A,label:A}"));
    assertTrue(groupByAs(role + REGIONS, number, by("site.region")).contains("name:north"));
    assertRefused(role, PATIENTS, number, by("born"));
    assertRefused(role, PATIENTS, number, by("height"));
    assertRefused(role, VISITS_TABLE, number, by("visits.day"));
    assertRefused(role, SITES, number, by(SITE));
    assertRefused(role, SITES, number, by("visits.sites"));
    assertRefused(role + SITES, REGIONS, number, by("site.region"));
    for (String path : List.of(ID, "visits.reason", "visits.sites.name")) {
      String refusal =
          assertThrows(MolgenisException.class, () -> groupByAs(role, number, by(path)))
              .getMessage();
      assertTrue(refusal.contains("Use an ontology or an enum"), refusal);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE})
  void theFilterOfAPath_followsTheRulesOfEachFilterInAGroupedCount(String role) {
    Filter urgent = f(VISITS, f(URGENT, EQUALS, true));
    assertTrue(
        groupByAs(role, s("_exists"), byPaths(path("visits.minutes", urgent)))
            .contains("name:30,"));
    for (Filter visits :
        List.of(
            f("reason", EQUALS, "pain"),
            f("minutes", Operator.BETWEEN, 35, 45),
            f(ID, Operator.TEXT_SEARCH, "v1"))) {
      assertRefused(
          role, VISITS_TABLE, s("_exists"), byPaths(path("visits.minutes", f(VISITS, visits))));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE})
  void belowViewer_breaksCanMergeTheBinsOfTheModel_andNotSplitThem(String role) {
    SelectColumn exists = s("_exists");
    assertDoesNotThrow(() -> groupByAs(role, exists, by("ageAtDeath").breaks("P65Y")));
    assertDoesNotThrow(() -> groupByAs(role, exists, by("diagnosed").breaks("10 years")));
    assertDoesNotThrow(() -> groupByAs(role, exists, by("diagnosed").breaks("2015-01-01")));
    assertTrue(groupByAs(role, exists, by("visits.minutes").breaks("30")).contains("name:30,"));

    assertRefused(role, PATIENTS, exists, by("ageAtDeath").breaks("P18Y", "P40Y"));
    assertRefused(role, PATIENTS, exists, by("diagnosed").breaks("1 year"));
    assertRefused(role, PATIENTS, exists, by("diagnosed").breaks("2016-01-01"));
    assertRefused(role, PATIENTS, exists, by("born").breaks("5 years"));
    assertRefused(role, PATIENTS, exists, by("height").breaks("150"));
    assertRefused(role, VISITS_TABLE, exists, by("visits.minutes").breaks("30", "35"));
    assertRefused(
        role, VISITS_TABLE, exists, byPaths(path("age"), path("visits.minutes")).breaks("50"));
    MolgenisException exception =
        assertThrows(
            MolgenisException.class, () -> groupByAs(role, exists, by("age").breaks("50", "51")));
    assertTrue(
        exception.getMessage().contains("'breaks' of 'age' are refused")
            && exception.getMessage().contains("'groupBreaks': 50"),
        exception.getMessage());
  }

  @Test
  void aWrongPath_namesNoColumnsOfATableWithoutARole() {
    for (String path : List.of("visits.unknown", "visits.urgent")) {
      assertRefused("Only" + PATIENTS, VISITS_TABLE, s(COUNT), by(path));
    }
  }

  @Test
  void theWeakestRoleOnAnyPathOfBy_decidesEachCount() {
    SelectColumn aliveOrUrgent = byPaths(path("alive"), path("visits.urgent"));
    assertEquals(
        "[{_count:3,by:{name:false,label:false}},{_count:12,by:{name:true,label:true}},"
            + "{_count:1,by:null}]",
        groupByAs(COUNT_ROLE + PATIENTS + REGIONS, s(COUNT), aliveOrUrgent));
    String viewerOfPatients = PATIENTS + REGIONS;
    assertEquals(
        groupByAs(VIEWER_ROLE, s(COUNT), by("alive")),
        groupByAs(AGGREGATOR_ROLE + viewerOfPatients, s(COUNT), by("alive")));
    for (String role : List.of(AGGREGATOR_ROLE, RANGE_ROLE)) {
      assertEquals(
          "[{_count:10,by:{name:false,label:false}},{_count:20,by:{name:true,label:true}},"
              + "{_count:10,by:null}]",
          groupByAs(role + viewerOfPatients, s(COUNT), aliveOrUrgent));
    }
    assertRefused(EXISTS_ROLE + viewerOfPatients, VISITS_TABLE, s(COUNT), aliveOrUrgent);
    assertRefused(
        AGGREGATOR_ROLE + viewerOfPatients, VISITS_TABLE, s("_sum", s("age")), aliveOrUrgent);
  }

  private static SelectColumn by(String path) {
    return byPaths(path(path));
  }

  private static SelectColumn byPaths(SelectPath... paths) {
    return s("_by").as("by").paths(paths);
  }

  @Test
  void aSum_needsViewerOnItsPath_andGivesNoRoundedCountAway() {
    SelectColumn area = s(SITE, s(REGION, s("_sum", s("area"))));
    assertRefused(COUNT_ROLE + REGIONS, SITES, area);
    assertEquals(
        "[{site:{region:{_sum:{area:5}}}}]", groupByAs(COUNT_ROLE + SITES + REGIONS, area));
    SelectColumn age = s("_sum", s("age"));
    UnaryOperator<Query> urgent = q -> q.select(age).where(f(VISITS, f(URGENT, EQUALS, true)));
    assertEquals("[{_sum:{age:660}}]", groupByAs(AGGREGATOR_ROLE + PATIENTS + REGIONS, age));
    assertRefused(AGGREGATOR_ROLE + PATIENTS + REGIONS, VISITS_TABLE, urgent);
    assertRefused(AGGREGATOR_ROLE + PATIENTS + REGIONS, VISITS_TABLE, age, s(VISITS, s(URGENT)));
    assertEquals("[{_sum:{age:40}}]", groupByAs(COUNT_ROLE + PATIENTS + REGIONS, urgent));
    for (String function : List.of("_sum", "_avg", "_min", "_max")) {
      SelectColumn ofASite = s(SITE, s(function, s("size")));
      String size = "_avg".equals(function) ? "7.0000000000000000" : "7";
      assertEquals(
          "[{site:{" + function + ":{size:" + size + "}}}]",
          groupByAs(COUNT_ROLE + SITES, q -> q.select(ofASite).where(f(SEX, EQUALS, "female"))));
      for (String role : List.of(AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE)) {
        assertRefused(role + SITES, PATIENTS, ofASite);
        assertRefused(role + SITES, PATIENTS, s(SEX), ofASite);
      }
    }
  }

  @Test
  void aColumnInheritedFromAnotherSchema_bringsTheRoleOfThatSchema() {
    String parentName = SCHEMA_NAME + "_parent";
    String childName = SCHEMA_NAME + "_child";
    createStaffThatInheritsFromPeople(parentName, childName);
    addMember(database.getSchema(parentName), AGGREGATOR_ROLE, AGGREGATOR_ROLE, "SeeTowns");
    addMember(database.getSchema(childName), AGGREGATOR_ROLE, VIEWER_ROLE);
    addMember(database.getSchema(parentName), VIEWER_ROLE, VIEWER_ROLE);
    addMember(database.getSchema(childName), VIEWER_ROLE, COUNT_ROLE);
    try {
      database.setActiveUser(user(AGGREGATOR_ROLE));
      Schema staff = database.getSchema(childName);
      Schema people = database.getSchema(parentName);
      assertGroupBy("[{_count:1}]", staff.groupBy("Staff").select(s(COUNT)));
      assertGroupBy("[{_count:10,sex:f}]", staff.groupBy("Staff").select(s(COUNT), s(SEX)));
      assertGroupBy(
          "[{_count:10}]", staff.groupBy("Staff").select(s(COUNT)).where(f(SEX, EQUALS, "f")));
      assertGroupBy(
          "[{_count:10,town:{name:T}}]",
          staff.groupBy("Staff").select(s(COUNT), s("town", s(NAME))));
      assertGroupBy("[{staff:{_count:10}}]", people.groupBy("Towns").select(s("staff", s(COUNT))));
      assertGroupBy(
          "[{_count:10}]",
          people.groupBy("Towns").select(s(COUNT)).where(f("staff", Operator.IS_NULL, false)));

      database.setActiveUser(user(VIEWER_ROLE));
      Schema staffAtCount = database.getSchema(childName);
      assertGroupBy("[{_count:1,sex:f}]", staffAtCount.groupBy("Staff").select(s(COUNT), s(SEX)));
      for (Query needsViewer :
          List.of(
              staffAtCount.groupBy("Staff").select(s("_exists"), s("age")),
              staffAtCount.groupBy("Staff").select(s("_sum", s("age"))),
              staffAtCount.groupBy("Staff").select(s(COUNT)).where(f(ID, EQUALS, "s1")))) {
        String refusal =
            assertThrows(MolgenisException.class, needsViewer::retrieveJSON).getMessage();
        assertTrue(refusal.contains("'Staff'"), refusal);
      }
    } finally {
      database.becomeAdmin();
    }
  }

  private static void createStaffThatInheritsFromPeople(String parentName, String childName) {
    database.dropSchemaIfExists(childName);
    Schema parent = database.dropCreateSchema(parentName);
    Schema child = database.dropCreateSchema(childName);
    parent.create(
        table("Towns", column(NAME).setPkey()),
        table(
            "People",
            column(ID).setPkey(),
            column(SEX).setType(ENUM).setAllowedValues("f"),
            column("age").setType(INT),
            column("town").setType(REF).setRefTable("Towns")));
    child.create(table("Staff").setImportSchema(parentName).setInheritName("People"));
    parent
        .getTable("Towns")
        .getMetadata()
        .add(
            column("staff")
                .setType(REFBACK)
                .setRefSchemaName(childName)
                .setRefTable("Staff")
                .setRefBack("town"));
    parent.getTable("Towns").insert(row(NAME, "T"));
    child.getTable("Staff").insert(row(ID, "s1", SEX, "f", "age", 40, "town", "T"));
    createRole(parent, "Towns", "Towns");
  }

  private static void assertGroupBy(String expected, Query groupBy) {
    String json = groupBy.retrieveJSON().replace("\"", "");
    assertEquals(expected, json.substring(json.indexOf('['), json.length() - 1));
  }

  @Test
  void aTableWithRowLevelRightsOnThePath_countsOnlyTheRowsThatTheUserMaySee() {
    String schemaName = SCHEMA_NAME + "_rowLevelPath";
    Schema hidden = database.dropCreateSchema(schemaName);
    hidden.create(
        table(SITES, column(NAME).setPkey()),
        table(PATIENTS, column(ID).setPkey()),
        table(
            VISITS_TABLE,
            column(ID).setPkey(),
            column("patient").setType(REF).setRefTable(PATIENTS),
            column(SITE).setType(REF).setRefTable(SITES)));
    hidden
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(VISITS).setType(REFBACK).setRefTable(VISITS_TABLE).setRefBack("patient"));
    hidden.createRole("Team");
    hidden.createRole("Other");
    hidden.grant("Team", new TablePermission(PATIENTS).select(true));
    hidden.grant("Team", new TablePermission(SITES).select(true));
    hidden.grant("Team", new TablePermission(VISITS_TABLE).select(true).rowLevel(true));
    hidden.getTable(SITES).insert(row(NAME, "A"), row(NAME, "B"));
    hidden.getTable(PATIENTS).insert(row(ID, "p1"), row(ID, "p2"));
    hidden
        .getTable(VISITS_TABLE)
        .insert(
            row(ID, "v1", "patient", "p1", SITE, "A")
                .set(Constants.MG_ROLES, new String[] {"Team"}),
            row(ID, "v2", "patient", "p2", SITE, "B")
                .set(Constants.MG_ROLES, new String[] {"Other"}));
    addMember(hidden, "Team", "Team");
    try {
      database.setActiveUser(user("Team"));
      assertGroupBy(
          "[{_count:1,visits:{site:{name:A}}},{_count:1,visits:null}]",
          database
              .getSchema(schemaName)
              .groupBy(PATIENTS)
              .select(s(COUNT), s(VISITS, s(SITE, s(NAME)))));
      assertGroupBy(
          "[{_count:1,by:{name:A,label:A}},{_count:1,by:null}]",
          database.getSchema(schemaName).groupBy(PATIENTS).select(s(COUNT), by("visits.site")));
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void range_seesTheSameAsAggregator() {
    SelectColumn[] columns = {s(COUNT), s("_exists"), s("_range", s("from"), s("to")), s(SEX)};
    assertEquals(groupByAs(AGGREGATOR_ROLE, columns), groupByAs(RANGE_ROLE, columns));
    assertRefused(RANGE_ROLE, SITES, s(COUNT), s(SITE, s(NAME)));
    assertRefused(RANGE_ROLE, PATIENTS, s("_sum", s("age")));
  }

  @Test
  void exists_seesWhichGroupsExist_andNoCount() {
    assertEquals(
        "[{_exists:true,sex:female},{_exists:true,sex:male},{_exists:true,sex:null}]",
        groupByAs(EXISTS_ROLE, s("_exists"), s(SEX)));
    assertEquals(
        "[{_exists:false}]",
        groupByAs(EXISTS_ROLE, q -> q.select(s("_exists")).where(f(SEX, EQUALS, "unknown"))));
    assertRefused(EXISTS_ROLE, PATIENTS, s(COUNT));
    assertRefused(EXISTS_ROLE, PATIENTS, s("_range", s("from")));
    assertRefused(EXISTS_ROLE, PATIENTS, s("_sum", s("age")));
    assertRefused(EXISTS_ROLE, PATIENTS, s("_exists"), s("born"));
    assertRefused(EXISTS_ROLE, SITES, s("_exists"), s(SITE, s(NAME)));
    assertFilterRefused(EXISTS_ROLE, PATIENTS, f(ID, EQUALS, "f1"));
  }

  @Test
  void exists_cannotSeeInTheOrderWhichGroupIsLarger() {
    assertEquals(
        "[{_exists:true,sex:female},{_exists:true,sex:male},{_exists:true,sex:null}]",
        groupByAs(
            EXISTS_ROLE,
            q -> q.select(s("_exists"), s(SEX)).orderBy(Map.of("_exists", Order.ASC))));
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE})
  void aNumberAMinimumAndAMaximum_needViewer(String role) {
    assertRefused(role, PATIENTS, s("_exists"), s("height"));
    assertFalse(groupByAs(VIEWER_ROLE, s("_exists"), s("height")).isEmpty());
    assertRefused(role, PATIENTS, s("_min", s("age")));
    assertRefused(role, PATIENTS, s("_max", s("age")));
  }

  @Test
  void belowViewer_aFilterTakesOnlyBinsWithGroupBreaksAsEnds() {
    for (String bin : List.of(",50", "50,")) {
      UnaryOperator<Query> inBin = q -> q.select(s(COUNT)).where(f("age", IN_BIN, bin));
      assertEquals(groupByAs(VIEWER_ROLE, inBin), groupByAs(COUNT_ROLE, inBin));
    }
    UnaryOperator<Query> longVisit =
        q -> q.select(s(COUNT)).where(f(VISITS, f("minutes", IN_BIN, "30,")));
    assertEquals("[{_count:1}]", groupByAs(COUNT_ROLE, longVisit));
    assertEquals("[{_count:10}]", groupByAs(AGGREGATOR_ROLE, longVisit));
    for (Filter filter :
        List.of(
            f("age", IN_BIN, "50,51"),
            f("age", IN_BIN, ",50", "49,"),
            f("age", Operator.BETWEEN, 50, null),
            f("age", EQUALS, 50))) {
      UnaryOperator<Query> count = q -> q.select(s(COUNT)).where(filter);
      String refusal =
          assertThrows(MolgenisException.class, () -> groupByAs(COUNT_ROLE, count)).getMessage();
      assertTrue(refusal.contains("'age'") && refusal.contains("'groupBreaks' 50"), refusal);
    }
    assertFilterRefused(COUNT_ROLE, PATIENTS, f("height", IN_BIN, "50,"));
    assertFilterRefused(COUNT_ROLE, PATIENTS, f("born", IN_BIN, "1980-01-01,1981-01-01"));
    assertFilterRefused(COUNT_ROLE, VISITS_TABLE, f(VISITS, f("minutes", IN_BIN, "31,")));
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE})
  void belowViewer_theEndsOfABinFitTheGroupBreaks_alsoForADateAndAPeriod(String role) {
    for (Filter fits :
        List.of(
            f("age", IN_BIN, "50,", ",50"),
            f("diagnosed", IN_BIN, "2000-01-01,2010-01-01", ",2005-01-01"),
            f("ageAtDeath", IN_BIN, "P18Y,P65Y", "P65Y,"))) {
      assertFalse(groupByAs(role, q -> q.select(s("_exists")).where(fits)).isEmpty());
    }
    for (Filter doesNotFit :
        List.of(
            f("age", IN_BIN, "50,51"),
            f("diagnosed", IN_BIN, "2000-01-02,"),
            f("diagnosed", IN_BIN, "2001-01-01,2005-01-01"),
            f("ageAtDeath", IN_BIN, "P19Y,"),
            f("ageAtDeath", IN_BIN, "P18Y,P64Y"))) {
      assertRefused(role, PATIENTS, q -> q.select(s("_exists")).where(doesNotFit));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {VIEWER_ROLE, COUNT_ROLE, EXISTS_ROLE})
  void aText_isNoDimension_andTheErrorDoesNotAskForViewer(String role) {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> groupByAs(role, s("_exists"), s(ID)));
    assertTrue(
        exception.getMessage().contains("cannot be a dimension. Use an ontology or an enum"),
        exception.getMessage());
  }

  @Test
  void anArrayOfRefs_countsARowOncePerLinkThatTheUserMaySee() {
    String schemaName = SCHEMA_NAME + "_rowLevel";
    Schema hidden = database.dropCreateSchema(schemaName);
    hidden.create(
        table("Tags", column(NAME).setPkey()),
        table(
            PATIENTS, column(ID).setPkey(), column("tags").setType(REF_ARRAY).setRefTable("Tags")));
    hidden.createRole("Team");
    hidden.createRole("Other");
    hidden.grant("Team", new TablePermission(PATIENTS).select(true));
    hidden.grant("Team", new TablePermission("Tags").select(true).rowLevel(true));
    hidden
        .getTable("Tags")
        .insert(
            row(NAME, "seen").set(Constants.MG_ROLES, new String[] {"Team"}),
            row(NAME, "hidden").set(Constants.MG_ROLES, new String[] {"Other"}));
    hidden
        .getTable(PATIENTS)
        .insert(
            row(ID, "twice", "tags", new String[] {"seen", "seen"}),
            row(ID, "both", "tags", new String[] {"seen", "hidden"}),
            row(ID, "one", "tags", new String[] {"hidden"}),
            row(ID, "none"));
    addMember(hidden, "Team", "Team");
    try {
      SelectColumn[] tags = {s(COUNT), s("tags", s(NAME))};
      assertEquals(
          "{\"Patients_groupBy\":[{\"_count\":2,\"tags\":{\"name\":\"hidden\"}},"
              + "{\"_count\":2,\"tags\":{\"name\":\"seen\"}},{\"_count\":1,\"tags\":null}]}",
          database.getSchema(schemaName).groupBy(PATIENTS).select(tags).retrieveJSON());
      database.setActiveUser(user("Team"));
      assertEquals(
          "{\"Patients_groupBy\":[{\"_count\":2,\"tags\":{\"name\":\"seen\"}},"
              + "{\"_count\":2,\"tags\":null}]}",
          database.getSchema(schemaName).groupBy(PATIENTS).select(tags).retrieveJSON());
      assertGroupBy(
          "[{_count:2,by:{name:seen,label:seen}},{_count:2,by:null}]",
          database.getSchema(schemaName).groupBy(PATIENTS).select(s(COUNT), by("tags")));
    } finally {
      database.becomeAdmin();
    }
  }

  private static void assertRefused(String user, String table, SelectColumn... columns) {
    assertRefused(user, table, q -> q.select(columns));
  }

  private static void assertFilterRefused(String user, String table, Filter filter) {
    assertRefused(user, table, q -> q.select(s(COUNT)).where(filter));
  }

  private static void assertRefused(String user, String table, UnaryOperator<Query> shape) {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> groupByAs(user, shape));
    assertTrue(exception.getMessage().contains("'" + table + "'"), exception.getMessage());
  }

  private static String groupByAs(String user, SelectColumn... columns) {
    return groupByAs(user, q -> q.select(columns));
  }

  private static String aggAs(String user, UnaryOperator<Query> shape) {
    try {
      database.setActiveUser(user(user));
      Query query = database.getSchema(SCHEMA_NAME).query("Patients_agg", s("count"));
      return shape.apply(query).retrieveJSON().replaceAll("[\" ]", "");
    } finally {
      database.becomeAdmin();
    }
  }

  private static String groupByAs(String user, UnaryOperator<Query> shape) {
    try {
      database.setActiveUser(user(user));
      String json = shape.apply(database.getSchema(SCHEMA_NAME).groupBy(PATIENTS)).retrieveJSON();
      return json.substring("{\"Patients_groupBy\":".length(), json.length() - 1).replace("\"", "");
    } finally {
      database.becomeAdmin();
    }
  }
}
