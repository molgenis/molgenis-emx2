package org.molgenis.emx2.io.emx2;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.StringReader;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.io.readers.CsvTableReader;

class TestEmx2ColumnPosition {

  private static final String WITH_POSITION =
      """
      tableName,columnName,columnType,key,position
      Sample,,,,
      Sample,late,string,,10000
      Sample,id,string,1,
      Sample,name,string,,
      """;

  private static final String WITHOUT_POSITION =
      """
      tableName,columnName,columnType,key
      Sample,,,
      Sample,late,string,
      Sample,id,string,1
      Sample,name,string,
      """;

  private static TableMetadata read(String model) {
    SchemaMetadata schema = Emx2.fromRowList(CsvTableReader.read(new StringReader(model)));
    return schema.getTableMetadata("Sample");
  }

  @Test
  void positionCellIsKeptAndEmptyCellsFollowRowIndex() {
    TableMetadata sample = read(WITH_POSITION);

    assertEquals(10000, sample.getColumn("late").getPosition());
    assertEquals(1, sample.getColumn("id").getPosition());
    assertEquals(2, sample.getColumn("name").getPosition());
  }

  @Test
  void withoutPositionColumnRowIndexIsPosition() {
    TableMetadata sample = read(WITHOUT_POSITION);

    assertEquals(0, sample.getColumn("late").getPosition());
    assertEquals(1, sample.getColumn("id").getPosition());
    assertEquals(2, sample.getColumn("name").getPosition());
  }
}
