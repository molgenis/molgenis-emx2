package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jooq.DSLContext;
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlCubeIndexAdviceTest {

  private static final String SCHEMA_NAME = SqlCubeIndexAdviceTest.class.getSimpleName();
  private static final String PATIENTS = "Patients";
  private static final String RECORDS = "Records";
  private static final String ID = "id";
  private static final String COUNT = "_count";
  private static final String PATIENT = "participant ref";
  private static final String INSTRUMENT = "instrument used";
  private static final String EVENT = "collection event";
  private static final SelectColumn RECORDS_PER_VARIABLE_AND_EVENT =
      s("records", s(EVENT, s(ID)), s(INSTRUMENT, s("variables", s(ID))));

  private static Database database;
  private static Schema schema;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(PATIENTS, column(ID).setPkey()),
        table("Instruments", column(ID).setPkey()),
        table("Events", column(ID).setPkey()),
        table(
            "Variables",
            column(ID).setPkey(),
            column("instruments").setType(REF_ARRAY).setRefTable("Instruments")),
        table(
            RECORDS,
            column(ID).setPkey(),
            column(PATIENT).setType(REF).setRefTable(PATIENTS),
            column(INSTRUMENT).setType(REF).setRefTable("Instruments"),
            column(EVENT).setType(REF).setRefTable("Events")),
        table(
            "Samples",
            column(ID).setPkey(),
            column("type").setType(ENUM).setAllowedValues("blood", "tissue"),
            column("patient").setType(REF).setRefTable(PATIENTS)),
        table("Tissues", column("frozen").setType(BOOL)).setInheritName("Samples"));
    addRefback(PATIENTS, "tissues", "Tissues", "patient");
    addRefback(PATIENTS, "records", RECORDS, PATIENT);
    addRefback(PATIENTS, "samples", "Samples", "patient");
    addRefback("Instruments", "variables", "Variables", "instruments");
    insertRecords();
  }

  private static void addRefback(String table, String name, String refTable, String refBack) {
    schema
        .getTable(table)
        .getMetadata()
        .add(column(name).setType(REFBACK).setRefTable(refTable).setRefBack(refBack));
  }

  private static void insertRecords() {
    schema.getTable(PATIENTS).insert(rows("p", 20));
    schema.getTable("Instruments").insert(rows("i", 100));
    schema.getTable("Events").insert(rows("e", 10));
    schema
        .getTable("Variables")
        .insert(
            row(ID, "v0", "instruments", "i0"),
            row(ID, "v1", "instruments", "i0"),
            row(ID, "v2", "instruments", "i1"),
            row(ID, "v3", "instruments", "i1"));
    List<Row> records = new ArrayList<>();
    for (int i = 0; i < 20_000; i++) {
      records.add(
          row(ID, "r" + i, PATIENT, "p" + i % 20, INSTRUMENT, "i" + i / 20 % 100)
              .setString(EVENT, "e" + i / 2000));
    }
    schema.getTable(RECORDS).insert(records);
  }

  private static List<Row> rows(String prefix, int count) {
    List<Row> result = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      result.add(row(ID, prefix + i));
    }
    return result;
  }

  @Test
  void theEntryThatATimeoutNames_servesTheLookupOfACubePerVariable() throws Exception {
    String message = timeoutMessage(s(COUNT), RECORDS_PER_VARIABLE_AND_EVENT);
    Matcher entry = Pattern.compile("table Records: ([^.]+)\\.").matcher(message);
    assertTrue(entry.find(), message);
    assertEquals("instrument used,collection event,participant ref", entry.group(1));

    SchemaMetadata metadata = new SchemaMetadata();
    metadata.create(table(RECORDS).setIndexes(entry.group(1)));
    schema.migrate(metadata);

    String index =
        jooq()
            .fetchSingle(
                "select indexname from pg_indexes where schemaname = {0} and tablename = {1}"
                    + " and indexdef like '%\"instrument used\", \"collection event\","
                    + " \"participant ref\"%'",
                DSL.inline(SCHEMA_NAME), DSL.inline(RECORDS))
            .into(String.class);
    String plan = planOfTheCube();
    assertTrue(plan.contains(index), plan);
    assertTrue(
        timeoutMessage(s(COUNT), RECORDS_PER_VARIABLE_AND_EVENT)
            .contains("No indexes entry applies."));
  }

  private static String planOfTheCube() {
    jooq().execute("vacuum (analyze) {0}", DSL.name(SCHEMA_NAME, RECORDS));
    SqlCubeQuery cube =
        new SqlCubeQuery((SqlTableMetadata) schema.getTable(PATIENTS).getMetadata());
    cube.select(s(COUNT), RECORDS_PER_VARIABLE_AND_EVENT);
    return jooq()
        .fetch("explain " + cube.toJooqSelect().getSQL(ParamType.INLINED))
        .formatCSV(false);
  }

  @Test
  void aCubeOverTwoLists_namesAnEntryForEach() throws Exception {
    String message =
        timeoutMessage(s(COUNT), s("samples", s("type")), s("records", s(EVENT, s(ID))));
    assertTrue(
        message.contains(
            "List steps in the query: Patients.samples, Patients.records. An indexes entry would"
                + " serve it: table Samples: type,patient and table Records:"
                + " collection event,participant ref. Add"),
        message);
  }

  @Test
  void aCubeOverASubclass_namesTheTableThatStoresTheColumns() throws Exception {
    String inherited = timeoutMessage(s(COUNT), s("tissues", s("type")));
    assertTrue(inherited.contains("serve it: table Samples: type,patient."), inherited);
    String inTwoTables = timeoutMessage(s(COUNT), s("tissues", s("frozen")));
    assertTrue(inTwoTables.contains("No indexes entry applies"), inTwoTables);
  }

  @Test
  void aCubeWithSubtotals_stopsAtItsTimeLimit() throws Exception {
    long start = System.nanoTime();
    String message = timeoutMessage(s(COUNT), s("samples", s("type")), s("_totalOver"));
    assertTrue(message.contains("did not finish within 1 seconds"), message);
    assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start) < 5);
  }

  @Test
  void aCubeInATransaction_leavesTheSettingsOfThatTransactionAlone() {
    database.tx(
        db -> {
          DSLContext jooq = ((SqlDatabase) db).getJooq();
          String before = settings(jooq);
          db.getSchema(SCHEMA_NAME).cube(PATIENTS).select(s(COUNT)).retrieveJSON();
          assertEquals(before, settings(jooq));
        });
  }

  private static String settings(DSLContext jooq) {
    return jooq.fetch(
            "select name, setting from pg_settings where name in ('work_mem', 'enable_sort',"
                + " 'enable_nestloop', 'enable_mergejoin',"
                + " 'max_parallel_workers_per_gather', 'parallel_tuple_cost', 'statement_timeout')"
                + " order by name")
        .formatCSV();
  }

  private static DSLContext jooq() {
    return ((SqlDatabase) database).getJooq();
  }

  /** Another transaction locks the base table, so the cube reaches its time limit. */
  private static String timeoutMessage(SelectColumn... columns) throws Exception {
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
        return assertThrows(
                MolgenisException.class,
                schema.cube(PATIENTS).select(columns).timeout(1)::retrieveJSON)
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
}
