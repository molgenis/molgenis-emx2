package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ENUM_ARRAY;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.SelectColumn;

class SqlCubeSpeedTest {

  private static final String SCHEMA_NAME = SqlCubeSpeedTest.class.getSimpleName();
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

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    createFixture(SCHEMA_NAME);
    createFixture(INDEXED_SCHEMA_NAME);
    createFixture(SLOW_SCHEMA_NAME);
    addBulkRecords(database.getSchema(SLOW_SCHEMA_NAME));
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
    assertEquals(2, count(captured.only(SCHEMA_NAME), GROUP_BY));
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
    assertEquals(3, count(captured.only(SCHEMA_NAME), GROUP_BY));
  }

  @Test
  void groupByFollowsADeclaredIndex_andOtherwiseTheSelectionOrder() {
    SelectColumn[] eventFirst = {
      s(COUNT), s("records", s(COUNT), s(EVENT, s(ID)), s(INSTRUMENT, s(ID)))
    };
    CapturedSql plain = new CapturedSql();
    plain.run(cube(INDEXED_SCHEMA_NAME, eventFirst));
    String plainGroup = firstGroupBy(plain.only(INDEXED_SCHEMA_NAME));
    assertTrue(plainGroup.indexOf(EVENT) < plainGroup.indexOf(INSTRUMENT), plainGroup);

    database.getSchema(INDEXED_SCHEMA_NAME).migrate(cubeIndexes("instrument,event,patient"));
    CapturedSql indexed = new CapturedSql();
    String json = indexed.run(cube(INDEXED_SCHEMA_NAME, eventFirst));
    String indexedGroup = firstGroupBy(indexed.only(INDEXED_SCHEMA_NAME));
    assertTrue(indexedGroup.indexOf(INSTRUMENT) < indexedGroup.indexOf(EVENT), indexedGroup);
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
    Map<String, Long> result = new java.util.TreeMap<>();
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
  void cubeThatTimesOut_namesListStepsIndexEntryAndWaysOut() {
    MolgenisException exception =
        assertThrows(
            MolgenisException.class,
            () ->
                database.tx(
                    tx -> {
                      Query query =
                          cube(tx.getSchema(SLOW_SCHEMA_NAME), recordsPerInstrumentAndEvent());
                      ((SqlDatabase) tx).getJooq().execute("SET LOCAL statement_timeout = '1ms'");
                      query.retrieveJSON();
                    }));
    assertEquals(
        "Transaction failed: Cube on Patients did not finish within 10 seconds. List steps in"
            + " the query: Patients.records. A cubeIndexes entry would serve it: table Records:"
            + " instrument,event,patient. Add a filter to the cube, or split it per group: run"
            + " one cube per value of a dimension.",
        exception.getMessage());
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

  private static String firstGroupBy(String sql) {
    String lower = sql.toLowerCase();
    int start = lower.indexOf(GROUP_BY);
    return lower.substring(start, lower.indexOf(')', start));
  }

  private static Map<String, String> cubeIndexColumns(String schemaName) {
    Map<String, String> result = new java.util.TreeMap<>();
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
      Configurator.setLevel(CUBE_LOGGER, Level.DEBUG);
      LoggerContext context = LoggerContext.getContext(false);
      appender.start();
      context
          .getConfiguration()
          .getLoggerConfig(CUBE_LOGGER)
          .addAppender(appender, Level.DEBUG, null);
      context.updateLoggers();
      try {
        return query.retrieveJSON();
      } finally {
        context.getConfiguration().getLoggerConfig(CUBE_LOGGER).removeAppender("cubeSql");
        context.updateLoggers();
        appender.stop();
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
