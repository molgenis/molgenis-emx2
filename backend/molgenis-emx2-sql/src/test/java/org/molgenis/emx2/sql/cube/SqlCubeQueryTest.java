package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ENUM_ARRAY;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_WORK_MEM_MB;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlCubeQueryTest {

  private static final String SCHEMA_NAME = SqlCubeQueryTest.class.getSimpleName();
  private static final String COUNTER = "SqlCubeQueryTestCounter";
  private static final String ROOT_READER = "SqlCubeQueryTestRootReader";
  private static final String ROOT_ONLY_ROLE = "RootOnly";
  private static final String PATIENTS = "Patients";
  private static final String SAMPLES = "samples";
  private static final String COUNT = "_count";
  private static final String LINKED_SCHEMA = SCHEMA_NAME + "_linked";
  private static final String CROSS_USER = "SqlCubeQueryTestCrossUser";
  private static final String SAMPLES_ONLY_ROLE = "SamplesOnly";
  private static final String SAMPLES_READER = "SqlCubeQueryTestSamplesReader";

  private static final String KEYS = SCHEMA_NAME + "_keys";
  private static final String PARENT = SCHEMA_NAME + "_parent";
  private static final String CHILD = SCHEMA_NAME + "_child";
  private static final String OPS = SCHEMA_NAME + "_ops";
  private static final String THINGS_ONLY_USER = "SqlCubeQueryTestThingsOnly";
  private static final String INHERIT = SCHEMA_NAME + "_inherit";
  private static final String VIEWER_USER = "SqlCubeQueryTestViewer";
  private static final String AGGREGATOR_USER = "SqlCubeQueryTestAggregator";
  private static final String EXISTS_USER = "SqlCubeQueryTestExists";
  private static final String MIXED_USER = "SqlCubeQueryTestMixed";
  private static final String MANAGER_USER = "SqlCubeQueryTestManager";
  private static final String REFUSED = "REFUSED";
  private static final String NAME = "name";
  private static final String SEX = "sex";
  private static final String EXISTS_FIELD = "_exists";
  private static final String ID = "id";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    for (String user :
        new String[] {
          COUNTER,
          ROOT_READER,
          CROSS_USER,
          SAMPLES_READER,
          VIEWER_USER,
          AGGREGATOR_USER,
          EXISTS_USER,
          THINGS_ONLY_USER,
          MIXED_USER,
          MANAGER_USER
        }) {
      if (!database.hasUser(new Username(user))) {
        database.addUser(new Username(user));
      }
    }
    database.dropSchemaIfExists(SCHEMA_NAME);
    database.dropSchemaIfExists(LINKED_SCHEMA);
    Schema linked = database.createSchema(LINKED_SCHEMA);
    linked.create(table("Colours", column("id").setPkey()));
    linked.getTable("Colours").insert(row("id", "red"));
    Schema schema = database.createSchema(SCHEMA_NAME);
    schema.create(
        table(
            "Paints",
            column("id").setPkey(),
            column("colour").setType(REF).setRefSchemaName(LINKED_SCHEMA).setRefTable("Colours")));
    schema.getTable("Paints").insert(row("id", "p1", "colour", "red"));
    linked.addMember(new Username(CROSS_USER), "Count");
    schema.addMember(new Username(CROSS_USER), "Viewer");
    schema.create(
        table(PATIENTS, column("id").setPkey(), column("age").setType(INT)),
        table(
            "Samples",
            column("id").setPkey(),
            column("patient").setType(REF).setRefTable(PATIENTS)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable("Samples").setRefBack("patient"));
    schema.getTable(PATIENTS).insert(row("id", "P1", "age", 3), row("id", "P2", "age", 4));
    schema.getTable("Samples").insert(row("id", "S1", "patient", "P1"));
    schema.create(
        table(
            "Events",
            column("id").setPkey(),
            column("born").setType(DATE),
            column("period").setType(DATE).setCubeBins("5 years"),
            column("era").setType(DATE).setCubeBins("2000-01-01,2010-01-01")));
    schema
        .getTable("Events")
        .insert(
            row("id", "E1", "born", "2001-01-01", "period", "2001-01-01", "era", "2001-01-01"),
            row("id", "E2", "born", "2020-01-01", "period", "2020-01-01", "era", "2010-01-01"));
    schema.addMember(new Username(COUNTER), "Count");
    schema.addMember(new Username(VIEWER_USER), "Viewer");
    schema.addMember(new Username(MANAGER_USER), "Manager");
    createKeys();
    createOperators();
    createInheritanceAcrossSchemas();
    createInheritanceInOneSchema();
    schema.createRole(ROOT_ONLY_ROLE);
    schema.grant(ROOT_ONLY_ROLE, new TablePermission(PATIENTS).select(true));
    schema.addMember(new Username(ROOT_READER), ROOT_ONLY_ROLE);
    schema.createRole(SAMPLES_ONLY_ROLE);
    schema.grant(SAMPLES_ONLY_ROLE, new TablePermission("Samples").select(true));
    schema.addMember(new Username(SAMPLES_READER), SAMPLES_ONLY_ROLE);
  }

  private static void createKeys() {
    database.dropSchemaIfExists(KEYS);
    Schema keys = database.createSchema(KEYS);
    keys.create(
        table("Codes").setTableType(TableType.ONTOLOGIES),
        table("Items", column("nr").setType(INT).setPkey()),
        table("Days", column("day").setType(DATE).setPkey()));
    keys.create(
        table(
            "Sites",
            column("code").setType(ONTOLOGY).setRefTable("Codes").setPkey(),
            column("kind").setType(ENUM).setAllowedValues("a", "b")),
        table(
            "Trips",
            column(ID).setPkey(),
            column("site").setType(REF).setRefTable("Sites"),
            column("item").setType(REF).setRefTable("Items"),
            column("day").setType(REF).setRefTable("Days"),
            column("mode").setType(ENUM).setAllowedValues("bike", "car")));
    keys.getTable("Codes").insert(row(NAME, "k1"), row(NAME, "k3"));
    keys.getTable("Items").insert(row("nr", 1), row("nr", 2));
    keys.getTable("Days").insert(row("day", "2020-01-01"), row("day", "2020-06-01"));
    keys.getTable("Sites").insert(row("code", "k3", "kind", "a"), row("code", "k1", "kind", "b"));
    for (int i = 0; i < 14; i++) {
      keys.getTable("Trips")
          .insert(
              row(
                  ID,
                  "t" + i,
                  "site",
                  i < 12 ? "k3" : "k1",
                  "item",
                  1 + i % 2,
                  "day",
                  i % 2 == 0 ? "2020-01-01" : "2020-06-01",
                  "mode",
                  "bike"));
    }
    keys.addMember(new Username(VIEWER_USER), "Viewer");
    keys.addMember(new Username(AGGREGATOR_USER), "Aggregator");
  }

  private static void createInheritanceAcrossSchemas() {
    database.dropSchemaIfExists(CHILD);
    database.dropSchemaIfExists(PARENT);
    Schema parent = database.createSchema(PARENT);
    Schema child = database.createSchema(CHILD);
    parent.create(
        table("Countries").setTableType(TableType.ONTOLOGIES),
        table(
            "Person",
            column(ID).setPkey(),
            column(SEX).setType(ENUM).setAllowedValues("f", "m"),
            column("country").setType(ONTOLOGY).setRefTable("Countries")));
    parent.getTable("Countries").insert(row(NAME, "BE"), row(NAME, "NL"));
    child.create(
        table("Employee", column("nick"), column("buddy").setType(REF).setRefTable("Employee"))
            .setImportSchema(PARENT)
            .setInheritName("Person"));
    for (int i = 0; i < 15; i++) {
      Row employee =
          row(
              ID,
              "e" + i,
              SEX,
              i % 2 == 0 ? "f" : "m",
              "country",
              i == 0 ? "BE" : "NL",
              "nick",
              "nick" + i);
      if (i >= 2) {
        employee.set("buddy", i < 9 ? "e1" : "e0");
      }
      child.getTable("Employee").insert(employee);
    }
    parent.addMember(new Username(VIEWER_USER), "Viewer");
    child.addMember(new Username(VIEWER_USER), "Viewer");
    parent.addMember(new Username(MIXED_USER), "Aggregator");
    child.addMember(new Username(MIXED_USER), "Viewer");
  }

  private static void createInheritanceInOneSchema() {
    database.dropSchemaIfExists(INHERIT);
    Schema schema = database.createSchema(INHERIT);
    schema.create(
        table("Flags").setTableType(TableType.ONTOLOGIES),
        table("Codes").setTableType(TableType.ONTOLOGIES));
    schema.create(
        table(
                "Special",
                column("grade").setType(ENUM).setAllowedValues("x", "y"),
                column("flag").setType(ONTOLOGY).setRefTable("Flags"))
            .setInheritName("Codes"));
    schema.getTable("Flags").insert(row(NAME, "hot"), row(NAME, "cold"));
    schema.getTable("Special").insert(row(NAME, "s1", "grade", "x", "flag", "hot"));
    schema.addMember(new Username(VIEWER_USER), "Viewer");
    schema.addMember(new Username(EXISTS_USER), "Exists");
  }

  private static String timeoutAs(String user, int seconds) {
    try {
      database.setActiveUser(new Username(user));
      return database
          .getSchema(SCHEMA_NAME)
          .cube(PATIENTS)
          .select(s(COUNT))
          .timeout(seconds)
          .retrieveJSON();
    } catch (MolgenisException e) {
      return REFUSED + ": " + e.getMessage();
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void timeoutAboveTheDefault_needsManagerOrAdmin_andNeverExceedsTheServerMaximum() {
    String expected = "{\"Patients_cube\":[{\"_count\":2}]}";
    assertEquals(expected, timeoutAs(VIEWER_USER, 5));
    String viewerRefused = timeoutAs(VIEWER_USER, 60);
    assertTrue(
        viewerRefused.startsWith(REFUSED) && viewerRefused.contains("Manager"), viewerRefused);
    assertEquals(expected, timeoutAs(MANAGER_USER, 60));
    assertEquals(expected, timeoutAs("admin", 60));
    String aboveMaximum = timeoutAs(MANAGER_USER, 601);
    assertTrue(aboveMaximum.startsWith(REFUSED) && aboveMaximum.contains("600"), aboveMaximum);
    assertTrue(timeoutAs(VIEWER_USER, 0).startsWith(REFUSED));
  }

  @Test
  void cubeOverTheMaximumNumber_waitsItsTimeLimit_thenIsRefused() throws Exception {
    whileThreeCubesRun(
        executor -> {
          MolgenisException refused = assertThrows(MolgenisException.class, () -> countPatients(1));
          assertTrue(
              refused.getMessage().contains("ran 3 cubes for the whole 1 seconds this cube waited"),
              refused.getMessage());
        });
  }

  @Test
  void cubeOverTheMaximumNumber_runsOnceAPlaceIsFree() throws Exception {
    AtomicReference<Future<String>> waiting = new AtomicReference<>();
    whileThreeCubesRun(
        executor -> {
          waiting.set(executor.submit(() -> countPatients(10)));
          assertThrows(TimeoutException.class, () -> waiting.get().get(1, TimeUnit.SECONDS));
        });
    assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", waiting.get().get());
  }

  private interface WhileCubesRun {
    void run(ExecutorService executor) throws Exception;
  }

  /** A lock on their root table keeps three cubes running until the body is done. */
  private static void whileThreeCubesRun(WhileCubesRun body) throws Exception {
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try (ExecutorService executor = Executors.newCachedThreadPool()) {
      try {
        executor.submit(() -> lockEvents(locked, release));
        assertTrue(locked.await(30, TimeUnit.SECONDS));
        List<Future<String>> running = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
          running.add(executor.submit(() -> countRows("Events", 60)));
        }
        awaitBlockedCubes(running);
        body.run(executor);
      } finally {
        release.countDown();
      }
    }
  }

  private static void lockEvents(CountDownLatch locked, CountDownLatch release) {
    database.tx(
        tx -> {
          ((SqlDatabase) tx)
              .getJooq()
              .execute(
                  "LOCK TABLE {0} IN ACCESS EXCLUSIVE MODE",
                  DSL.table(DSL.name(SCHEMA_NAME, "Events")));
          locked.countDown();
          awaitRelease(release);
        });
  }

  private static void awaitBlockedCubes(List<Future<String>> running) throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while (blockedOnEvents() < running.size()) {
      for (Future<String> cube : running) {
        if (cube.isDone()) {
          cube.get();
        }
      }
      assertTrue(System.nanoTime() < deadline, "three cubes should wait for the lock");
      Thread.sleep(50);
    }
  }

  private static int blockedOnEvents() {
    return ((SqlDatabase) database)
        .getJooq()
        .fetchOne(
            "select count(*) from pg_locks l join pg_class c on c.oid = l.relation "
                + "join pg_namespace n on n.oid = c.relnamespace "
                + "where n.nspname = ? and c.relname = 'Events' and not l.granted",
            SCHEMA_NAME)
        .get(0, Integer.class);
  }

  private static String countPatients(int timeoutSeconds) {
    return countRows(PATIENTS, timeoutSeconds);
  }

  private static String countRows(String table, int timeoutSeconds) {
    return database
        .getSchema(SCHEMA_NAME)
        .cube(table)
        .timeout(timeoutSeconds)
        .select(s(COUNT))
        .retrieveJSON();
  }

  @Test
  void cubeThatTimesOut_namesTheLimitThatApplied() throws Exception {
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
                                DSL.table(DSL.name(SCHEMA_NAME, PATIENTS)));
                        locked.countDown();
                        awaitRelease(release);
                      }));
      try {
        assertTrue(locked.await(30, TimeUnit.SECONDS));
        long start = System.nanoTime();
        MolgenisException exception =
            assertThrows(
                MolgenisException.class,
                () ->
                    database
                        .getSchema(SCHEMA_NAME)
                        .cube(PATIENTS)
                        .select(s(COUNT))
                        .timeout(2)
                        .retrieveJSON());
        assertTrue(
            exception.getMessage().contains("did not finish within 2 seconds"),
            exception.getMessage());
        long elapsedSeconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
        assertTrue(elapsedSeconds < 6, "the cube limit of 2 seconds was not applied");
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

  private static String jsonAs(
      String user, String schemaName, String table, UnaryOperator<Query> shape) {
    try {
      database.setActiveUser(new Username(user));
      return shape.apply(database.getSchema(schemaName).cube(table)).retrieveJSON();
    } catch (MolgenisException e) {
      return REFUSED + ": " + e.getMessage();
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void belowViewer_aKeyThatIsAnOntologyRefIsALinkLikeAnyOther_andTheFloorHidesSingleRows() {
    String root =
        jsonAs(AGGREGATOR_USER, KEYS, "Sites", q -> q.select(s("code", s(NAME)), s("_count")));
    String viaRef =
        jsonAs(
            AGGREGATOR_USER,
            KEYS,
            "Trips",
            q -> q.select(s("_count"), s("site", s("code", s(NAME)))));
    String inFilter =
        jsonAs(
            AGGREGATOR_USER,
            KEYS,
            "Trips",
            q ->
                q.select(s("_count"), s("mode"))
                    .where(f("site", f("code", f(NAME, Operator.EQUALS, "k3")))));
    assertEquals("{\"Sites_cube\":[]}", root);
    assertTrue(viaRef.contains("k3") && !viaRef.contains("k1"), viaRef);
    assertFalse(inFilter.startsWith(REFUSED), inFilter);
  }

  @Test
  void atViewer_aRefNodeOffersTheKeyOfItsTargetWhateverItsType() {
    String items =
        jsonAs(VIEWER_USER, KEYS, "Trips", q -> q.select(s("_count"), s("item", s("nr"))));
    assertTrue(items.contains("\"nr\":1") && items.contains("\"nr\":2"), items);
    String days =
        jsonAs(VIEWER_USER, KEYS, "Trips", q -> q.select(s("_count"), s("day", s("day"))));
    assertEquals(2, days.split("\"day\":\\{\"day\"", -1).length - 1, days);
  }

  @Test
  void belowCount_everyMeasureOfANodeIsNullUnderTenRows_andARangeStepsFromTen() {
    String node =
        jsonAs(
            AGGREGATOR_USER,
            KEYS,
            "Trips",
            q ->
                q.select(
                    s("mode"),
                    s("_count"),
                    s("site", s(EXISTS_FIELD), s("_range"), s("_count"))
                        .where(f("kind", Operator.EQUALS, "b"))));
    assertTrue(node.contains("\"_count\":14"), node);
    assertTrue(!node.contains("true") && !node.contains("\"_count\":2"), node);
    String range = jsonAs(AGGREGATOR_USER, KEYS, "Trips", q -> q.select(s("_range")));
    assertTrue(range.contains("\"from\":10,\"to\":19"), range);
  }

  @Test
  void aColumnOwnedByALowerTable_lowersTheLevelInEveryFormOfTheQuery() {
    Map<String, UnaryOperator<Query>> forms =
        Map.of(
            "selection",
            q -> q.select(s("_count"), s(SEX)),
            "leaf filter",
            q -> q.select(s("_count")).where(f(SEX, Operator.EQUALS, "m")),
            "nested filter",
            q -> q.select(s("_count")).where(f("country", f(NAME, Operator.EQUALS, "BE"))),
            "and",
            q -> q.select(s("_count")).where(FilterBean.and(f(SEX, Operator.EQUALS, "m"))),
            "or",
            q -> q.select(s("_count")).where(FilterBean.or(List.of(f(SEX, Operator.EQUALS, "m")))),
            "node filter",
            q -> q.select(s("_count"), s("buddy", s("_count")).where(f(SEX, Operator.EQUALS, "m"))),
            "orderby",
            q -> q.select(s("_count"), s(SEX)).orderBy(SEX, Order.ASC),
            "search filter",
            q -> q.select(s("_count")).where(f(Operator.TEXT_SEARCH, "e0")),
            "search",
            q -> q.select(s("_count")).search("e0"),
            "search on an own column",
            q -> q.select(s("_count")).where(f("nick", Operator.TEXT_SEARCH, "e0")));
    for (Map.Entry<String, UnaryOperator<Query>> form : forms.entrySet()) {
      String exact = jsonAs(VIEWER_USER, CHILD, "Employee", form.getValue());
      String lowered = jsonAs(MIXED_USER, CHILD, "Employee", form.getValue());
      assertFalse(exact.startsWith(REFUSED), form.getKey());
      assertNotEquals(exact, lowered, form.getKey());
      if (lowered.startsWith(REFUSED)) {
        assertTrue(
            lowered.contains("reads table Person, where your level is AGGREGATOR"),
            form.getKey() + ": " + lowered);
      }
    }
  }

  @Test
  void aNestedFilterThroughAnInheritedLinkInOneSchema_countsTheSubclassTable() {
    UnaryOperator<Query> nested =
        q -> q.select(s(EXISTS_FIELD)).where(f("flag", f(NAME, Operator.EQUALS, "hot")));
    String exact = jsonAs(VIEWER_USER, INHERIT, "Codes", nested);
    assertTrue(exact.contains("true"), exact);
    assertEquals("{\"Codes_cube\":[]}", jsonAs(EXISTS_USER, INHERIT, "Codes", nested));
  }

  private static void createOperators() {
    database.dropSchemaIfExists(OPS);
    Schema ops = database.createSchema(OPS);
    ops.create(table("Terms").setTableType(TableType.ONTOLOGIES));
    ops.getTable("Terms").getMetadata().add(column("since").setType(DATE));
    ops.create(
        table(
            "Peers",
            column("code").setPkey(),
            column("region").setType(ENUM).setAllowedValues("n", "s")),
        table("Sites", column("code").setPkey(), column(NAME).setPkey()));
    ops.create(
        table(
            "Things",
            column(ID).setPkey(),
            column("note"),
            column("a").setType(ENUM).setAllowedValues("a", "b"),
            column("tags").setType(ENUM_ARRAY).setAllowedValues("a", "b"),
            column("flag").setType(BOOL),
            column("term").setType(ONTOLOGY).setRefTable("Terms"),
            column("terms").setType(ONTOLOGY_ARRAY).setRefTable("Terms"),
            column("friend").setType(REF).setRefTable("Peers"),
            column("site").setType(REF).setRefTable("Sites"),
            column("age").setType(INT).setCubeBins("5,10"),
            column("born").setType(DATE).setCubeBins("2000-01-01,2010-01-01"),
            column("weight").setType(INT)));
    ops.getTable("Terms").insert(row(NAME, "t1", "since", "2020-04-01"));
    ops.getTable("Peers").insert(row("code", "p1", "region", "n"));
    ops.getTable("Sites").insert(row("code", "c", NAME, "n1"));
    ops.getTable("Things")
        .insert(
            row(
                ID,
                "x1",
                "note",
                "zebra",
                "a",
                "a",
                "tags",
                "a",
                "flag",
                true,
                "term",
                "t1",
                "terms",
                "t1",
                "friend",
                "p1",
                "site.code",
                "c",
                "site.name",
                "n1",
                "age",
                7,
                "born",
                "2001-01-01",
                "weight",
                3));
    ops.addMember(new Username(COUNTER), "Count");
    ops.addMember(new Username(AGGREGATOR_USER), "Aggregator");
    ops.addMember(new Username(VIEWER_USER), "Viewer");
    ops.createRole("ThingsOnly");
    ops.grant("ThingsOnly", new TablePermission("Things").select(true));
    ops.addMember(new Username(THINGS_ONLY_USER), "ThingsOnly");
  }

  private static final Map<String, Set<Operator>> ALLOWED_BELOW_VIEWER =
      Map.ofEntries(
          Map.entry("a", valueOperators()),
          Map.entry("tags", valueOperators()),
          Map.entry("flag", valueOperators()),
          Map.entry("term", ontologyOperators()),
          Map.entry("terms", ontologyOperators()),
          Map.entry("friend", Set.of(Operator.IS_NULL)),
          Map.entry("age", Set.of(Operator.BETWEEN, Operator.NOT_BETWEEN, Operator.IS_NULL)),
          Map.entry("born", Set.of(Operator.BETWEEN, Operator.NOT_BETWEEN, Operator.IS_NULL)),
          Map.entry("note", Set.of()),
          Map.entry(ID, Set.of()),
          Map.entry("weight", Set.of()));

  private static Set<Operator> valueOperators() {
    return Set.of(
        Operator.EQUALS,
        Operator.NOT_EQUALS,
        Operator.IS_NULL,
        Operator.MATCH_ANY,
        Operator.MATCH_ALL);
  }

  private static Set<Operator> ontologyOperators() {
    Set<Operator> operators = new HashSet<>(valueOperators());
    operators.addAll(
        Set.of(
            Operator.MATCH_ANY_INCLUDING_CHILDREN,
            Operator.MATCH_ANY_INCLUDING_PARENTS,
            Operator.MATCH_PATH));
    return operators;
  }

  private static Object[] sampleValues(String column, Operator operator) {
    if (operator == Operator.IS_NULL) {
      return new Object[] {true};
    }
    boolean range = operator.getName().contains("between");
    if (range && "age".equals(column)) {
      return new Object[] {5, 10};
    }
    if (range && "born".equals(column)) {
      return new Object[] {"2000-01-01", "2010-01-01"};
    }
    if (range) {
      return new Object[] {1, 2};
    }
    return switch (column) {
      case "a", "tags" -> new Object[] {"a"};
      case "flag" -> new Object[] {true};
      case "term", "terms" -> new Object[] {"t1"};
      case "friend" -> new Object[] {"p1"};
      default -> new Object[] {"zebra"};
    };
  }

  @Test
  void belowViewer_onlyTheAllowListPassesForEveryOperatorAndEveryKindOfColumn() {
    for (String user : List.of(COUNTER, AGGREGATOR_USER)) {
      for (Map.Entry<String, Set<Operator>> entry : ALLOWED_BELOW_VIEWER.entrySet()) {
        for (Operator operator : Operator.values()) {
          String column = entry.getKey();
          boolean group = operator == Operator.AND || operator == Operator.OR;
          Operator inside = group ? Operator.EQUALS : operator;
          Filter leaf = f(column, inside, sampleValues(column, inside));
          Filter filter =
              group ? new FilterBean(column, operator, new Object[0]).addSubfilters(leaf) : leaf;
          String json = jsonAs(user, OPS, "Things", q -> q.select(s("_exists")).where(filter));
          boolean refusedByTheCube = json.startsWith(REFUSED) && json.contains("needs Viewer");
          assertEquals(
              !entry.getValue().contains(inside),
              refusedByTheCube,
              user + " " + column + " " + operator + ": " + json);
        }
      }
    }
  }

  @Test
  void belowViewer_aSearchOperatorOnAnyColumnIsRefused_inEveryPlaceAFilterCanStand() {
    List<UnaryOperator<Query>> forms =
        List.of(
            q -> q.select(s("_count")).where(f("a", Operator.TEXT_SEARCH, "zebra")),
            q -> q.select(s("_count")).where(f("a", Operator.TRIGRAM_SEARCH, "zebra")),
            q -> q.select(s("_count")).where(f("tags", Operator.TEXT_SEARCH, "zebra")),
            q -> q.select(s("_count")).where(f(ID, Operator.TEXT_SEARCH, "zebra")),
            q -> q.select(s("_count")).where(f("term", Operator.TEXT_SEARCH, "zebra")),
            q ->
                q.select(s("_count"))
                    .where(
                        FilterBean.or(
                            List.of(
                                f("a", Operator.TEXT_SEARCH, "zebra"),
                                f("a", Operator.EQUALS, "b")))),
            q ->
                q.select(s("_count"))
                    .where(f("friend", f("region", Operator.TEXT_SEARCH, "zebra"))),
            q ->
                q.select(s("_count"), s("friend", s("region"))).where(f("a", Operator.EQUALS, "a")),
            q ->
                q.select(
                    s("_count"),
                    s("friend", s("_count")).where(f("region", Operator.TEXT_SEARCH, "zebra"))));
    for (String user : List.of(COUNTER, AGGREGATOR_USER)) {
      for (int i = 0; i < forms.size(); i++) {
        String json = jsonAs(user, OPS, "Things", forms.get(i));
        assertEquals(i == 7, !json.startsWith(REFUSED), user + " form " + i + ": " + json);
      }
    }
  }

  @Test
  void aFilterNameThatIsNoColumnIsRefusedAtEveryLevel_andANestedFilterNeedsALink() {
    assertTrue(
        jsonAs(
                VIEWER_USER,
                OPS,
                "Things",
                q -> q.select(s("_count")).where(f("site.name", Operator.EQUALS, "n1")))
            .startsWith(REFUSED));
    assertFalse(
        jsonAs(
                VIEWER_USER,
                OPS,
                "Things",
                q -> q.select(s("_count")).where(f("site", f(NAME, Operator.EQUALS, "n1"))))
            .startsWith(REFUSED));
    String nested =
        jsonAs(
            COUNTER,
            OPS,
            "Things",
            q -> q.select(s("_count")).where(f("a", f("note", Operator.EQUALS, "zebra"))));
    assertTrue(nested.startsWith(REFUSED) && !nested.contains("refTable"), nested);
  }

  @Test
  void aGroupIsAGroupWhateverItsColumn_andALeafHoldsNoSubfilters() {
    Filter hidden = f("friend", f("region", Operator.EQUALS, "n"));
    for (String name : List.of("or", "a", "_TEXT_SEARCH_COLUMN", "note")) {
      for (Operator group : List.of(Operator.AND, Operator.OR)) {
        Filter smuggled = new FilterBean(name, group, new Object[0]).addSubfilters(hidden);
        String json =
            jsonAs(THINGS_ONLY_USER, OPS, "Things", q -> q.select(s("_count")).where(smuggled));
        assertTrue(json.startsWith(REFUSED) && json.contains("Peers"), name + ": " + json);
      }
    }
    Filter leafWithSubfilters =
        new FilterBean("a", Operator.EQUALS, new Object[] {"a"}).addSubfilters(hidden);
    String json =
        jsonAs(VIEWER_USER, OPS, "Things", q -> q.select(s("_count")).where(leafWithSubfilters));
    assertTrue(json.startsWith(REFUSED) && json.contains("nested filter"), json);
  }

  @Test
  void aSmuggledGroupInOneFilterLowersTheLevelLikeAnyOther() {
    UnaryOperator<Query> smuggled =
        q ->
            q.select(s("_count"))
                .where(
                    new FilterBean("nick", Operator.OR, new Object[0])
                        .addSubfilters(f(SEX, Operator.EQUALS, "m")));
    String exact = jsonAs(VIEWER_USER, CHILD, "Employee", smuggled);
    assertFalse(exact.startsWith(REFUSED), exact);
    assertNotEquals(exact, jsonAs(MIXED_USER, CHILD, "Employee", smuggled));
  }

  @Test
  void anOntologyTablesOwnColumnTakesAnyOperatorAtEveryLevel_boundariesIncluded() {
    String json =
        jsonAs(
            AGGREGATOR_USER,
            OPS,
            "Things",
            q ->
                q.select(s("_count"))
                    .where(f("term", f("since", Operator.BETWEEN, "2020-03-01", "2020-06-01"))));
    assertFalse(json.startsWith(REFUSED), json);
  }

  @Test
  void aRefusedNameSaysWhatToDo_andOnlyALevelRefusalCarriesTheLevelSentence() {
    String unknown =
        jsonAs(
            AGGREGATOR_USER,
            OPS,
            "Things",
            q -> q.select(s("_count")).where(f("site.name", Operator.EQUALS, "n1")));
    assertTrue(unknown.contains("nested form"), unknown);
    assertFalse(
        unknown.contains("needs Viewer") || unknown.contains("answers at one level"), unknown);
    String notALink =
        jsonAs(
            AGGREGATOR_USER,
            OPS,
            "Things",
            q -> q.select(s("_count")).where(f("a", f("note", Operator.EQUALS, "x"))));
    assertFalse(
        notALink.contains("needs Viewer") || notALink.contains("answers at one level"), notALink);
    String level =
        jsonAs(
            AGGREGATOR_USER,
            OPS,
            "Things",
            q -> q.select(s("_count")).where(f("note", Operator.EQUALS, "x")));
    assertTrue(level.contains("needs Viewer"), level);
  }

  @Test
  void aBinBoundThatIsNoValueOfTheColumnType_isRefusedWithTheBinMessage() {
    String json =
        jsonAs(
            AGGREGATOR_USER,
            OPS,
            "Things",
            q -> q.select(s("_count")).where(f("age", Operator.BETWEEN, "5", "10.0")));
    assertTrue(json.startsWith(REFUSED) && json.contains("bin boundary"), json);
  }

  @Test
  void aLinkToATableWithoutALevel_namesThatTableInTheRefusal() {
    String json =
        jsonAs(
            THINGS_ONLY_USER,
            OPS,
            "Things",
            q -> q.select(s("_count")).where(f("friend", f("region", Operator.EQUALS, "n"))));
    assertTrue(json.contains("Peers"), json);
    String leaf =
        jsonAs(
            THINGS_ONLY_USER,
            OPS,
            "Things",
            q -> q.select(s("_count")).where(f("friend", Operator.IS_NULL, true)));
    assertTrue(leaf.contains("Peers"), leaf);
  }

  @Test
  void cubeWithoutDimensions_returnsOneRowWithTheTotal() {
    Query query = database.getSchema(SCHEMA_NAME).cube(PATIENTS).select(s(COUNT));
    assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", query.retrieveJSON());
  }

  @Test
  void cubeWorkMem_comesFromTheEnvironmentSetting() {
    Query query = database.getSchema(SCHEMA_NAME).cube(PATIENTS).select(s(COUNT));
    System.setProperty(MOLGENIS_CUBE_WORK_MEM_MB, "64");
    try {
      assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", query.retrieveJSON());
      System.setProperty(MOLGENIS_CUBE_WORK_MEM_MB, "0");
      assertThrows(MolgenisException.class, query::retrieveJSON);
    } finally {
      System.clearProperty(MOLGENIS_CUBE_WORK_MEM_MB);
    }
  }

  @Test
  void cubeOnATableWithoutAnyLevel_isRejected() {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> cubeJsonAs(SAMPLES_READER, s(COUNT)));
    assertTrue(exception.getMessage().contains("EXISTS"));
  }

  @Test
  void cubeAtCount_countsExact() {
    assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", cubeJsonAs(COUNTER, s(COUNT)));
  }

  @Test
  void linkToATableWithoutAnyLevel_isRejected() {
    assertEquals("{\"Patients_cube\":[{\"_count\":2}]}", cubeJsonAs(ROOT_READER, s(COUNT)));
    MolgenisException exception =
        assertThrows(
            MolgenisException.class, () -> cubeJsonAs(ROOT_READER, s(COUNT), s(SAMPLES, s(COUNT))));
    assertTrue(exception.getMessage().contains("Samples"));
  }

  @Test
  void linkedTableInAnotherSchema_followsTheUsersLevelInThatSchema() {
    try {
      database.setActiveUser(new Username(CROSS_USER));
      assertThrows(
          MolgenisException.class,
          () ->
              database
                  .getSchema(SCHEMA_NAME)
                  .cube("Paints")
                  .select(s("colour", s("id")))
                  .retrieveJSON());
      assertTrue(
          database
              .getSchema(SCHEMA_NAME)
              .cube("Paints")
              .select(s("colour", s(COUNT)))
              .retrieveJSON()
              .contains("\"_count\""));
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void numberColumn_cannotBeADimension() {
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () -> database.getSchema(SCHEMA_NAME).cube(PATIENTS).select(s("age")).retrieveJSON());
    assertTrue(exception.getMessage().contains("cannot be a dimension"));
  }

  @Test
  void belowViewer_aDateRangeMustFallOnTheBinsOfTheColumn() {
    assertRangeAccepted("born", "2000-01-01", "2002-01-01");
    assertRangeAccepted("born", null, "2002-01-01");
    assertRangeRejected("born", "2000-03-01", "2001-01-01", "1 January of any year");
    assertRangeAccepted("period", "2000-01-01", "2005-01-01");
    assertRangeRejected("period", "2003-01-01", "2005-01-01", "multiple of 5");
    assertRangeAccepted("era", "2000-01-01", "2010-01-01");
    assertRangeRejected("era", "2000-01-01", "2005-01-01", "2000-01-01, 2010-01-01");
    assertRangeRejected("era", "2000-01-01", "2000-01-01", "2000-01-01, 2010-01-01");
  }

  @Test
  void belowViewer_aDateRangeIsHalfOpen_soAdjacentRangesNeverShareAValue() {
    assertEquals(1, eventsCount("era", null, "2010-01-01"));
    assertEquals(1, eventsCount("era", "2010-01-01", null));
    assertEquals(1, eventsCount("era", "2000-01-01", "2010-01-01"));
    assertRangeRejected("era", "2000-01-01", "2005-01-01", "half-open");
  }

  private static int eventsCount(String column, String from, String to) {
    Matcher matcher = Pattern.compile("\"_count\":(\\d+)").matcher(eventsCubeAs(column, from, to));
    assertTrue(matcher.find());
    return Integer.parseInt(matcher.group(1));
  }

  private static void assertRangeAccepted(String column, String from, String to) {
    String json = eventsCubeAs(column, from, to);
    assertTrue(json.contains("\"_count\":1"), json);
  }

  private static void assertRangeRejected(String column, String from, String to, String allowed) {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> eventsCubeAs(column, from, to));
    assertTrue(exception.getMessage().contains("bin boundary"), exception.getMessage());
    assertTrue(exception.getMessage().contains(allowed), exception.getMessage());
  }

  private static String eventsCubeAs(String column, String from, String to) {
    try {
      database.setActiveUser(new Username(COUNTER));
      return database
          .getSchema(SCHEMA_NAME)
          .cube("Events")
          .select(s(COUNT))
          .where(f(column, Operator.BETWEEN, from, to))
          .retrieveJSON();
    } finally {
      database.becomeAdmin();
    }
  }

  private static String cubeJsonAs(String user, SelectColumn... columns) {
    try {
      database.setActiveUser(new Username(user));
      return database.getSchema(SCHEMA_NAME).cube(PATIENTS).select(columns).retrieveJSON();
    } finally {
      database.becomeAdmin();
    }
  }
}
