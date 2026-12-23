package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.TableMetadata.table;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.io.emx2.Emx2;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestImportExportCubeBins {

  private static final String SCHEMA_NAME = TestImportExportCubeBins.class.getSimpleName();
  private static final String COPY_NAME = SCHEMA_NAME + "_copy";
  private static final String PATIENTS = "Patients";
  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
  }

  @Test
  void cubeBins_surviveMolgenisCsvExportAndImport() {
    Schema source = database.dropCreateSchema(SCHEMA_NAME);
    source.create(
        table(
            PATIENTS,
            column("id").setPkey(),
            column("age").setType(INT).setCubeBins("18,65"),
            column("born").setType(DATE).setCubeBins("5 years"),
            column("seen").setType(DATE).setCubeBins("2000-01-01,2010-01-01"),
            column("weight").setType(INT)));

    List<Row> exported = Emx2.toRowList(source.getMetadata());
    assertEquals("18,65", exportedBins(exported, "age"));
    assertEquals("5 years", exportedBins(exported, "born"));
    assertNull(exportedBins(exported, "weight"));

    Schema copy = database.dropCreateSchema(COPY_NAME);
    copy.migrate(Emx2.fromRowList(exported));
    assertEquals("18,65", binsOf(copy, "age"));
    assertEquals("5 years", binsOf(copy, "born"));
    assertEquals("2000-01-01,2010-01-01", binsOf(copy, "seen"));
    assertNull(binsOf(copy, "weight"));
  }

  @Test
  void importWithoutCubeBins_keepsThem_andAnEmptyCellClearsThem() {
    Schema schema = database.dropCreateSchema(SCHEMA_NAME + "_keep");
    schema.migrate(fromCsv("cubeBins", "\"18,65\""));
    assertEquals("18,65", binsOf(schema, "age"));
    schema.migrate(fromCsv("description", "years"));
    assertEquals("18,65", binsOf(schema, "age"));
    schema.migrate(fromCsv("cubeBins", ""));
    assertNull(binsOf(schema, "age"));
  }

  private static SchemaMetadata fromCsv(String property, String value) {
    String csv =
        "tableName,columnName,columnType,key,%s%nPatients,id,,1,%nPatients,age,int,,%s%n"
            .formatted(property, value);
    List<Row> rows = new ArrayList<>();
    CsvTableReader.read(new StringReader(csv)).forEach(rows::add);
    return Emx2.fromRowList(rows);
  }

  private static String exportedBins(List<Row> rows, String column) {
    return rows.stream()
        .filter(row -> column.equals(row.getString("columnName")))
        .findFirst()
        .orElseThrow()
        .getString("cubeBins");
  }

  private static String binsOf(Schema schema, String column) {
    return schema.getTable(PATIENTS).getMetadata().getColumn(column).getCubeBins();
  }
}
