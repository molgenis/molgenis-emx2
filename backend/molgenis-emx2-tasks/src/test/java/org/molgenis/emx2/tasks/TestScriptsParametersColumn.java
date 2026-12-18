package org.molgenis.emx2.tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestScriptsParametersColumn {
  private static final String SCHEMA_NAME = TestScriptsParametersColumn.class.getSimpleName();
  private static final String FRESH = SCHEMA_NAME + "_fresh";
  private static final String EXISTING = SCHEMA_NAME + "_existing";
  private static final String COLUMN = "parameters";
  private static Database database;

  @BeforeAll
  static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  @Test
  void freshSystemSchemaHasParametersColumn() {
    database.dropCreateSchema(FRESH);
    new TaskServiceInDatabase(FRESH, () -> null);
    assertParametersColumn(freshView(FRESH));
  }

  @Test
  void existingSystemSchemaGetsParametersColumn() {
    database.dropCreateSchema(EXISTING);
    new TaskServiceInDatabase(EXISTING, () -> null);
    freshView(EXISTING).getTable("Scripts").getMetadata().dropColumn(COLUMN);
    assertFalse(
        freshView(EXISTING).getTable("Scripts").getMetadata().getColumnNames().contains(COLUMN));

    new TaskServiceInDatabase(EXISTING, () -> null);
    assertParametersColumn(freshView(EXISTING));
  }

  private static Schema freshView(String name) {
    SqlDatabase view = new SqlDatabase(true);
    view.becomeAdmin();
    return view.getSchema(name);
  }

  private static void assertParametersColumn(Schema schema) {
    Column column = schema.getTable("Scripts").getMetadata().getColumn(COLUMN);
    assertNotNull(column);
    assertEquals(ColumnType.TEXT, column.getColumnType());
  }
}
