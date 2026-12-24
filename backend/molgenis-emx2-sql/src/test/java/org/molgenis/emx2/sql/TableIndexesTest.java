package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;

class TableIndexesTest {

  private static final String SCHEMA_NAME = TableIndexesTest.class.getSimpleName();
  private static final String LONG_TABLE = "Instrument records";
  private static final String LONG_COLUMN = "collection event";
  private static final String PATIENTS = "Patients";
  private static final String RECORDS = "Records";
  private static final String INSTRUMENT = "instrument";
  private static final String EVENT = "event";
  private static final String PATIENT = "patient";
  private static final String ID = "id";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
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

  @Test
  void indexes_createAndReplaceTheirIndexesOnSchemaSave() {
    String schemaName = SCHEMA_NAME + "_saved";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema.create(
        table(
            LONG_TABLE,
            column(PATIENT).setType(REF).setRefTable(PATIENTS).setPkey(),
            column(INSTRUMENT).setType(REF).setRefTable("Instruments").setPkey(),
            column(LONG_COLUMN).setType(REF).setRefTable("Events").setPkey()));
    assertEquals(Map.of(), indexColumns(schemaName));

    schema.migrate(indexes(RECORDS, "instrument,patient; event,instrument,patient"));
    schema.migrate(
        indexes(
            LONG_TABLE,
            "collection event,instrument,patient; instrument,collection event,patient"));
    assertEquals(
        Map.of(
            "Records_1_INDEX", "instrument,patient",
            "Records_2_INDEX", "event,instrument,patient",
            "Instrument records_1_INDEX", "collection event,instrument,patient",
            "Instrument records_2_INDEX", "instrument,collection event,patient"),
        indexColumns(schemaName));

    schema.migrate(indexes(RECORDS, "event,patient"));
    schema.migrate(indexes(LONG_TABLE, "instrument,collection event,patient"));
    assertEquals(
        Map.of(
            "Records_1_INDEX", "event,patient",
            "Instrument records_2_INDEX", "instrument,collection event,patient"),
        indexColumns(schemaName));

    schema.migrate(indexes(RECORDS, ""));
    schema.migrate(indexes(LONG_TABLE, ""));
    assertEquals(Map.of(), indexColumns(schemaName));
  }

  @Test
  void indexes_rebuildOnlyTheEntriesThatChanged() {
    String schemaName = SCHEMA_NAME + "_kept";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema.migrate(indexes("instrument,patient; event,instrument,patient"));
    Map<String, Long> before = indexIdentities(schemaName);
    assertEquals(2, before.size());

    schema.migrate(indexes("instrument,patient; event,patient"));
    Map<String, Long> changed = indexIdentities(schemaName);
    assertEquals(
        before.get("instrument,patient"), changed.get("instrument,patient"), "unchanged entry");
    assertEquals(2, changed.size());
    assertTrue(changed.containsKey("event,patient"));

    schema.migrate(indexes("instrument,patient; event,patient"));
    assertEquals(changed, indexIdentities(schemaName));
    schema.migrate(indexes("event,patient; instrument,patient"));
    assertEquals(changed, indexIdentities(schemaName));
  }

  @Test
  void schemaSaveWithoutIndexes_removesThem() {
    String schemaName = SCHEMA_NAME + "_left_out";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema.migrate(indexes("instrument,patient"));
    assertEquals(Map.of("Records_1_INDEX", "instrument,patient"), indexColumns(schemaName));

    SchemaMetadata withoutIndexes = new SchemaMetadata();
    withoutIndexes.create(table(RECORDS, column("note")));
    schema.migrate(withoutIndexes);

    database.clearCache();
    TableMetadata records = database.getSchema(schemaName).getTable(RECORDS).getMetadata();
    assertNotNull(records.getColumn("note"));
    assertNull(records.getIndexes());
    assertEquals(Map.of(), indexColumns(schemaName));
  }

  @Test
  void aRefArrayColumnWithANameThatEndsInIndex_keepsItsIndex() {
    String schemaName = SCHEMA_NAME + "_name";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema
        .getTable(RECORDS)
        .getMetadata()
        .add(column("EVENTS_INDEX").setType(REF_ARRAY).setRefTable("Events"));
    Map<String, String> ofTheColumn = Map.of("Records/EVENTS_INDEX", "EVENTS_INDEX");
    assertEquals(ofTheColumn, indexColumns(schemaName));

    schema.migrate(indexes("instrument,patient"));
    schema.migrate(indexes(""));
    assertEquals(ofTheColumn, indexColumns(schemaName));
  }

  @Test
  void anInheritedColumn_isRefusedInTheIndexesOfTheSubclass() {
    String schemaName = SCHEMA_NAME + "_subclass";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema.create(
        table(LONG_TABLE, column(ID).setPkey(), column("note")),
        table("Notes", column("text")).setInheritName(LONG_TABLE));
    SchemaMetadata inherited = new SchemaMetadata();
    inherited.create(table("Notes").setInheritName(LONG_TABLE).setIndexes("text,note"));
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> schema.migrate(inherited));
    assertTrue(
        exception.getMessage().contains("'note' is not a column stored in this table"),
        exception.getMessage());
  }

  @Test
  void renamedAndDroppedColumns_followTheirIndexes() {
    String schemaName = SCHEMA_NAME + "_columns";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    schema
        .getTable(RECORDS)
        .getMetadata()
        .add(column("kind").setType(ENUM).setAllowedValues("x", "y"));
    schema.getTable(RECORDS).update(row(PATIENT, "P1", INSTRUMENT, "i1", EVENT, "e1", "kind", "x"));
    schema.migrate(indexes("kind,patient; instrument,patient"));

    schema
        .getTable(RECORDS)
        .getMetadata()
        .alterColumn("kind", column("type").setType(ENUM).setAllowedValues("x", "y"));
    assertEquals("type,patient; instrument,patient", indexesOf(schemaName));
    assertEquals(
        Map.of("Records_1_INDEX", "type,patient", "Records_2_INDEX", "instrument,patient"),
        indexColumns(schemaName));

    schema.getTable(RECORDS).getMetadata().dropColumn("type");
    assertEquals("instrument,patient", indexesOf(schemaName));
    assertEquals(Map.of("Records_2_INDEX", "instrument,patient"), indexColumns(schemaName));
  }

  @Test
  void indexesNamingAnUnknownColumn_failTheSchemaSave() {
    String schemaName = SCHEMA_NAME + "_invalid";
    createFixture(schemaName);
    Schema schema = database.getSchema(schemaName);
    SchemaMetadata invalid = indexes("nothing,patient");
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> schema.migrate(invalid));
    assertTrue(exception.getMessage().contains("'nothing' is not a column"));
    assertEquals(Map.of(), indexColumns(schemaName));
  }

  private static String indexesOf(String schemaName) {
    return String.join(
        "; ", database.getSchema(schemaName).getTable(RECORDS).getMetadata().getIndexes());
  }

  private static Map<String, Long> indexIdentities(String schemaName) {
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
                + "where n.nspname = ? and c.relname like '%\\_INDEX' group by i.indexrelid",
            schemaName)
        .forEach(
            record ->
                result.put(
                    record.get("columns", String.class), record.get("identity", Long.class)));
    return result;
  }

  private static Map<String, String> indexColumns(String schemaName) {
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
                + "where n.nspname = ? and c.relname like '%\\_INDEX' group by c.relname",
            schemaName)
        .forEach(
            record ->
                result.put(record.get("name", String.class), record.get("columns", String.class)));
    return result;
  }

  private static SchemaMetadata indexes(String indexes) {
    return indexes(RECORDS, indexes);
  }

  private static SchemaMetadata indexes(String tableName, String indexes) {
    SchemaMetadata metadata = new SchemaMetadata();
    metadata.create(table(tableName).setIndexes(indexes.split(";")));
    return metadata;
  }
}
