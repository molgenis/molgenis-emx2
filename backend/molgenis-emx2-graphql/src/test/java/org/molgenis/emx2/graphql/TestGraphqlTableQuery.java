package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestGraphqlTableQuery {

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
    graphql = new GraphqlExecutor(schema);
  }

  @Test
  void midnightDateTime_readsWithSeconds() throws IOException {
    String json = convertExecutionResultToJson(graphql.executeWithoutSession("{Events{at}}"));
    assertEquals(
        "2013-05-17T00:00:00", new ObjectMapper().readTree(json).at("/data/Events/0/at").asText());
  }
}
