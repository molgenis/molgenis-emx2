package org.molgenis.emx2.sql.groupby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.AUTO_ID;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.EMAIL;
import static org.molgenis.emx2.ColumnType.EMAIL_ARRAY;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ENUM_ARRAY;
import static org.molgenis.emx2.ColumnType.FILE;
import static org.molgenis.emx2.ColumnType.HYPERLINK;
import static org.molgenis.emx2.ColumnType.HYPERLINK_ARRAY;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.ColumnType.STRING_ARRAY;
import static org.molgenis.emx2.ColumnType.TEXT;
import static org.molgenis.emx2.ColumnType.TEXT_ARRAY;
import static org.molgenis.emx2.Constants.MOLGENIS_GROUP_BY_WORK_MEM_MB;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlGroupByQueryTest {

  private static final String SCHEMA_NAME = SqlGroupByQueryTest.class.getSimpleName();
  private static final String COUNTER = "SqlGroupByQueryTestCounter";
  private static final String BASE_TABLE_READER = "SqlGroupByQueryTestBaseTableReader";
  private static final String BASE_TABLE_ONLY_ROLE = "BaseTableOnly";
  private static final String PATIENTS = "Patients";
  private static final String SAMPLES = "samples";
  private static final String COUNT = "_count";
  private static final String LINKED_SCHEMA = SCHEMA_NAME + "_linked";
  private static final String CROSS_USER = "SqlGroupByQueryTestCrossUser";
  private static final String SAMPLES_ONLY_ROLE = "SamplesOnly";
  private static final String SAMPLES_READER = "SqlGroupByQueryTestSamplesReader";

  private static final String KEYS = SCHEMA_NAME + "_keys";
  private static final String PARENT = SCHEMA_NAME + "_parent";
  private static final String CHILD = SCHEMA_NAME + "_child";
  private static final String OPS = SCHEMA_NAME + "_ops";
  private static final String THINGS_ONLY_USER = "SqlGroupByQueryTestThingsOnly";
  private static final String COUNT_PEERS_USER = "SqlGroupByQueryTestCountPeers";
  private static final String INHERIT = SCHEMA_NAME + "_inherit";
  private static final int PLACES = GroupBySettings.maxConcurrentGroupedCounts();
  private static final String VIEWER_USER = "SqlGroupByQueryTestViewer";
  private static final String AGGREGATOR_USER = "SqlGroupByQueryTestAggregator";
  private static final String COUNT_THINGS_USER = "SqlGroupByQueryTestCountThings";
  private static final String MIXED_USER = "SqlGroupByQueryTestMixed";
  private static final String MANAGER_USER = "SqlGroupByQueryTestManager";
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
          BASE_TABLE_READER,
          CROSS_USER,
          SAMPLES_READER,
          VIEWER_USER,
          AGGREGATOR_USER,
          COUNT_THINGS_USER,
          THINGS_ONLY_USER,
          COUNT_PEERS_USER,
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
    schema.create(table("Events", column("id").setPkey()));
    schema.addMember(new Username(COUNTER), "Count");
    schema.addMember(new Username(VIEWER_USER), "Viewer");
    schema.addMember(new Username(MANAGER_USER), "Manager");
    createKeys();
    createOperators();
    createInheritanceAcrossSchemas();
    createInheritanceInOneSchema();
    schema.createRole(BASE_TABLE_ONLY_ROLE);
    schema.grant(BASE_TABLE_ONLY_ROLE, new TablePermission(PATIENTS).select(true));
    schema.addMember(new Username(BASE_TABLE_READER), BASE_TABLE_ONLY_ROLE);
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
    keys.addMember(new Username(COUNTER), "Count");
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
    parent.addMember(new Username(MIXED_USER), "Count");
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
  }

  private static String timeoutAs(String user, int seconds) {
    try {
      database.setActiveUser(new Username(user));
      return database
          .getSchema(SCHEMA_NAME)
          .groupBy(PATIENTS)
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
    String expected = "{\"Patients_groupBy\":[{\"_count\":2}]}";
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
  void groupedCountOverTheMaximumNumber_waitsItsTimeLimit_thenIsRefused() throws Exception {
    whileAllPlacesAreTaken(
        executor -> {
          MolgenisException refused = assertThrows(MolgenisException.class, () -> countPatients(1));
          assertTrue(
              refused
                  .getMessage()
                  .contains(
                      "ran %d grouped counts for the whole 1 seconds this one waited"
                          .formatted(PLACES)),
              refused.getMessage());
        });
  }

  @Test
  void groupedCountOverTheMaximumNumber_runsOnceAPlaceIsFree() throws Exception {
    AtomicReference<Future<String>> waiting = new AtomicReference<>();
    whileAllPlacesAreTaken(
        executor -> {
          waiting.set(executor.submit(() -> countPatients(10)));
          assertThrows(TimeoutException.class, () -> waiting.get().get(1, TimeUnit.SECONDS));
        });
    assertEquals("{\"Patients_groupBy\":[{\"_count\":2}]}", waiting.get().get());
  }

  private interface WhileGroupedCountsRun {
    void run(ExecutorService executor) throws Exception;
  }

  /**
   * A lock on their base table keeps a grouped count running in each place until the body is done.
   */
  private static void whileAllPlacesAreTaken(WhileGroupedCountsRun body) throws Exception {
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try (ExecutorService executor = Executors.newCachedThreadPool()) {
      try {
        executor.submit(() -> lockEvents(locked, release));
        assertTrue(locked.await(30, TimeUnit.SECONDS));
        List<Future<String>> running = new ArrayList<>();
        for (int i = 0; i < PLACES; i++) {
          running.add(executor.submit(() -> countRows("Events", 60)));
        }
        awaitBlockedGroupedCounts(running);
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

  private static void awaitBlockedGroupedCounts(List<Future<String>> running) throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while (blockedOnEvents() < running.size()) {
      for (Future<String> groupBy : running) {
        if (groupBy.isDone()) {
          groupBy.get();
        }
      }
      assertTrue(System.nanoTime() < deadline, "all grouped counts should wait for the lock");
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
        .groupBy(table)
        .timeout(timeoutSeconds)
        .select(s(COUNT))
        .retrieveJSON();
  }

  @Test
  void groupedCountThatTimesOut_namesTheLimitThatApplied() throws Exception {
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
                        .groupBy(PATIENTS)
                        .select(s(COUNT))
                        .timeout(2)
                        .retrieveJSON());
        assertTrue(
            exception.getMessage().contains("did not finish within 2 seconds"),
            exception.getMessage());
        long elapsedSeconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
        assertTrue(elapsedSeconds < 6, "the grouped count limit of 2 seconds was not applied");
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
      return shape.apply(database.getSchema(schemaName).groupBy(table)).retrieveJSON();
    } catch (MolgenisException e) {
      return REFUSED + ": " + e.getMessage();
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void atViewer_aRefTableOffersItsKeyWhateverItsType() {
    String items =
        jsonAs(VIEWER_USER, KEYS, "Trips", q -> q.select(s("_count"), s("item", s("nr"))));
    assertTrue(items.contains("\"nr\":1") && items.contains("\"nr\":2"), items);
    String days =
        jsonAs(VIEWER_USER, KEYS, "Trips", q -> q.select(s("_count"), s("day", s("day"))));
    assertEquals(2, days.split("\"day\":\\{\"day\"", -1).length - 1, days);
  }

  @Test
  void aRange_givesTheCountInStepsOfTen() {
    String range = jsonAs(COUNTER, KEYS, "Trips", q -> q.select(s("_range")));
    assertTrue(range.contains("\"from\":10,\"to\":19"), range);
  }

  @Test
  void aColumnInheritedFromAnotherSchema_followsTheUsersRoleInThatSchema() {
    UnaryOperator<Query> onId = q -> q.select(s(COUNT)).where(f(ID, Operator.EQUALS, "e1"));
    String refused = jsonAs(MIXED_USER, CHILD, "Employee", onId);
    assertTrue(refused.startsWith(REFUSED) && refused.contains("Person"), refused);
    assertFalse(jsonAs(VIEWER_USER, CHILD, "Employee", onId).startsWith(REFUSED));

    UnaryOperator<Query> search = q -> q.select(s(COUNT)).search("e14");
    refused = jsonAs(MIXED_USER, CHILD, "Employee", search);
    assertTrue(refused.startsWith(REFUSED) && refused.contains("Person"), refused);
    assertTrue(jsonAs(VIEWER_USER, CHILD, "Employee", search).contains("\"_count\":1"));

    UnaryOperator<Query> sex = q -> q.select(s(COUNT), s(SEX));
    assertEquals(
        jsonAs(VIEWER_USER, CHILD, "Employee", sex), jsonAs(MIXED_USER, CHILD, "Employee", sex));

    UnaryOperator<Query> country = q -> q.select(s(COUNT), s("country", s(NAME)));
    String expected = jsonAs(VIEWER_USER, CHILD, "Employee", country);
    assertTrue(expected.contains("\"_count\":14"), expected);
    assertEquals(expected, jsonAs(MIXED_USER, CHILD, "Employee", country));
  }

  @Test
  void aNestedFilterThroughALinkOfASubclass_selectsTheRow() {
    String exact =
        jsonAs(
            VIEWER_USER,
            INHERIT,
            "Codes",
            q -> q.select(s(EXISTS_FIELD)).where(f("flag", f(NAME, Operator.EQUALS, "hot"))));
    assertTrue(exact.contains("true"), exact);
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
            column("region").setType(ENUM).setAllowedValues("n", "s"),
            column("size").setType(INT)),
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
            column("age").setType(INT).setGroupBreaks("5", "10"),
            column("born").setType(DATE).setGroupBreaks("2000-01-01", "2010-01-01"),
            column("weight").setType(INT)));
    ops.getTable("Terms").insert(row(NAME, "t1", "since", "2020-04-01"));
    ops.getTable("Peers").insert(row("code", "p1", "region", "n", "size", 2));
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
    ops.addMember(new Username(COUNT_THINGS_USER), "Count");
    ops.addMember(new Username(COUNT_THINGS_USER), "ThingsOnly");
    ops.createRole("PeersOnly");
    ops.grant("PeersOnly", new TablePermission("Peers").select(true));
    ops.addMember(new Username(COUNT_PEERS_USER), "Count");
    ops.addMember(new Username(COUNT_PEERS_USER), "PeersOnly");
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
    for (String name : List.of("or", "a", "_TEXT_SEARCH_COLUMN", "note")) {
      for (Operator group : List.of(Operator.AND, Operator.OR)) {
        String matching = thingsInAGroup(name, group, "n");
        assertTrue(matching.contains("\"_count\":1"), name + ": " + matching);
        String other = thingsInAGroup(name, group, "s");
        assertFalse(
            other.startsWith(REFUSED) || other.contains("\"_count\":1"), name + ": " + other);
      }
    }
    Filter leafWithSubfilters =
        new FilterBean("a", Operator.EQUALS, new Object[] {"a"})
            .addSubfilters(f("friend", f("region", Operator.EQUALS, "n")));
    String json =
        jsonAs(VIEWER_USER, OPS, "Things", q -> q.select(s("_count")).where(leafWithSubfilters));
    assertTrue(json.startsWith(REFUSED) && json.contains("nested filter"), json);
  }

  private static String thingsInAGroup(String name, Operator group, String region) {
    Filter filter =
        new FilterBean(name, group, new Object[0])
            .addSubfilters(f("friend", f("region", Operator.EQUALS, region)));
    return jsonAs(VIEWER_USER, OPS, "Things", q -> q.select(s(COUNT)).where(filter));
  }

  @Test
  void aRangeFilterOnAColumnOfAnOntology_works() {
    String json =
        jsonAs(
            COUNTER,
            OPS,
            "Things",
            q ->
                q.select(s("_count"))
                    .where(f("term", f("since", Operator.BETWEEN, "2020-03-01", "2020-06-01"))));
    assertTrue(json.contains("\"_count\":1"), json);
  }

  @Test
  void aRefusedFilterName_saysWhatToDo() {
    String unknown =
        jsonAs(
            COUNTER,
            OPS,
            "Things",
            q -> q.select(s("_count")).where(f("site.name", Operator.EQUALS, "n1")));
    assertTrue(unknown.contains("nested form"), unknown);
  }

  @Test
  void aFilterAtCount_takesEnumBooleanAndOntologyColumnsOnly() {
    for (String name : List.of("a", "tags", "flag", "term", "terms")) {
      Filter filter = f(name, Operator.IS_NULL, false);
      assertTrue(thingsAs(COUNTER, filter).contains("\"_count\":1"), name);
    }
    for (String name : List.of(ID, "note", "age", "born", "weight", "friend")) {
      Filter filter = f(name, Operator.IS_NULL, false);
      assertTrue(
          rowsOrGroupsAs(VIEWER_USER, ops -> ops.query("Things").select(s(ID)).where(filter))
              .contains("x1"),
          name);
      assertTrue(thingsAs(VIEWER_USER, filter).contains("\"_count\":1"), name);
      assertTrue(thingsAs(COUNTER, filter).startsWith(REFUSED), name);
      Filter group = FilterBean.or(f("a", Operator.EQUALS, "b"), filter);
      assertTrue(thingsAs(COUNTER, group).startsWith(REFUSED), "or " + name);
    }
  }

  @Test
  void aFilterOnARefAtCount_needsViewerOnTheTargetTable_exceptThroughItsEnum() {
    for (Filter filter :
        List.of(
            f("friend", Operator.IS_NULL, false), f("friend", f("code", Operator.EQUALS, "p1")))) {
      assertTrue(thingsAs(COUNT_PEERS_USER, filter).contains("\"_count\":1"));
      assertTrue(thingsAs(COUNTER, filter).startsWith(REFUSED));
    }
    Filter onAnEnum = f("friend", f("region", Operator.EQUALS, "n"));
    assertTrue(thingsAs(COUNTER, onAnEnum).contains("\"_count\":1"));
  }

  @Test
  void aFilterOnAColumnOfATableWithoutPermission_isRefused() {
    for (Filter filter :
        List.of(
            f("friend", f("region", Operator.EQUALS, "n")), f("friend", Operator.IS_NULL, false))) {
      String refused = thingsAs(THINGS_ONLY_USER, filter);
      assertTrue(refused.startsWith(REFUSED) && refused.contains("Peers"), refused);
    }
  }

  private static String thingsAs(String user, Filter filter) {
    return jsonAs(user, OPS, "Things", q -> q.select(s(COUNT)).where(filter));
  }

  private static String rowsOrGroupsAs(String user, Function<Schema, Query> query) {
    try {
      database.setActiveUser(new Username(user));
      return query.apply(database.getSchema(OPS)).retrieveJSON();
    } catch (MolgenisException e) {
      return REFUSED + ": " + e.getMessage();
    } finally {
      database.becomeAdmin();
    }
  }

  private static void assertGroupBy(boolean allowed, String user, SelectColumn column) {
    String groupBy = jsonAs(user, OPS, "Things", q -> q.select(s(COUNT), column));
    assertEquals(
        allowed, !groupBy.startsWith(REFUSED), user + " " + column.getColumn() + ": " + groupBy);
  }

  @Test
  void atCount_aGroupedCount_groupsByAnOntologyColumn_andNotByAColumnOfALinkedTable() {
    assertGroupBy(true, COUNTER, s("term", s(NAME)));
    assertGroupBy(true, COUNTER, s("terms", s(NAME)));
    assertGroupBy(false, COUNTER, s("friend", s("code")));
  }

  @Test
  void atViewer_aGroupedCount_groupsByEveryKindOfColumn() {
    assertGroupBy(true, VIEWER_USER, s("term", s(NAME)));
    assertGroupBy(true, VIEWER_USER, s("terms", s(NAME)));
    assertGroupBy(true, VIEWER_USER, s("a"));
    assertGroupBy(true, VIEWER_USER, s("friend", s("code")));
  }

  @Test
  void aSumAndAnAverage_needViewer() {
    for (String aggregate : List.of("_sum", "_avg")) {
      String refused =
          jsonAs(COUNTER, OPS, "Things", q -> q.select(s(COUNT), s(aggregate, s("weight"))));
      assertTrue(refused.startsWith(REFUSED), refused);
      assertFalse(
          jsonAs(VIEWER_USER, OPS, "Things", q -> q.select(s(COUNT), s(aggregate, s("weight"))))
              .startsWith(REFUSED));
    }
  }

  @Test
  void aLinkToATableAtCount_offersItsCountsAndEnums_andNoLabelOrSum() {
    for (String aggregate : List.of(COUNT, EXISTS_FIELD, "_range")) {
      String json =
          jsonAs(COUNT_THINGS_USER, OPS, "Things", q -> q.select(s("friend", s(aggregate))));
      assertFalse(json.startsWith(REFUSED), json);
    }
    assertGroupBy(false, COUNT_THINGS_USER, s("friend", s("code")));
    SelectColumn anEnum = s("friend", s("region"));
    assertEquals(
        jsonAs(VIEWER_USER, OPS, "Things", q -> q.select(s(COUNT), anEnum)),
        jsonAs(COUNT_THINGS_USER, OPS, "Things", q -> q.select(s(COUNT), anEnum)));
    String sum =
        jsonAs(
            COUNT_THINGS_USER,
            OPS,
            "Things",
            q -> q.select(s(COUNT), s("friend", s("_sum", s("size")))));
    assertTrue(sum.startsWith(REFUSED), sum);
  }

  @Test
  void anAggregator_seesACountRoundedUpToTens() {
    assertEquals(
        "{\"Things_groupBy\":[{\"_count\":10}]}",
        jsonAs(AGGREGATOR_USER, OPS, "Things", q -> q.select(s(COUNT))));
  }

  @Test
  void groupedCountWithoutDimensions_returnsOneRowWithTheTotal() {
    Query query = database.getSchema(SCHEMA_NAME).groupBy(PATIENTS).select(s(COUNT));
    assertEquals("{\"Patients_groupBy\":[{\"_count\":2}]}", query.retrieveJSON());
  }

  @Test
  void groupedCountWorkMem_comesFromTheEnvironmentSetting() {
    Query query = database.getSchema(SCHEMA_NAME).groupBy(PATIENTS).select(s(COUNT));
    System.setProperty(MOLGENIS_GROUP_BY_WORK_MEM_MB, "64");
    try {
      assertEquals("{\"Patients_groupBy\":[{\"_count\":2}]}", query.retrieveJSON());
      System.setProperty(MOLGENIS_GROUP_BY_WORK_MEM_MB, "0");
      assertThrows(MolgenisException.class, query::retrieveJSON);
    } finally {
      System.clearProperty(MOLGENIS_GROUP_BY_WORK_MEM_MB);
    }
  }

  @Test
  void emptyEnvironmentSetting_countsAsNotSet() {
    Query query = database.getSchema(SCHEMA_NAME).groupBy(PATIENTS).select(s(COUNT));
    System.setProperty(MOLGENIS_GROUP_BY_WORK_MEM_MB, "");
    try {
      assertEquals("{\"Patients_groupBy\":[{\"_count\":2}]}", query.retrieveJSON());
    } finally {
      System.clearProperty(MOLGENIS_GROUP_BY_WORK_MEM_MB);
    }
  }

  @Test
  void groupedCountOnATableWithoutAnyPermission_isRejected() {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> groupByJsonAs(SAMPLES_READER, s(COUNT)));
    assertTrue(exception.getMessage().toUpperCase().contains("COUNT"), exception.getMessage());
  }

  @Test
  void groupedCountAtCount_countsExact() {
    assertEquals("{\"Patients_groupBy\":[{\"_count\":2}]}", groupByJsonAs(COUNTER, s(COUNT)));
  }

  @Test
  void linkToATableWithoutAnyLevel_isRejected() {
    assertEquals(
        "{\"Patients_groupBy\":[{\"_count\":2}]}", groupByJsonAs(BASE_TABLE_READER, s(COUNT)));
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () -> groupByJsonAs(BASE_TABLE_READER, s(COUNT), s(SAMPLES, s(COUNT))));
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
                  .groupBy("Paints")
                  .select(s("colour", s("id")))
                  .retrieveJSON());
      assertTrue(
          database
              .getSchema(SCHEMA_NAME)
              .groupBy("Paints")
              .select(s("colour", s(COUNT)))
              .retrieveJSON()
              .contains("\"_count\""));
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void aNumberOfTheBaseTable_givesOneGroupPerValue() {
    assertEquals(
        "{\"Patients_groupBy\":[{\"_count\":1,\"age\":3},{\"_count\":1,\"age\":4}]}",
        groupByJsonAs(VIEWER_USER, s(COUNT), s("age")));
  }

  @Test
  void aTextOfTheBaseTable_cannotBeADimension() {
    List<ColumnType> texts =
        List.of(
            STRING,
            STRING_ARRAY,
            TEXT,
            TEXT_ARRAY,
            EMAIL,
            EMAIL_ARRAY,
            HYPERLINK,
            HYPERLINK_ARRAY,
            AUTO_ID);
    Schema schema = database.dropCreateSchema(SCHEMA_NAME + "_text");
    TableMetadata notes = table("Notes", column("id").setPkey());
    texts.forEach(type -> notes.add(column(type.name()).setType(type)));
    schema.create(notes);
    for (ColumnType type : texts) {
      Query groupBy = schema.groupBy("Notes").select(s(COUNT), s(type.name()));
      MolgenisException exception =
          assertThrows(MolgenisException.class, groupBy::retrieveJSON, type.name());
      assertTrue(
          exception.getMessage().contains("cannot be a dimension. Use an ontology or an enum"),
          exception.getMessage());
    }
  }

  @Test
  void aNumberOfALinkedTable_cannotBeADimension() {
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () ->
                database
                    .getSchema(SCHEMA_NAME)
                    .groupBy("Samples")
                    .select(s("patient", s("age")))
                    .retrieveJSON());
    assertTrue(exception.getMessage().contains("cannot be a dimension"));
  }

  @Test
  void aFileOfALinkedRow_cannotBeADimension() {
    Schema schema = database.dropCreateSchema(SCHEMA_NAME + "_file");
    schema.create(table("Docs", column(ID).setPkey(), column("scan").setType(FILE)));
    schema.create(
        table("Visits", column(ID).setPkey(), column("doc").setType(REF).setRefTable("Docs")));
    Query groupBy = schema.groupBy("Visits").select(s(COUNT), s("doc", s("scan")));

    MolgenisException refused = assertThrows(MolgenisException.class, groupBy::retrieveJSON);
    assertTrue(refused.getMessage().contains("cannot be a dimension"), refused.getMessage());
  }

  @Test
  void aTableWithoutAKey_hasNoGroupedCount() {
    Schema schema = database.dropCreateSchema(SCHEMA_NAME + "_noKey");
    schema.create(table("Notes", column("text")));
    Query groupBy = schema.groupBy("Notes").select(s(COUNT));

    MolgenisException refused = assertThrows(MolgenisException.class, groupBy::retrieveJSON);
    assertTrue(refused.getMessage().contains("needs a primary key"), refused.getMessage());
  }

  private static String groupByJsonAs(String user, SelectColumn... columns) {
    try {
      database.setActiveUser(new Username(user));
      return database.getSchema(SCHEMA_NAME).groupBy(PATIENTS).select(columns).retrieveJSON();
    } finally {
      database.becomeAdmin();
    }
  }
}
