package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class InheritanceDemoTest {

  private static final String SCHEMA_NAME = InheritanceDemoTest.class.getSimpleName();

  private static Schema schema;

  @BeforeAll
  static void setUp() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME);
    DataModels.getImportTask(database, SCHEMA_NAME, "", "INHERITANCE_DEMO", true).run();
    schema = database.getSchema(SCHEMA_NAME);
  }

  @Test
  void clinicalResearchSubjectExtendsBothParents() {
    assertEquals(
        List.of("ClinicalSubject", "ResearchSubject"),
        schema.getTable("ClinicalResearchSubject").getMetadata().getInheritNames());
  }

  @Test
  void demoRowsAreVisibleInEveryParent() {
    assertEquals(List.of("SUBJ007", "SUBJ008"), subjectIds("ClinicalResearchSubject"));
    assertEquals(
        List.of("SUBJ003", "SUBJ004", "SUBJ007", "SUBJ008"), subjectIds("ClinicalSubject"));
    assertEquals(
        List.of("SUBJ005", "SUBJ006", "SUBJ007", "SUBJ008"), subjectIds("ResearchSubject"));
    assertEquals(8, subjectIds("Subject").size());
  }

  private static List<String> subjectIds(String tableName) {
    return schema.getTable(tableName).retrieveRows().stream()
        .map((Row row) -> row.getString("subjectId"))
        .sorted()
        .toList();
  }
}
