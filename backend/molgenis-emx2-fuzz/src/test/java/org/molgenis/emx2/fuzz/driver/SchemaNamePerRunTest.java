package org.molgenis.emx2.fuzz.driver;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SchemaNamePerRunTest {

  private static final String BASE_NAME = SchemaNamePerRunTest.class.getSimpleName();

  @Test
  void dropEarlierRunsDropsOnlyEarlierRunsOfTheSameBaseName() {
    Database database = TestDatabaseFactory.getTestDatabase();
    String currentRun = SchemaNamePerRun.of(BASE_NAME);
    String earlierRun = BASE_NAME + "_0000";
    String withoutSuffix = BASE_NAME;
    String otherBaseName = BASE_NAME + "X_0000";

    database.dropCreateSchema(currentRun);
    database.dropCreateSchema(earlierRun);
    database.dropCreateSchema(withoutSuffix);
    database.dropCreateSchema(otherBaseName);

    SchemaNamePerRun.dropEarlierRuns(database, BASE_NAME);

    assertFalse(database.getSchemaNames().contains(earlierRun));
    assertTrue(database.getSchemaNames().contains(currentRun));
    assertTrue(database.getSchemaNames().contains(withoutSuffix));
    assertTrue(database.getSchemaNames().contains(otherBaseName));
  }
}
