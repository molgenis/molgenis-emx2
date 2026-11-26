package org.molgenis.emx2.io.emx2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.ColumnDisplay;
import org.molgenis.emx2.ColumnRole;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.io.readers.CsvTableReader;

class TestEmx2ColumnRoleDisplay {

  private static final String MODEL =
      """
      tableName,tableExtends,columnName,columnType,key,refTable,role,display
      Shape,,,,,,,
      Shape,,name,,1,,Title,
      Shape,,parts,ref_array,,Shape,,cards
      Square,Shape,,,,,,
      Square,,side,,,,DETAIL,
      Square,,corners,ref_array,,Shape,,Links
      """;

  @Test
  void roleAndDisplayRoundTripOnTableAndSubclass() {
    SchemaMetadata schema = Emx2.fromRowList(CsvTableReader.read(new StringReader(MODEL)));
    assertRoleAndDisplay(schema);

    List<Row> exported = Emx2.toRowList(schema);
    assertTrue(Emx2.getHeaders(schema).containsAll(List.of("role", "display")));
    assertEquals(
        "title",
        exported.stream()
            .filter(row -> "name".equals(row.getString("columnName")))
            .findFirst()
            .orElseThrow()
            .getString("role"));
    assertRoleAndDisplay(Emx2.fromRowList(exported));
  }

  private static void assertRoleAndDisplay(SchemaMetadata schema) {
    TableMetadata shape = schema.getTableMetadata("Shape");
    TableMetadata square = schema.getTableMetadata("Square");
    assertEquals(ColumnRole.TITLE, shape.getColumn("name").getRole());
    assertEquals(ColumnDisplay.CARDS, shape.getColumn("parts").getDisplay());
    assertNull(shape.getColumn("name").getDisplay());
    assertEquals(ColumnRole.DETAIL, square.getColumn("side").getRole());
    assertEquals(ColumnDisplay.LINKS, square.getColumn("corners").getDisplay());
    assertEquals(ColumnRole.TITLE, square.getColumn("name").getRole());
    assertEquals(ColumnDisplay.CARDS, square.getColumn("parts").getDisplay());
  }

  @ParameterizedTest
  @ValueSource(strings = {"role", "display"})
  void roleOrDisplayOnATableRowIsRefusedNamingTableAndHeader(String header) {
    String model = "tableName,columnName,columnType," + header + "\nShape,,,cards\nShape,name,,\n";

    MolgenisException e =
        assertThrows(
            MolgenisException.class,
            () -> Emx2.fromRowList(CsvTableReader.read(new StringReader(model))));

    assertTrue(e.getMessage().contains("'Shape'"), e.getMessage());
    assertTrue(e.getMessage().contains("'" + header + "'"), e.getMessage());
  }
}
