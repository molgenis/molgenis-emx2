package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.*;
import org.molgenis.emx2.io.emx2.DownloadColumns;
import org.molgenis.emx2.io.emx2.Emx2;
import org.molgenis.emx2.io.tablestore.TableStore;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvFilesDirectory;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvInZipFile;
import org.molgenis.emx2.io.tablestore.TableStoreForXlsxFile;
import org.molgenis.emx2.sql.TestDatabaseFactory;

/**
 * Sample has subclasses Biopsy and Tumor, TumorBiopsy extends both. Modules: Blood, Dna (extends
 * Blood) and Tissue, selected in column 'kind'.
 */
class TestModuleImportExport {
  private static final String SCHEMA_NAME = TestModuleImportExport.class.getSimpleName();
  private static final String TARGET_NAME = SCHEMA_NAME + "_target";
  private static final String SAMPLE = "Sample";
  private static final String BIOPSY = "Biopsy";
  private static final String TUMOR = "Tumor";
  private static final String TUMOR_BIOPSY = "TumorBiopsy";
  private static final String BLOOD = "Blood";
  private static final String DNA = "Dna";
  private static final String TISSUE = "Tissue";
  private static final String LAB = "Zlab";
  private static final List<String> MODULES = List.of(BLOOD, DNA, TISSUE);
  private static final byte[] CONTENT = "report".getBytes(StandardCharsets.UTF_8);

  private static Database database;
  private static Schema schema;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    SchemaMetadata model = new SchemaMetadata();
    model.create(
        table(LAB, column("name").setPkey()),
        table(
            SAMPLE,
            column("id").setPkey(),
            column("name"),
            column("kind", MODULE_ARRAY).setAllowedValues(BLOOD, DNA, TISSUE)),
        table(BIOPSY, column("depth", INT)).setInheritNames(SAMPLE),
        table(TUMOR, column("grade", INT)).setInheritNames(SAMPLE),
        table(TUMOR_BIOPSY, column("margin")).setInheritNames(BIOPSY, TUMOR),
        module(
            BLOOD,
            SAMPLE,
            column("volume", INT),
            column("lab").setType(REF).setRefTable(LAB),
            column("report", FILE)),
        module(DNA, BLOOD, column("purity", INT)),
        module(TISSUE, SAMPLE, column("organ")));
    schema.migrate(model);
    schema.getTable(LAB).insert(row("name", "north"));
    Row withFile = row("id", "s1", "kind", "Dna,Tissue", "volume", 5, "purity", 9, "organ", "skin");
    withFile.set("lab", "north");
    withFile.setBinary("report", new BinaryFileWrapper("text/plain", "report.txt", CONTENT));
    schema.getTable(SAMPLE).insert(withFile, row("id", "s2", "name", "plain"));
    schema
        .getTable(BIOPSY)
        .insert(row("id", "b1", "kind", BLOOD, "volume", 7, "lab", "north", "depth", 2));
    schema
        .getTable(TUMOR_BIOPSY)
        .insert(row("id", "tb1", "kind", TISSUE, "organ", "liver", "depth", 3, "grade", 4));
  }

  private static TableMetadata module(String name, String parent, Column... columns) {
    TableMetadata result = table(name, columns).setTableType(TableType.MODULE);
    result.setInheritNames(parent);
    return result;
  }

  private static List<String> metadataOf(Schema source) {
    return Emx2.toRowList(source.getMetadata()).stream()
        .map(TestModuleImportExport::describe)
        .sorted()
        .toList();
  }

  private static String describe(Row metadataRow) {
    return metadataRow.getColumnNames().stream()
        .sorted()
        .map(name -> name + "=" + Arrays.toString(metadataRow.getStringArray(name)))
        .filter(value -> !value.endsWith("=[]") && !value.endsWith("=null"))
        .toList()
        .toString();
  }

  private static List<String> rowsOf(Schema source, String tableName) {
    List<String> result = new ArrayList<>();
    for (Row r : source.getTable(tableName).retrieveRows()) {
      Stream<String> columns =
          r.getColumnNames().stream()
              .filter(name -> !name.startsWith("mg_") && !name.startsWith("report"));
      result.add(columns.sorted().map(name -> name + "=" + r.getString(name)).toList().toString());
    }
    return result.stream().sorted().toList();
  }

  private static byte[] reportOf(Schema source) {
    return source.getTable(BLOOD).retrieveRows(Query.Option.INCLUDE_FILE_CONTENTS).stream()
        .filter(r -> "s1".equals(r.getString("id")))
        .findFirst()
        .orElseThrow()
        .getBinary("report_contents");
  }

  private static TableStore store(String format, Path path) {
    return switch (format) {
      case "zip" -> new TableStoreForCsvInZipFile(path);
      case "excel" -> new TableStoreForXlsxFile(path);
      default -> new TableStoreForCsvFilesDirectory(path);
    };
  }

  private static Path export(String format, Path tmp) {
    switch (format) {
      case "zip" -> {
        Path zip = tmp.resolve("export.zip");
        MolgenisIO.toZipFile(zip, schema, false);
        return zip;
      }
      case "excel" -> {
        Path excel = tmp.resolve("export.xlsx");
        MolgenisIO.toExcelFile(excel, schema, false);
        return excel;
      }
      default -> {
        MolgenisIO.toDirectory(tmp, schema, false);
        return tmp;
      }
    }
  }

  private static void importInto(String format, Path exported, Schema target) {
    switch (format) {
      case "zip" -> MolgenisIO.fromZipFile(exported, target, true);
      case "excel" -> MolgenisIO.importFromExcelFile(exported, target, true);
      default -> MolgenisIO.fromDirectory(exported, target, true);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"zip", "directory", "excel"})
  void exportAndImportKeepMetadataRowsAndModuleValues(String format, @TempDir Path tmp) {
    Path exported = export(format, tmp);

    TableStore store = store(format, exported);
    assertTrue(store.containsTable(SAMPLE));
    MODULES.forEach(module -> assertFalse(store.containsTable(module), module));

    Schema target = database.dropCreateSchema(TARGET_NAME);
    importInto(format, exported, target);

    assertEquals(metadataOf(schema), metadataOf(target));
    for (String tableName : schema.getTableNames()) {
      assertEquals(rowsOf(schema, tableName), rowsOf(target, tableName), tableName);
    }
    if (!"excel".equals(format)) {
      assertArrayEquals(CONTENT, reportOf(target));
    }
  }

  @Test
  void eachRowIsWrittenOnceWithTheColumnsOfItsModules(@TempDir Path tmp) {
    TableStore store = store("directory", export("directory", tmp));

    List<String> ids = new ArrayList<>();
    for (String tableName : List.of(SAMPLE, BIOPSY, TUMOR, TUMOR_BIOPSY)) {
      store.readTable(tableName).forEach(r -> ids.add(r.getString("id")));
    }

    assertEquals(List.of("b1", "s1", "s2", "tb1"), ids.stream().sorted().toList());
    Row biopsy = store.readTable(BIOPSY).iterator().next();
    assertEquals("7", biopsy.getString("volume"));
    assertEquals("north", biopsy.getString("lab"));
  }

  @Test
  void downloadOfOneTableIncludesModuleColumns(@TempDir Path tmp) throws IOException {
    Path csv = tmp.resolve("Biopsy.csv");

    MolgenisIO.toCsvFile(csv, schema.getTable(BIOPSY), false);

    String content = Files.readString(csv);
    assertTrue(content.lines().findFirst().orElseThrow().contains("volume"), content);
    assertTrue(content.contains("north"), content);
    assertEquals(
        List.of("id", "purity"),
        DownloadColumns.resolve(
            schema.getTable(SAMPLE).getMetadata(), List.of("id", "purity"), false));
  }

  @Test
  void downloadOfAModuleTableAloneIsRefused(@TempDir Path tmp) {
    Path csv = tmp.resolve("Blood.csv");
    Table blood = schema.getTable(BLOOD);

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> MolgenisIO.toCsvFile(csv, blood, false));

    assertTrue(refused.getMessage().contains(SAMPLE), refused.getMessage());
    TableMetadata metadata = blood.getMetadata();
    assertThrows(
        MolgenisException.class, () -> DownloadColumns.resolve(metadata, List.of(), false));
  }

  @Test
  void importOfAFileOfAModuleTellsWhereTheColumnsBelong(@TempDir Path tmp) throws IOException {
    Files.writeString(tmp.resolve(BLOOD + ".csv"), "id,volume\ns2,1\n");

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> MolgenisIO.fromDirectory(tmp, schema, true));

    assertTrue(
        refused.getMessage().contains("put its columns in the file of " + SAMPLE),
        refused.getMessage());
  }

  @Test
  void importCannotNameAModuleAsTableClass(@TempDir Path tmp) throws IOException {
    Schema target = database.dropCreateSchema(TARGET_NAME);
    SchemaMetadata model = new SchemaMetadata();
    model.create(
        table(SAMPLE, column("id").setPkey(), column("kind", MODULE_ARRAY)),
        table(BIOPSY).setInheritNames(SAMPLE),
        module(BLOOD, SAMPLE, column("volume", INT)));
    target.migrate(model);
    Files.writeString(
        tmp.resolve(SAMPLE + ".csv"), "id,mg_tableclass,volume\nx1," + BLOOD + ",5\n");

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> MolgenisIO.fromDirectory(tmp, target, true));

    assertTrue(refused.getMessage().contains("is a module"), refused.getMessage());
    assertTrue(target.getTable(SAMPLE).retrieveRows().isEmpty());
  }
}
