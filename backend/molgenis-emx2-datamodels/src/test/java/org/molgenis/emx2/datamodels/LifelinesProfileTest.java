package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.SelectColumn.s;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

@Tag("slow")
class LifelinesProfileTest {

  private static final String SCHEMA_NAME = LifelinesProfileTest.class.getSimpleName();
  private static final String SCHEMA_NAME_EMPTY = SCHEMA_NAME + "_empty";
  private static final String ORDERS_SCHEMA_NAME = "LifelinesOrders";
  private static Database database;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME);
    database.dropSchemaIfExists(SCHEMA_NAME_EMPTY);
    DataModels.Profile.LIFELINES.getImportTask(database, SCHEMA_NAME, "test", true).run();
    DataModels.Profile.LIFELINES.getImportTask(database, SCHEMA_NAME_EMPTY, "test", false).run();
  }

  @AfterEach
  void afterEach() {
    database.becomeAdmin();
  }

  @Test
  void demoDataFillsAllTables() {
    for (Table table : database.getSchema(SCHEMA_NAME).getTablesSorted()) {
      assertFalse(table.retrieveRows().isEmpty(), table.getName() + " should have demo data");
    }
  }

  @Test
  void withoutDemoDataOnlyOntologiesAreFilled() {
    Schema schema = database.getSchema(SCHEMA_NAME_EMPTY);
    assertTrue(schema.getTable("Variable").retrieveRows().isEmpty());
    assertTrue(schema.getTable("Who").retrieveRows().isEmpty());
    assertEquals(2, schema.getTable("Gender").retrieveRows().size());
    assertEquals(3, schema.getTable("Age group").retrieveRows().size());
  }

  @Test
  void ordersSchemaIsCreated() {
    Schema orders = database.getSchema(ORDERS_SCHEMA_NAME);
    assertEquals(List.of("Order"), List.copyOf(orders.getTableNames()));
  }

  @Test
  void anonymousReadsVariablesButOnlyCountsParticipants() {
    database.setActiveUser(SqlDatabase.ANONYMOUS);
    Schema schema = database.getSchema(SCHEMA_NAME);

    assertFalse(schema.getTable("Variable").retrieveRows().isEmpty());
    Table participants = schema.getTable("Who");
    assertThrows(MolgenisException.class, participants::retrieveRows);
    Query singleParticipant = schema.agg("Who").select(s("count")).where(f("ll_nr", EQUALS, 0));
    assertEquals("{\"Who_agg\": {\"count\": 10}}", singleParticipant.retrieveJSON());
  }
}
