package org.molgenis.emx2.fuzz.driver;

import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.joining;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;

import graphql.ExecutionInput;
import graphql.GraphQL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.fuzz.model.FuzzColumn;
import org.molgenis.emx2.fuzz.model.FuzzTable;
import org.molgenis.emx2.graphql.GraphqlExecutor;
import org.molgenis.emx2.graphql.GraphqlFactory;
import org.molgenis.emx2.graphql.GraphqlSessionHandlerInterface;
import org.molgenis.emx2.tasks.TaskServiceInMemory;

/**
 * Writes fuzz cases to EMX2 and reads them back through GraphQL, in-process. It executes the
 * GraphQL object from {@link GraphqlFactory} directly instead of using {@link GraphqlExecutor},
 * because the executor turns every error into a new exception with only the message text.
 */
public class GraphqlDriver {

  private static final String INSERT =
      """
      mutation insert($rows: [%sInput]) {
        insert(%s: $rows) {
          message
        }
      }
      """;

  private static final String READ =
      """
      {
        %s(orderby: {%s: ASC}) {
          %s
        }
      }
      """;

  private final Database database;
  private final String schemaName;
  private GraphQL graphql;

  public GraphqlDriver(Database database, String schemaName) {
    this.database = requireNonNull(database);
    this.schemaName = requireNonNull(schemaName);
  }

  /** Drops and recreates the schema with the given table, and builds GraphQL for it. */
  public void createSchema(FuzzTable table) {
    Schema schema = database.dropCreateSchema(schemaName);
    schema.create(toTableMetadata(table));
    graphql = GraphqlFactory.forSchema(schema, new TaskServiceInMemory());
  }

  public GraphqlResponse insert(FuzzTable table, List<Map<String, Object>> rows) {
    String query = INSERT.formatted(table.name(), table.name());
    Map<String, Object> variables = Map.of("rows", toGraphqlRows(table, rows));
    return execute(query, variables);
  }

  public GraphqlResponse read(FuzzTable table) {
    String columns = table.columns().stream().map(FuzzColumn::name).collect(joining("\n    "));
    String query = READ.formatted(table.name(), table.keyColumn().name(), columns);
    return execute(query, Map.of());
  }

  private GraphqlResponse execute(String query, Map<String, Object> variables) {
    if (graphql == null) {
      throw new MolgenisException("Call createSchema before sending queries");
    }

    GraphqlSessionHandlerInterface session = new GraphqlExecutor.DummySessionHandler();
    ExecutionInput input =
        ExecutionInput.newExecutionInput(query)
            .graphQLContext(Map.of(GraphqlSessionHandlerInterface.class, session))
            .variables(variables)
            .build();

    return new GraphqlResponse(query, variables, graphql.execute(input));
  }

  private static TableMetadata toTableMetadata(FuzzTable table) {
    List<Column> columns = new ArrayList<>();
    for (FuzzColumn fuzzColumn : table.columns()) {
      Column column = column(fuzzColumn.name(), fuzzColumn.type());
      if (fuzzColumn.key()) {
        column.setPkey();
      }

      columns.add(column);
    }

    return table(table.name(), columns.toArray(new Column[0]));
  }

  private static List<Map<String, Object>> toGraphqlRows(
      FuzzTable table, List<Map<String, Object>> rows) {
    List<Map<String, Object>> graphqlRows = new ArrayList<>();
    for (Map<String, Object> row : rows) {
      Map<String, Object> graphqlRow = new LinkedHashMap<>();
      for (FuzzColumn column : table.columns()) {
        Object value = row.get(column.name());
        graphqlRow.put(column.name(), GraphqlValues.toGraphql(value));
      }

      graphqlRows.add(graphqlRow);
    }

    return graphqlRows;
  }
}
