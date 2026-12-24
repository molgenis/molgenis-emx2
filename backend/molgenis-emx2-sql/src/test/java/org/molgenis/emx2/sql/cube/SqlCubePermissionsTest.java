package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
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
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;

/** Twelve women in site A, three men in site B, and one patient without a sex or a site. */
class SqlCubePermissionsTest {

  private static final String SCHEMA_NAME = SqlCubePermissionsTest.class.getSimpleName();
  private static final String PATIENTS = "Patients";
  private static final String SITES = "Sites";
  private static final String REGIONS = "Regions";
  private static final String COUNT = "_count";
  private static final String ID = "id";
  private static final String NAME = "name";
  private static final String SEX = "sex";
  private static final String SITE = "site";
  private static final String REGION = "region";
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
        table(REGIONS, column(NAME).setPkey()),
        table(SITES, column(NAME).setPkey(), column(REGION).setType(REF).setRefTable(REGIONS)),
        table(
            PATIENTS,
            column(ID).setPkey(),
            column(SEX).setType(ENUM).setAllowedValues("female", "male"),
            column("alive").setType(BOOL),
            column("age").setType(INT).setGroupBreaks("50"),
            column("born").setType(DATE),
            column("height").setType(INT),
            column(SITE).setType(REF).setRefTable(SITES)),
        table(
            "Visits",
            column(ID).setPkey(),
            column("urgent").setType(BOOL),
            column("patient").setType(REF).setRefTable(PATIENTS)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column("visits").setType(REFBACK).setRefTable("Visits").setRefBack("patient"));
    schema.getTable(REGIONS).insert(row(NAME, "north"));
    schema.getTable(SITES).insert(row(NAME, "A", REGION, "north"), row(NAME, "B"));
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
    schema.getTable("Visits").insert(row(ID, "v1", "patient", "f0", "urgent", true));
    createRole(schema, SITES, SITES);
    createRole(schema, REGIONS, REGIONS);
    createRole(schema, SITES + REGIONS, SITES, REGIONS);
    createRole(schema, PATIENTS + REGIONS, PATIENTS, REGIONS);
    for (String role : List.of(VIEWER_ROLE, COUNT_ROLE, AGGREGATOR_ROLE)) {
      addMember(schema, role, role);
      addMember(schema, role + SITES, role, "See" + SITES);
      addMember(schema, role + REGIONS, role, "See" + REGIONS);
      addMember(schema, role + SITES + REGIONS, role, "See" + SITES + REGIONS);
      addMember(schema, role + PATIENTS + REGIONS, role, "See" + PATIENTS + REGIONS);
    }
    addMember(schema, RANGE_ROLE, RANGE_ROLE);
    addMember(schema, EXISTS_ROLE, EXISTS_ROLE);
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
        cubeAs(COUNT_ROLE, s(COUNT), s(SEX)));
    for (String column : List.of(SEX, "alive", "age")) {
      assertEquals(
          cubeAs(VIEWER_ROLE, s(COUNT), s(column)), cubeAs(COUNT_ROLE, s(COUNT), s(column)));
    }
  }

  @Test
  void aggregator_hasTheRightsOfCount_andSeesCountsRoundedUpToTens() {
    assertEquals(
        "[{_count:20,sex:female},{_count:10,sex:male},{_count:10,sex:null}]",
        cubeAs(AGGREGATOR_ROLE, s(COUNT), s(SEX)));
  }

  @Test
  void aggregator_cannotSeeInTheOrderWhichSmallGroupIsLarger() {
    UnaryOperator<Query> smallestFirst =
        q -> q.select(s(COUNT), s(SEX)).orderBy(Map.of(COUNT, Order.ASC));
    assertEquals(
        "[{_count:1,sex:null},{_count:3,sex:male},{_count:12,sex:female}]",
        cubeAs(COUNT_ROLE, smallestFirst));
    assertEquals(
        "[{_count:10,sex:male},{_count:10,sex:null},{_count:20,sex:female}]",
        cubeAs(AGGREGATOR_ROLE, smallestFirst));
  }

  @Test
  void aggregator_getsARangeThatEndsAtTheRoundedCount() {
    SelectColumn range = s("_range", s("from"), s("to"));
    UnaryOperator<Query> females = q -> q.select(range).where(f(SEX, EQUALS, "female"));
    UnaryOperator<Query> nobody = q -> q.select(range).where(f(SEX, EQUALS, "unknown"));
    assertEquals("[{_range:{from:10,to:19}}]", cubeAs(COUNT_ROLE, females));
    assertEquals("[{_range:{from:11,to:20}}]", cubeAs(AGGREGATOR_ROLE, females));
    assertEquals("[{_range:{from:0,to:0}}]", cubeAs(AGGREGATOR_ROLE, nobody));
  }

  @Test
  void aggregator_cannotSubtractTheGroupsFromAnExactTotal() {
    assertEquals(
        "[{_count:20,_totalOver:null,sex:female},{_count:10,_totalOver:null,sex:male},"
            + "{_count:10,_totalOver:null,sex:null},{_count:20,_totalOver:[sex]}]",
        cubeAs(AGGREGATOR_ROLE, s(COUNT), s("_totalOver"), s(SEX)));
  }

  @Test
  void aggregator_seesTheSameCountInAggAsInACube_andZeroStaysZero() {
    assertEquals("[{_count:20}]", cubeAs(AGGREGATOR_ROLE, s(COUNT)));
    assertEquals("{Patients_agg:{count:20}}", aggAs(AGGREGATOR_ROLE, q -> q));
    UnaryOperator<Query> nobody = q -> q.where(f(ID, EQUALS, "nobody"));
    assertEquals("{Patients_agg:{count:0}}", aggAs(AGGREGATOR_ROLE, nobody));
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE})
  void aLinkedTable_needsViewerOnItAndOnEachTableOnItsPath(String role) {
    SelectColumn site = s(SITE, s(NAME));
    SelectColumn region = s(SITE, s(REGION, s(NAME)));
    String count = "[{_count:" + (AGGREGATOR_ROLE.equals(role) ? 20 : 12);
    assertTrue(cubeAs(role + SITES, s(COUNT), site).startsWith(count + ",site:{name:A}}"));
    assertTrue(
        cubeAs(role + SITES + REGIONS, s(COUNT), region)
            .startsWith(count + ",site:{region:{name:north}}}"));
    assertRefused(role, SITES, s(COUNT), site);
    assertRefused(role + SITES, REGIONS, s(COUNT), region);
    assertRefused(role + REGIONS, SITES, s(COUNT), region);
    assertRefused(role + PATIENTS + REGIONS, SITES, s(COUNT), region);
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE})
  void aYearASumAnAverageAndAColumnOfALinkedTable_needViewer(String role) {
    assertRefused(role, PATIENTS, s(COUNT), s("born"));
    assertRefused(role, PATIENTS, s("_sum", s("age")));
    assertRefused(role, PATIENTS, s("_avg", s("age")));
    assertRefused(role, "Visits", s(COUNT), s("visits", s("urgent")));
    assertThrows(MolgenisException.class, () -> cubeAs(role, q -> q.select(s(COUNT)).search("f1")));
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE})
  void aTextSearchUnderAColumn_searchesTheWholeRow_andNeedsViewerOnItsTable(String role) {
    for (Operator search : List.of(Operator.TEXT_SEARCH, Operator.TRIGRAM_SEARCH)) {
      Filter underSex = f(SEX, search, "m2");
      assertEquals("[{_count:1}]", cubeAs(VIEWER_ROLE, q -> q.select(s(COUNT)).where(underSex)));
      assertFilterRefused(role, PATIENTS, underSex);
      assertFilterRefused(role, PATIENTS, or(f(SEX, EQUALS, "male"), underSex));
      assertFilterRefused(
          role + PATIENTS + REGIONS, "Visits", f("visits", f("urgent", search, "v1")));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE})
  void aFilterOnALinkedTable_needsViewerThere_alsoOnAnEnumOrABoolean(String role) {
    Filter urgent = f("urgent", EQUALS, true);
    assertEquals(
        "[{_count:1}]", cubeAs(VIEWER_ROLE, q -> q.select(s(COUNT)).where(f("visits", urgent))));
    String seesPatients = role + PATIENTS + REGIONS;
    assertFilterRefused(seesPatients, "Visits", f("visits", urgent));
    assertRefused(seesPatients, "Visits", s(COUNT), s("visits", s(COUNT)).where(urgent));
  }

  @Test
  void range_seesTheSameAsAggregator() {
    SelectColumn[] columns = {s(COUNT), s("_exists"), s("_range", s("from"), s("to")), s(SEX)};
    assertEquals(cubeAs(AGGREGATOR_ROLE, columns), cubeAs(RANGE_ROLE, columns));
    assertRefused(RANGE_ROLE, SITES, s(COUNT), s(SITE, s(NAME)));
    assertRefused(RANGE_ROLE, PATIENTS, s("_sum", s("age")));
  }

  @Test
  void exists_seesWhichGroupsExist_andNoCount() {
    assertEquals(
        "[{_exists:true,sex:female},{_exists:true,sex:male},{_exists:true,sex:null}]",
        cubeAs(EXISTS_ROLE, s("_exists"), s(SEX)));
    assertEquals(
        "[{_exists:false}]",
        cubeAs(EXISTS_ROLE, q -> q.select(s("_exists")).where(f(SEX, EQUALS, "unknown"))));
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
        cubeAs(
            EXISTS_ROLE,
            q -> q.select(s("_exists"), s(SEX)).orderBy(Map.of("_exists", Order.ASC))));
  }

  @ParameterizedTest
  @ValueSource(strings = {COUNT_ROLE, AGGREGATOR_ROLE, RANGE_ROLE, EXISTS_ROLE})
  void aTextANumberAMinimumAndAMaximum_needViewer(String role) {
    for (SelectColumn column : List.of(s(ID), s("height"))) {
      assertRefused(role, PATIENTS, s("_exists"), column);
      assertFalse(cubeAs(VIEWER_ROLE, s("_exists"), column).isEmpty());
    }
    assertRefused(role, PATIENTS, s("_min", s("age")));
    assertRefused(role, PATIENTS, s("_max", s("age")));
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
          "{\"Patients_cube\":[{\"_count\":2,\"tags\":{\"name\":\"hidden\"}},"
              + "{\"_count\":2,\"tags\":{\"name\":\"seen\"}},{\"_count\":1,\"tags\":null}]}",
          database.getSchema(schemaName).cube(PATIENTS).select(tags).retrieveJSON());
      database.setActiveUser(user("Team"));
      assertEquals(
          "{\"Patients_cube\":[{\"_count\":2,\"tags\":{\"name\":\"seen\"}},"
              + "{\"_count\":2,\"tags\":null}]}",
          database.getSchema(schemaName).cube(PATIENTS).select(tags).retrieveJSON());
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
    MolgenisException exception = assertThrows(MolgenisException.class, () -> cubeAs(user, shape));
    assertTrue(exception.getMessage().contains("'" + table + "'"), exception.getMessage());
  }

  private static String cubeAs(String user, SelectColumn... columns) {
    return cubeAs(user, q -> q.select(columns));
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

  private static String cubeAs(String user, UnaryOperator<Query> shape) {
    try {
      database.setActiveUser(user(user));
      String json = shape.apply(database.getSchema(SCHEMA_NAME).cube(PATIENTS)).retrieveJSON();
      return json.substring("{\"Patients_cube\":".length(), json.length() - 1).replace("\"", "");
    } finally {
      database.becomeAdmin();
    }
  }
}
