package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.LONG;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestGraphqlLongColumns {

  private static final String SCHEMA_NAME = TestGraphqlLongColumns.class.getSimpleName();
  private static final long BEYOND_INT = 5_000_000_000L;
  private static GraphqlExecutor graphql;

  @BeforeAll
  static void setup() {
    Schema schema = TestDatabaseFactory.getTestDatabase().dropCreateSchema(SCHEMA_NAME);
    schema.create(table("Big").add(column("id").setPkey()).add(column("size").setType(LONG)));
    graphql = new GraphqlExecutor(schema);
  }

  @Test
  void longValueBeyondIntRangeSavedThroughVariableIsReadBack() {
    graphql.executeWithoutSession(
        "mutation($rows:[BigInput]){save(Big:$rows){message}}",
        Map.of("rows", List.of(Map.of("id", "b1", "size", BEYOND_INT))));

    String result = graphql.executeWithoutSession("{Big{id,size}}").toString();
    assertTrue(result.contains("size=" + BEYOND_INT), result);
  }
}
