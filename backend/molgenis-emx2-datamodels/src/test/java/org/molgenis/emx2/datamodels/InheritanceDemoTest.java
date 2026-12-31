package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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

  @Test
  void aSubjectAnswersTheQuestionsOfItsDiagnoses() {
    Row two = row("Subject", "subjectId", "SUBJ006");
    Row advanced = row("ClinicalResearchSubject", "subjectId", "SUBJ007");
    Row none = row("ClinicalResearchSubject", "subjectId", "SUBJ008");

    assertArrayEquals(
        new String[] {"CockayneSyndrome", "XerodermaPigmentosum"}, two.getStringArray("diagnoses"));
    assertEquals(5, two.getInteger("ageOfDiagnosis"));
    assertEquals(7, two.getInteger("skinSeverity"));
    assertEquals(2, advanced.getInteger("ageOfDiagnosis"));
    assertEquals(6, advanced.getInteger("neuroDegradationScore"));
    assertNull(none.getInteger("ageOfDiagnosis"));
  }

  @Test
  void anExperimentAnswersTheQuestionsOfItsOneType() {
    Row rna = row("Experiment", "experimentId", "EXP001");
    Row untyped = row("Experiment", "experimentId", "EXP003");

    assertEquals("RNA", rna.getString("experimentType"));
    assertEquals(45000000, rna.getInteger("readCount"));
    assertNull(rna.getInteger("coverage"));
    assertNull(untyped.getString("experimentType"));
  }

  private static Row row(String tableName, String keyColumn, String key) {
    return schema.getTable(tableName).retrieveRows().stream()
        .filter(row -> key.equals(row.getString(keyColumn)))
        .findFirst()
        .orElseThrow();
  }

  private static List<String> subjectIds(String tableName) {
    return schema.getTable(tableName).retrieveRows().stream()
        .map((Row row) -> row.getString("subjectId"))
        .sorted()
        .toList();
  }
}
