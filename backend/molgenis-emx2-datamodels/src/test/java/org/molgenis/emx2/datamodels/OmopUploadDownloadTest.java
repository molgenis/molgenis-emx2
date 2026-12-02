package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.io.MolgenisIO;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class OmopUploadDownloadTest {

  private static final String SCHEMA = OmopUploadDownloadTest.class.getSimpleName();
  private static final String REUPLOAD_SCHEMA = SCHEMA + "Reupload";
  private static final String DEMO_DIR = "../../data/_demodata/applications/omop_synthea/";
  private static final String MG_DRAFT = "mg_draft";
  private static final String PERSON = "person";

  private static Schema schema;
  private static Path downloadZip;
  private static Path uploadZip;

  @BeforeAll
  static void uploadThenDownload() throws IOException {
    Path dir = Files.createTempDirectory(SCHEMA);
    uploadZip = dir.resolve("upload.zip");
    try (OutputStream out = Files.newOutputStream(uploadZip);
        ZipOutputStream zip = new ZipOutputStream(out)) {
      for (File csv : demoCsvs()) {
        zip.putNextEntry(new ZipEntry(csv.getName().toUpperCase().replace(".CSV", ".csv")));
        Files.copy(csv.toPath(), zip);
        zip.closeEntry();
      }
    }
    Database database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA);
    DataModels.Profile.OMOP_CDM.getImportTask(database, SCHEMA, "omop upload test", false).run();
    schema = database.getSchema(SCHEMA);

    MolgenisIO.fromZipFile(uploadZip, schema, false);

    downloadZip = dir.resolve("download.zip");
    MolgenisIO.toZipFile(downloadZip, schema, false);
  }

  @Test
  void uploadedZipWithUppercaseFileNamesLoadsEveryTable() throws IOException {
    int tablesWithData = 0;
    for (String table : schema.getTableNames()) {
      int expected = countRows(new File(DEMO_DIR + table + ".csv"));
      tablesWithData += expected > 0 ? 1 : 0;
      assertEquals(expected, schema.getTable(table).retrieveRows().size(), table);
    }
    assertEquals(28, schema.getTable(PERSON).retrieveRows().size());
    assertFalse(tablesWithData == 0);
  }

  @Test
  void uploadingTheSameZipAgainKeepsKeyedRowCountsAndDoublesTheIdTables() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(REUPLOAD_SCHEMA);
    DataModels.Profile.OMOP_CDM
        .getImportTask(database, REUPLOAD_SCHEMA, "omop reupload test", false)
        .run();
    Schema own = database.getSchema(REUPLOAD_SCHEMA);
    MolgenisIO.fromZipFile(uploadZip, own, false);
    Map<String, Integer> before = rowCounts(own);

    MolgenisIO.fromZipFile(uploadZip, own, false);

    Map<String, Integer> expected = new LinkedHashMap<>(before);
    for (String table : own.getTableNames()) {
      if (own.getTable(table).getMetadata().getColumn(OmopCdmTransform.ID) != null) {
        expected.put(table, 2 * before.get(table));
      }
    }
    assertEquals(1, before.get("cdm_source"));
    assertEquals(expected, rowCounts(own));
  }

  @Test
  void twoDeathRowsForOnePersonRefuseTheUploadAndNameTableAndPerson() throws IOException {
    Path zipPath = Files.createTempDirectory(SCHEMA).resolve("duplicate.zip");
    List<String> lines = Files.readAllLines(Path.of(DEMO_DIR + "death.csv"));
    try (OutputStream out = Files.newOutputStream(zipPath);
        ZipOutputStream zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry("DEATH.csv"));
      String csv = String.join("\n", lines.get(0), lines.get(1), lines.get(1)) + "\n";
      zip.write(csv.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    String person = lines.get(1).split(",")[0];
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> MolgenisIO.fromZipFile(zipPath, schema, false));
    assertTrue(e.getMessage().contains("death") && e.getMessage().contains(person), e.getMessage());
  }

  private static Map<String, Integer> rowCounts(Schema target) {
    Map<String, Integer> counts = new LinkedHashMap<>();
    for (String table : target.getTableNames()) {
      counts.put(table, target.getTable(table).retrieveRows().size());
    }
    return counts;
  }

  @Test
  void downloadedFilesStartWithTheOmopFieldNamesInOrder() throws IOException {
    Map<String, List<String>> expected = expectedHeaders();
    List<String> mismatches = new ArrayList<>();
    try (ZipFile zip = new ZipFile(downloadZip.toFile())) {
      for (String table : schema.getTableNames()) {
        ZipEntry entry = zip.getEntry(table + ".csv");
        assertFalse(entry == null, "no file for " + table);
        List<String> actual = headerOf(zip, entry);
        List<String> want = new ArrayList<>(expected.get(table));
        if (actual.get(actual.size() - 1).equals(MG_DRAFT)) {
          want.add(MG_DRAFT);
        }
        if (!want.equals(actual)) {
          mismatches.add(table + " expected " + want + " but was " + actual);
        }
      }
    }
    assertEquals(List.of(), mismatches);
  }

  @Test
  void downloadedPersonRowsEqualTheSourceRows() throws IOException {
    Map<String, ColumnType> types = new LinkedHashMap<>();
    for (Row field : OmopCdmTransform.read(OmopCdmTransform.FIELD_LEVEL)) {
      if (PERSON.equalsIgnoreCase(field.getString("cdmTableName"))) {
        types.put(OmopCdmTransform.columnName(field), OmopCdmTransform.columnType(field));
      }
    }
    List<Row> source = new ArrayList<>();
    CsvTableReader.read(new File(DEMO_DIR + "person.csv")).forEach(source::add);
    List<Row> downloaded = new ArrayList<>();
    try (ZipFile zip = new ZipFile(downloadZip.toFile());
        BufferedReader reader =
            new BufferedReader(
                new InputStreamReader(
                    zip.getInputStream(zip.getEntry("person.csv")), StandardCharsets.UTF_8))) {
      CsvTableReader.read(reader).forEach(downloaded::add);
    }
    assertEquals(source.size(), downloaded.size());
    for (int i = 0; i < source.size(); i++) {
      for (Map.Entry<String, ColumnType> column : types.entrySet()) {
        assertEquals(
            parse(source.get(i).getString(column.getKey()), column.getValue()),
            parse(downloaded.get(i).getString(column.getKey()), column.getValue()),
            "person row " + i + " column " + column.getKey());
      }
    }
  }

  private static Object parse(String value, ColumnType type) {
    if (value == null || value.isEmpty()) {
      return null;
    }
    return switch (type) {
      case INT -> Integer.parseInt(value);
      case DECIMAL -> Double.parseDouble(value);
      case DATE -> LocalDate.parse(value);
      case DATETIME -> LocalDateTime.parse(value.replace(' ', 'T'));
      default -> value;
    };
  }

  private static Map<String, List<String>> expectedHeaders() throws IOException {
    Map<String, List<String>> headers = new LinkedHashMap<>();
    for (Row field : OmopCdmTransform.read(OmopCdmTransform.FIELD_LEVEL)) {
      headers
          .computeIfAbsent(field.getString("cdmTableName").toLowerCase(), k -> new ArrayList<>())
          .add(OmopCdmTransform.columnName(field));
    }
    for (Map.Entry<String, List<String>> table : headers.entrySet()) {
      if (schema.getTable(table.getKey()).getMetadata().getColumn(OmopCdmTransform.ID) != null) {
        table.getValue().add(0, OmopCdmTransform.ID);
      }
    }
    return headers;
  }

  private static List<String> headerOf(ZipFile zip, ZipEntry entry) throws IOException {
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
      String line = reader.readLine();
      if (line == null) {
        throw new MolgenisException("empty file " + entry.getName());
      }
      return List.of(line.split(",", -1));
    }
  }

  private static File[] demoCsvs() {
    File[] files = new File(DEMO_DIR).listFiles((d, name) -> name.endsWith(".csv"));
    if (files == null) {
      throw new MolgenisException("demo directory missing: " + DEMO_DIR);
    }
    return files;
  }

  private static int countRows(File csv) throws IOException {
    int count = 0;
    if (csv.exists()) {
      for (var ignored : CsvTableReader.read(csv)) {
        count++;
      }
    }
    return count;
  }
}
