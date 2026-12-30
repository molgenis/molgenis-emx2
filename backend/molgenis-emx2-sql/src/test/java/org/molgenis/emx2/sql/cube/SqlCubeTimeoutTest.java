package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.NOT_EQUALS;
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
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.SelectPath;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlCubeTimeoutTest {

  private static final String SCHEMA_NAME = SqlCubeTimeoutTest.class.getSimpleName();
  private static final String SLOW_SCHEMA_NAME = SCHEMA_NAME + "_slow";
  private static final String PATIENTS = "Patients";
  private static final String RECORDS = "Records";
  private static final String COUNT = "_count";
  private static final String INSTRUMENT = "instrument";
  private static final String EVENT = "event";
  private static final String PATIENT = "patient";
  private static final String ID = "id";
  private static final String CUBE_PACKAGE = "org.molgenis.emx2.sql.cube";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    createFixture(SLOW_SCHEMA_NAME);
    addBulkRecords(database.getSchema(SLOW_SCHEMA_NAME));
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

  private static SelectColumn[] recordsPerInstrumentAndEvent() {
    return new SelectColumn[] {
      s(COUNT), s("records", s(COUNT), s(INSTRUMENT, s(ID)), s(EVENT, s(ID))),
    };
  }

  @Test
  void cubeThatTimesOut_namesListStepsIndexEntryAndWaysOut() throws Exception {
    String message =
        timeoutMessage(database.getSchema(SLOW_SCHEMA_NAME), recordsPerInstrumentAndEvent());
    assertEquals(
        "Transaction failed: Cube on Patients did not finish within 1 seconds. List steps in"
            + " the query: Patients.records. An indexes entry would serve it: table Records:"
            + " instrument,event,patient. Add a filter to the cube, or split it per group: run"
            + " one cube per value of a dimension. A Manager of the schema or an admin can run the"
            + " cube with a longer time limit, up to the server maximum of 600 seconds, with the"
            + " timeout argument.",
        message);
  }

  @Test
  void cubeThatTimesOutOnAPathOfBy_namesTheListsOnThatPath() throws Exception {
    String message =
        timeoutMessage(
            database.getSchema(SLOW_SCHEMA_NAME),
            s(COUNT),
            s("_by").as("by").paths(SelectPath.path("records.instrument")));
    assertTrue(message.contains("query: Patients.records."), message);
    assertTrue(message.contains("table Records: instrument,patient"), message);
  }

  @Test
  void facetThatTimesOut_advisesAFilterAndNamesTheIndexEntry() throws Exception {
    Schema schema = database.getSchema(SLOW_SCHEMA_NAME);
    String message =
        timeoutMessage(schema, schema.facet(PATIENTS, SelectPath.path("records.instrument")));
    assertEquals(
        "Transaction failed: Facet on Patients did not finish within 1 seconds. An indexes entry"
            + " would serve it: table Records: instrument,patient. Add a filter to the facet.",
        message);
  }

  @Test
  void cubeThatTimesOutOnADeclaredIndex_namesNoEntry() throws Exception {
    String schemaName = SCHEMA_NAME + "_hint";
    createFixture(schemaName);
    addBulkRecords(database.getSchema(schemaName));
    database.getSchema(schemaName).migrate(indexes("instrument,event,patient"));
    String message = timeoutMessage(database.getSchema(schemaName), recordsPerInstrumentAndEvent());
    assertTrue(message.contains("No indexes entry applies."), message);
    assertFalse(message.contains("declared"), message);
    assertFalse(message.contains("would serve it"), message);
  }

  @Test
  void cubeThatTimesOut_logsOneWarnWithTheNamesAndPathsAndNoFilterValue() throws Exception {
    Schema schema = database.getSchema(SLOW_SCHEMA_NAME);
    Query query =
        cube(schema, recordsPerInstrumentAndEvent())
            .where(f("records", f(INSTRUMENT, f(ID, NOT_EQUALS, "SECRETVALUE"))));
    List<String> warnings = new ArrayList<>();
    Appender appender = warnAppender(warnings);
    LoggerConfig logger = cubeLogger();
    logger.addAppender(appender, Level.WARN, null);
    try {
      timeoutMessage(schema, query);
    } finally {
      logger.removeAppender(appender.getName());
      appender.stop();
    }
    assertEquals(
        List.of(
            "Cube timed out: schema SqlCubeTimeoutTest_slow, table Patients, limit 1 seconds,"
                + " dimensions [records.instrument.id,"
                + " records.event.id], filters [records.instrument.id]"),
        warnings);
  }

  @SuppressWarnings("PMD.CloseResource") // the shared logger context must stay open
  private static LoggerConfig cubeLogger() {
    Configurator.setLevel(CUBE_PACKAGE, Level.WARN);
    return LoggerContext.getContext(false).getConfiguration().getLoggerConfig(CUBE_PACKAGE);
  }

  private static Appender warnAppender(List<String> warnings) {
    Appender appender =
        new AbstractAppender("cubeTimeouts", null, null, true, Property.EMPTY_ARRAY) {
          @Override
          public void append(LogEvent event) {
            String line = event.getMessage().getFormattedMessage();
            if (line.contains(SLOW_SCHEMA_NAME)) {
              warnings.add(line);
            }
          }
        };
    appender.start();
    return appender;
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
    assertTrue(message.contains("No indexes entry applies."), message);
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
    assertTrue(message.contains("No indexes entry applies."), message);
    assertFalse(message.contains("taken"), message);
    String withKind = timeoutMessage(schema, s(COUNT), s("samples", s("kind"), s("taken")));
    assertTrue(withKind.contains("did not finish within"), withKind);
    assertFalse(withKind.contains("An indexes entry would serve it"), withKind);
  }

  private static String timeoutMessage(Schema schema, SelectColumn... columns) throws Exception {
    return timeoutMessage(schema, cube(schema, columns));
  }

  /** Another transaction locks the root table, so the cube reaches its time limit. */
  private static String timeoutMessage(Schema schema, Query query) throws Exception {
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
        return assertThrows(MolgenisException.class, query.timeout(1)::retrieveJSON).getMessage();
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

  private static Query cube(Schema schema, SelectColumn... columns) {
    return schema.cube(PATIENTS).select(columns);
  }

  private static SchemaMetadata indexes(String indexes) {
    SchemaMetadata metadata = new SchemaMetadata();
    metadata.create(table(RECORDS).setIndexes(indexes.split(";")));
    return metadata;
  }
}
