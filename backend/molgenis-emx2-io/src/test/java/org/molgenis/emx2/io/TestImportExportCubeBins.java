package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.io.emx2.Emx2;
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
