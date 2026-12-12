package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.TestDatabaseFactory;

@Tag("slow")
class OmopDerivedDemoTest {

  private static final String SCHEMA = OmopDerivedDemoTest.class.getSimpleName();
  static Database database;

  @BeforeAll
  static void createDemo() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA);
    DataModels.Regular.OMOP_DEMO
        .getImportTask(database, SCHEMA, "omop derived demo test", true)
        .run();
  }

  @Test
  void demoHas28PersonsWhoseVisitsHoldTheDerivedColumns() {
    Schema schema = database.getSchema(SCHEMA);

    assertEquals(28, schema.getTable("person").retrieveRows().size());
    assertEquals(1791, schema.getTable("visit_occurrence").retrieveRows().size());
    assertTrue(
        schema
            .getMetadata()
            .getSetting(Constants.SETTING_SEMANTIC_PREFIXES)
            .contains("omopField,"));
  }
}
