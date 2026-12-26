package org.molgenis.emx2.io.emx2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnDisplay;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.io.readers.CsvTableReader;

class TestEmx2ColumnDisplay {

  private static final String MODEL =
      """
      tableName,tableExtends,columnName,columnType,key,refTable,display
      Shape,,,,,,
      Shape,,name,,1,,Title
      Shape,,parts,ref_array,,Shape,cards
      Square,Shape,,,,,
      Square,,side,,,,DETAIL
      Square,,corners,ref_array,,Shape,Links
      """;

  @Test
  void displayRoundTripsOnTableAndSubclass() {
    SchemaMetadata schema = Emx2.fromRowList(CsvTableReader.read(new StringReader(MODEL)));
    assertDisplay(schema);

    List<Row> exported = Emx2.toRowList(schema);
    assertTrue(Emx2.getHeaders(schema).contains("display"));
    assertEquals(
        "title",
        exported.stream()
            .filter(row -> "name".equals(row.getString("columnName")))
            .findFirst()
            .orElseThrow()
            .getString("display"));
    assertDisplay(Emx2.fromRowList(exported));
  }

  private static void assertDisplay(SchemaMetadata schema) {
    TableMetadata shape = schema.getTableMetadata("Shape");
    TableMetadata square = schema.getTableMetadata("Square");
    assertEquals(ColumnDisplay.TITLE, shape.getColumn("name").getDisplay());
    assertEquals(ColumnDisplay.CARDS, shape.getColumn("parts").getDisplay());
    assertEquals(ColumnDisplay.DETAIL, square.getColumn("side").getDisplay());
    assertEquals(ColumnDisplay.LINKS, square.getColumn("corners").getDisplay());
    assertEquals(ColumnDisplay.TITLE, square.getColumn("name").getDisplay());
    assertEquals(ColumnDisplay.CARDS, square.getColumn("parts").getDisplay());
  }

  @Test
  void displayOnATableRowIsRefusedNamingTableAndHeader() {
    String model = "tableName,columnName,columnType,display\nShape,,,cards\nShape,name,,\n";

    MolgenisException e =
        assertThrows(
            MolgenisException.class,
            () -> Emx2.fromRowList(CsvTableReader.read(new StringReader(model))));

    assertTrue(e.getMessage().contains("'Shape'"), e.getMessage());
    assertTrue(e.getMessage().contains("'display'"), e.getMessage());
  }
}
