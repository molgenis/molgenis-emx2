package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestGraphqlTableQuery {

  private static final long BEYOND_INT = 5_000_000_000L;
  private static GraphqlExecutor graphql;

  @BeforeAll
  static void setup() {
    Schema schema =
        TestDatabaseFactory.getTestDatabase()
            .dropCreateSchema(TestGraphqlTableQuery.class.getSimpleName());
    schema.create(
        table("Events", column("id").setPkey(), column("at").setType(ColumnType.DATETIME)));
    schema
        .getTable("Events")
        .save(Row.row("id", "midnight", "at", LocalDateTime.of(2013, 5, 17, 0, 0)));
    schema.create(table("Big", column("id").setPkey(), column("size").setType(ColumnType.LONG)));
    graphql = new GraphqlExecutor(schema);
  }

  @Test
  void midnightDateTime_readsWithSeconds() throws IOException {
    String json = convertExecutionResultToJson(graphql.executeWithoutSession("{Events{at}}"));
    assertEquals(
        "2013-05-17T00:00:00", new ObjectMapper().readTree(json).at("/data/Events/0/at").asText());
  }

  @Test
  void longValueBeyondIntRangeSavedThroughVariable_isReadBack() throws IOException {
    graphql.executeWithoutSession(
        "mutation($rows:[BigInput]){save(Big:$rows){message}}",
        Map.of("rows", List.of(Map.of("id", "b1", "size", BEYOND_INT))));

    String json = convertExecutionResultToJson(graphql.executeWithoutSession("{Big{id,size}}"));
    assertEquals(BEYOND_INT, new ObjectMapper().readTree(json).at("/data/Big/0/size").asLong());
  }
}
