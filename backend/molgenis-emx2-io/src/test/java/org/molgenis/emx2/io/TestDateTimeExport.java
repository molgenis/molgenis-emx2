package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.*;
import org.molgenis.emx2.io.tablestore.TableStore;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvInMemory;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvInZipFile;
import org.molgenis.emx2.io.tablestore.TableStoreForXlsxFile;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestDateTimeExport {

  private static final String SCHEMA_NAME = TestDateTimeExport.class.getSimpleName();
  private static final String TABLE = "events";
  private static final LocalDateTime MIDNIGHT = LocalDateTime.of(2013, 5, 17, 0, 0);
  private static final LocalDateTime SECONDS = LocalDateTime.of(2013, 5, 17, 10, 30, 15);
  private static final LocalDateTime FRACTION =
      LocalDateTime.of(2013, 5, 17, 10, 30, 15, 123_000_000);
  private static Database database;
  private static Table table;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    table = createTable(database.dropCreateSchema(SCHEMA_NAME));
    table.save(
        Row.row("id", "midnight", "at", MIDNIGHT, "ats", new LocalDateTime[] {MIDNIGHT, SECONDS}),
        Row.row("id", "seconds", "at", SECONDS),
        Row.row("id", "fraction", "at", FRACTION),
        Row.row("id", "empty"));
  }

  private static Table createTable(Schema schema) {
    schema.create(
        TableMetadata.table(
            TABLE,
            Column.column("id").setPkey(),
            Column.column("at", ColumnType.DATETIME),
            Column.column("ats", ColumnType.DATETIME_ARRAY)));
    return schema.getTable(TABLE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"csv", "zip", "xlsx"})
  void download_writesSecondsAlways_andUploadRestoresValues(String format) throws IOException {
    Path file = Files.createTempDirectory(SCHEMA_NAME).resolve("download." + format);
    Map<String, BiConsumer<Path, Table>> writers =
        Map.of(
            "csv", (p, t) -> MolgenisIO.toCsvFile(p, t, false),
            "zip", (p, t) -> MolgenisIO.toZipFile(p, t, false),
            "xlsx", (p, t) -> MolgenisIO.toExcelFile(p, t, false));
    Map<String, Function<Path, TableStore>> readers =
        Map.of(
            "csv", TestDateTimeExport::csvUpload,
            "zip", TableStoreForCsvInZipFile::new,
            "xlsx", TableStoreForXlsxFile::new);
    writers.get(format).accept(file, table);

    Map<String, Row> cells = byId(readers.get(format).apply(file).readTable(TABLE));
    assertEquals("2013-05-17T00:00:00", cells.get("midnight").getString("at"));
    assertEquals("2013-05-17T00:00:00,2013-05-17T10:30:15", cells.get("midnight").getString("ats"));
    assertEquals("2013-05-17T10:30:15", cells.get("seconds").getString("at"));
    assertEquals("2013-05-17T10:30:15.123", cells.get("fraction").getString("at"));
    assertNull(cells.get("empty").getString("at"));
    assertNull(cells.get("empty").getString("ats"));

    Table fresh = createTable(database.dropCreateSchema(SCHEMA_NAME + format));
    new ImportTableTask(readers.get(format).apply(file), fresh, false).run();
    Map<String, Row> stored = byId(fresh.retrieveRows());
    assertEquals(MIDNIGHT, stored.get("midnight").getDateTime("at"));
    assertArrayEquals(
        new LocalDateTime[] {MIDNIGHT, SECONDS}, stored.get("midnight").getDateTimeArray("ats"));
    assertEquals(SECONDS, stored.get("seconds").getDateTime("at"));
    assertEquals(FRACTION, stored.get("fraction").getDateTime("at"));
    assertNull(stored.get("empty").getDateTime("at"));
    assertNull(stored.get("empty").getDateTimeArray("ats"));
  }

  private static TableStore csvUpload(Path file) {
    TableStoreForCsvInMemory store = new TableStoreForCsvInMemory();
    try {
      store.setCsvString(TABLE, Files.readString(file));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return store;
  }

  private static Map<String, Row> byId(Iterable<Row> rows) {
    Map<String, Row> result = new HashMap<>();
    rows.forEach(r -> result.put(r.getString("id"), r));
    return result;
  }
}
