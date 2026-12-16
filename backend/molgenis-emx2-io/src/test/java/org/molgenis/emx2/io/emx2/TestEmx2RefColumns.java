package org.molgenis.emx2.io.emx2;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.io.readers.CsvTableReader;

class TestEmx2RefColumns {

  private static final String MODEL =
      """
      tableName,columnName,columnType,key,refTable,refColumns
      Patient,,,,,
      Patient,id,string,1,,
      Patient,name,string,,,
      Patient,birthDate,date,,,
      Doctor,,,,,
      Doctor,id,string,1,,
      Doctor,patient,ref,,Patient,"name,birthDate"
      """;

  @Test
  void refColumnsAreReadAndWrittenBack() {
    SchemaMetadata schema = Emx2.fromRowList(CsvTableReader.read(new StringReader(MODEL)));

    assertArrayEquals(
        new String[] {"name", "birthDate"},
        schema.getTableMetadata("Doctor").getColumn("patient").getRefColumns());
    assertTrue(Emx2.getHeaders(schema).contains("refColumns"));

    SchemaMetadata roundTripped = Emx2.fromRowList(Emx2.toRowList(schema));
    assertArrayEquals(
        new String[] {"name", "birthDate"},
        roundTripped.getTableMetadata("Doctor").getColumn("patient").getRefColumns());
  }
}
