package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvFilesDirectory;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvInMemory;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvInZipFile;
import org.molgenis.emx2.io.tablestore.TableStoreForXlsxFile;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestCaseInsensitiveImport {

  private static final String SCHEMA_NAME = TestCaseInsensitiveImport.class.getSimpleName();
  private static final String PARENT = "parent";
  private static final String CHILD = "child";
  private static final String NOTE = "note";
  private static final String MEASUREMENT = "measurement";
  private static final String MEASURE_FILE = "MEASURE MENT";
  private static Schema schema;

  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        TableMetadata.table(PARENT, Column.column("id", ColumnType.STRING).setPkey()),
        TableMetadata.table(
            CHILD,
            Column.column("id", ColumnType.STRING).setPkey(),
            Column.column(PARENT, ColumnType.REF).setRefTable(PARENT),
            Column.column(NOTE, ColumnType.STRING)));
    schema.getTable(PARENT).save(List.of(Row.row("id", "p1")));
    schema.create(
        TableMetadata.table(
            MEASUREMENT,
            Column.column("id", ColumnType.STRING).setPkey(),
            Column.column("value", ColumnType.STRING)));
  }

  @Test
  void csvWithUppercaseHeaders_landsEveryValueInItsColumn() {
    TableStoreForCsvInMemory store = new TableStoreForCsvInMemory();
    store.setCsvString(CHILD, "ID,PARENT,NOTE\nc1,p1,first\nc2,p1,second\n");

    new ImportTableTask(store, schema.getTable(CHILD), false).run();

    Map<String, Row> rows = rowsById();
    assertEquals("p1", rows.get("c1").getString(PARENT));
    assertEquals("first", rows.get("c1").getString(NOTE));
    assertEquals("p1", rows.get("c2").getString(PARENT));
    assertEquals("second", rows.get("c2").getString(NOTE));
  }

  @Test
  void xlsxWithUppercaseHeadersAndEmptyFirstCell_landsEveryValueInItsColumn() throws IOException {
    Path xlsx = Files.createTempDirectory(SCHEMA_NAME).resolve("upper.xlsx");
    TableStoreForXlsxFile store = new TableStoreForXlsxFile(xlsx);
    store.writeTable(
        CHILD,
        List.of("ID", "PARENT", "NOTE"),
        List.of(
            Row.row("ID", "x1", "PARENT", "p1"),
            Row.row("ID", "x2", "PARENT", "p1", "NOTE", "second")));

    new ImportTableTask(new TableStoreForXlsxFile(xlsx), schema.getTable(CHILD), false).run();

    Map<String, Row> rows = rowsById();
    assertEquals("p1", rows.get("x1").getString(PARENT));
    assertNull(rows.get("x1").getString(NOTE));
    assertEquals("p1", rows.get("x2").getString(PARENT));
    assertEquals("second", rows.get("x2").getString(NOTE));
  }

  @Test
  void twoHeadersFoldingToOneColumn_failInStrictAndLenientMode() {
    Table table =
        schema.create(
            TableMetadata.table(
                "twoheaders",
                Column.column("id", ColumnType.STRING).setPkey(),
                Column.column("age", ColumnType.INT)));
    for (boolean strict : List.of(true, false)) {
      TableStoreForCsvInMemory store = new TableStoreForCsvInMemory();
      store.setCsvString("twoheaders", "id,AGE,Age\n1,5,6\n");
      MolgenisException e =
          assertThrows(MolgenisException.class, new ImportTableTask(store, table, strict)::run);
      assertTrue(e.getMessage().contains("'AGE'"), e.getMessage());
      assertTrue(e.getMessage().contains("'Age'"), e.getMessage());
      assertTrue(e.getMessage().contains("'age'"), e.getMessage());
    }
  }

  @Test
  void oneHeaderFoldingToTwoAcceptedNames_failsNamingBoth() {
    Table table =
        schema.create(
            TableMetadata.table(
                "twonames",
                Column.column("id", ColumnType.STRING).setPkey(),
                Column.column("scan", ColumnType.FILE),
                Column.column("Scan_filename", ColumnType.STRING)));
    TableStoreForCsvInMemory store = new TableStoreForCsvInMemory();
    store.setCsvString("twonames", "id,SCAN_FILENAME\n1,x\n");

    MolgenisException e =
        assertThrows(MolgenisException.class, new ImportTableTask(store, table, false)::run);

    assertTrue(e.getMessage().contains("'SCAN_FILENAME'"), e.getMessage());
    assertTrue(e.getMessage().contains("scan_filename"), e.getMessage());
    assertTrue(e.getMessage().contains("Scan_filename"), e.getMessage());
  }

  @Test
  void headerWithExactMatch_winsAndCaseVariantStaysUnknown() {
    Table table =
        schema.create(
            TableMetadata.table(
                "exactwins",
                Column.column("id", ColumnType.STRING).setPkey(),
                Column.column("age", ColumnType.INT)));
    TableStoreForCsvInMemory store = new TableStoreForCsvInMemory();
    store.setCsvString("exactwins", "id,AGE,age\n1,5,6\n");

    ImportTableTask task = new ImportTableTask(store, table, false);
    task.run();

    assertEquals(6, table.retrieveRows().getFirst().getInteger("age"));
    assertTrue(
        task.getSubTasks().stream()
            .anyMatch(
                subTask ->
                    subTask.getDescription() != null
                        && subTask.getDescription().contains("unknown columns [AGE]")),
        "AGE is reported as an unknown column");
  }

  @Test
  void zipWithUppercaseSpacedFileName_importsTable() throws IOException {
    Path zip = Files.createTempDirectory(SCHEMA_NAME).resolve("upper.zip");
    new TableStoreForCsvInZipFile(zip)
        .writeTable(
            MEASURE_FILE, List.of("id", "value"), List.of(Row.row("id", "z1", "value", "v")));

    new ImportDataTask(schema, new TableStoreForCsvInZipFile(zip), false).run();

    assertEquals("v", measurementsById().get("z1").getString("value"));
  }

  @Test
  void directoryWithUppercaseSpacedFileName_importsTable() throws IOException {
    Path directory = Files.createTempDirectory(SCHEMA_NAME);
    Files.writeString(directory.resolve(MEASURE_FILE + ".csv"), "id,value\nd1,v\n");
    Files.writeString(directory.resolve("MOLGENIS.csv"), "tableName\n");
    TableStoreForCsvFilesDirectory store = new TableStoreForCsvFilesDirectory(directory);

    assertTrue(store.containsTable("molgenis"));
    new ImportDataTask(schema, store, false).run();

    assertEquals("v", measurementsById().get("d1").getString("value"));
  }

  @Test
  void directoryWithTwoFilesMatchingOneName_fails() throws IOException {
    Path directory = Files.createTempDirectory(SCHEMA_NAME);
    Files.writeString(directory.resolve("ab.csv"), "id\n1\n");
    Files.writeString(directory.resolve("A B.csv"), "id\n2\n");
    TableStoreForCsvFilesDirectory store = new TableStoreForCsvFilesDirectory(directory);

    assertThrows(MolgenisException.class, () -> store.containsTable("ab"));
    assertThrows(MolgenisException.class, () -> store.readTable("ab"));
  }

  @Test
  void xlsxWithUppercaseSpacedSheetName_importsTable() throws IOException {
    Path xlsx = Files.createTempDirectory(SCHEMA_NAME).resolve("sheet.xlsx");
    new TableStoreForXlsxFile(xlsx)
        .writeTable(
            MEASURE_FILE, List.of("id", "value"), List.of(Row.row("id", "s1", "value", "v")));

    new ImportDataTask(schema, new TableStoreForXlsxFile(xlsx), false).run();

    assertEquals("v", measurementsById().get("s1").getString("value"));
  }

  private static Map<String, Row> measurementsById() {
    return schema.getTable(MEASUREMENT).retrieveRows().stream()
        .collect(Collectors.toMap(r -> r.getString("id"), r -> r));
  }

  private static Map<String, Row> rowsById() {
    return schema.getTable(CHILD).retrieveRows().stream()
        .collect(Collectors.toMap(r -> r.getString("id"), r -> r));
  }
}
