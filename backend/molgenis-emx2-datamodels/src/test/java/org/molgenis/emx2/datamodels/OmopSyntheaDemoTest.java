package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.IOException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.sql.TestDatabaseFactory;

@Tag("slow")
class OmopSyntheaDemoTest {

  private static final String SCHEMA = OmopSyntheaDemoTest.class.getSimpleName();
  private static final String DEMO_DIR = "../../data/_demodata/applications/omop_synthea/";

  @Test
  void demoDataHas28PersonsAndEveryTableMatchesItsCsv() throws IOException {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA);
    DataModels.Profile.OMOP_CDM_V5_4
        .getImportTask(database, SCHEMA, "omop synthea test", true)
        .run();
    Schema schema = database.getSchema(SCHEMA);

    assertEquals(28, schema.getTable("person").retrieveRows().size());
    for (String table : schema.getTableNames()) {
      File csv = new File(DEMO_DIR + table + ".csv");
      int expected = 0;
      if (csv.exists()) {
        for (Row ignored : CsvTableReader.read(csv)) {
          expected++;
        }
      }
      assertEquals(expected, schema.getTable(table).retrieveRows().size(), table);
    }
  }
}
