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

class TestImportExportGroupBreaks {

  private static final String SCHEMA_NAME = TestImportExportGroupBreaks.class.getSimpleName();
  private static final String COPY_NAME = SCHEMA_NAME + "_copy";
  private static final String PATIENTS = "Patients";
  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
  }

  @Test
  void groupBreaks_surviveMolgenisCsvExportAndImport() {
    Schema source = database.dropCreateSchema(SCHEMA_NAME);
    source.create(
        table(
            PATIENTS,
            column("id").setPkey(),
            column("age").setType(INT).setGroupBreaks("18", "65"),
            column("born").setType(DATE).setGroupBreaks("5 years"),
            column("seen").setType(DATE).setGroupBreaks("2000-01-01", "2010-01-01"),
            column("weight").setType(INT)));

    List<Row> exported = Emx2.toRowList(source.getMetadata());
    assertEquals("18,65", exportedBreaks(exported, "age"));
    assertEquals("5 years", exportedBreaks(exported, "born"));
    assertNull(exportedBreaks(exported, "weight"));

    Schema copy = database.dropCreateSchema(COPY_NAME);
    copy.migrate(Emx2.fromRowList(exported));
    assertEquals("18,65", breaksOf(copy, "age"));
    assertEquals("5 years", breaksOf(copy, "born"));
    assertEquals("2000-01-01,2010-01-01", breaksOf(copy, "seen"));
    assertNull(breaksOf(copy, "weight"));
  }

  @Test
  void importWithoutGroupBreaks_orWithAnEmptyCell_clearsThem() {
    Schema schema = database.dropCreateSchema(SCHEMA_NAME + "_cleared");
    for (SchemaMetadata withoutBreaks :
        List.of(fromCsv("description", "years"), fromCsv("groupBreaks", ""))) {
      schema.migrate(fromCsv("groupBreaks", "\"18,65\""));
      assertEquals("18,65", breaksOf(schema, "age"));
      schema.migrate(withoutBreaks);
      assertNull(breaksOf(schema, "age"));
    }
  }

  private static SchemaMetadata fromCsv(String property, String value) {
    String csv =
        "tableName,columnName,columnType,key,%s%nPatients,id,,1,%nPatients,age,int,,%s%n"
            .formatted(property, value);
    List<Row> rows = new ArrayList<>();
    CsvTableReader.read(new StringReader(csv)).forEach(rows::add);
    return Emx2.fromRowList(rows);
  }

  private static String exportedBreaks(List<Row> rows, String column) {
    return rows.stream()
        .filter(row -> column.equals(row.getString("columnName")))
        .findFirst()
        .orElseThrow()
        .getString("groupBreaks");
  }

  private static String breaksOf(Schema schema, String column) {
    String[] breaks = schema.getTable(PATIENTS).getMetadata().getColumn(column).getGroupBreaks();
    return breaks == null ? null : String.join(",", breaks);
  }
}
