package org.molgenis.emx2.fuzz.driver;

import static java.util.Objects.requireNonNull;

import graphql.ExceptionWhileDataFetching;
import graphql.ExecutionResult;
import graphql.GraphQLError;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.fuzz.model.FuzzColumn;
import org.molgenis.emx2.fuzz.model.FuzzTable;

/**
 * A GraphQL request the driver sent, with its result. The request is kept for the finding report.
 */
public record GraphqlResponse(String query, Map<String, Object> variables, ExecutionResult result) {

  public GraphqlResponse {
    requireNonNull(query);
    requireNonNull(variables);
    requireNonNull(result);
  }

  public List<GraphQLError> errors() {
    return result.getErrors();
  }

  public List<String> errorMessages() {
    return errors().stream().map(GraphQLError::getMessage).toList();
  }

  /**
   * Exceptions EMX2 did not handle itself. graphql-java reports those as {@link
   * ExceptionWhileDataFetching}; a {@code MolgenisException} arrives as a different error type.
   */
  public List<Throwable> unhandledExceptions() {
    List<Throwable> exceptions = new ArrayList<>();
    for (GraphQLError error : errors()) {
      if (error instanceof ExceptionWhileDataFetching unhandled) {
        exceptions.add(unhandled.getException());
      }
    }
    return exceptions;
  }

  /**
   * The rows of a read, converted back to the Java types of the model. A column missing from a
   * returned row becomes null, so every row has a value for every column.
   */
  @SuppressWarnings("unchecked")
  public List<Map<String, Object>> rows(FuzzTable table) {
    if (!errors().isEmpty()) {
      throw new MolgenisException("Cannot read rows from a response with errors: " + errors());
    }

    Map<String, Object> data = result.getData();
    List<Map<String, Object>> graphqlRows = (List<Map<String, Object>>) data.get(table.name());
    List<Map<String, Object>> rows = new ArrayList<>();

    if (graphqlRows == null) {
      return rows;
    }

    for (Map<String, Object> graphqlRow : graphqlRows) {
      Map<String, Object> row = new LinkedHashMap<>();
      for (FuzzColumn column : table.columns()) {
        Object value = graphqlRow.get(column.name());
        row.put(column.name(), GraphqlValues.fromGraphql(column.type(), value));
      }

      rows.add(row);
    }

    return rows;
  }
}
