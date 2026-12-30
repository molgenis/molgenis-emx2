package org.molgenis.emx2.graphql;

import static org.molgenis.emx2.Constants.ANONYMOUS_USER;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import graphql.ExceptionWhileDataFetching;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.GraphQLError;
import graphql.language.Document;
import graphql.language.OperationDefinition;
import graphql.parser.InvalidSyntaxException;
import graphql.parser.Parser;
import graphql.parser.ParserOptions;
import graphql.validation.ValidationError;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.molgenis.emx2.*;
import org.molgenis.emx2.json.JsonUtil;
import org.molgenis.emx2.tasks.TaskService;
import org.molgenis.emx2.tasks.TaskServiceInMemory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GraphqlExecutor {
  private static final Logger logger = LoggerFactory.getLogger(GraphqlExecutor.class);
  private static final Pattern FRAGMENT_PATTERN =
      Pattern.compile("\\.\\.\\.\\s*([A-Za-z_][A-Za-z0-9_]*AllFields[0-9]?)");
  private final GraphQL graphql;
  private final Map<String, String> graphqlQueryFragments;

  private void init() {
    if (ParserOptions.getDefaultParserOptions().getMaxTokens() < 1000000) {
      ParserOptions.setDefaultParserOptions(
          ParserOptions.newParserOptions().maxTokens(1000000).build());
      ParserOptions.setDefaultOperationParserOptions(
          ParserOptions.newParserOptions().maxTokens(1000000).build());
    }
  }

  public static String convertExecutionResultToJson(ExecutionResult executionResult)
      throws JsonProcessingException {
    // tests show conversions below is under 3ms
    Map<String, Object> toSpecificationResult = executionResult.toSpecification();
    return JsonUtil.getWriter().writeValueAsString(toSpecificationResult);
  }

  /** bit unfortunate that we have to convert from json to map and back */
  static Object transform(String json) throws IOException {
    // benchmark shows this only takes a few ms so not a large performance issue
    // alternatively, we should change the SQL to result escaped results but that is a nightmare to
    // build
    if (json != null) {
      return new ObjectMapper().readValue(json, Map.class);
    } else {
      return null;
    }
  }

  public GraphqlExecutor(Database database, TaskService taskService) {
    init();
    this.graphql = GraphqlFactory.forDatabase(database, taskService);
    this.graphqlQueryFragments = new LinkedHashMap<>();
  }

  public GraphqlExecutor(Schema schema, TaskService taskService) {
    init();
    this.graphql = GraphqlFactory.forSchema(schema, taskService);
    this.graphqlQueryFragments = GraphqlTableFragmentGenerator.generate(schema);
  }

  public GraphqlExecutor(Schema schema) {
    this(schema, new TaskServiceInMemory());
  }

  public @NotNull ExecutionResult executeWithoutSession(String query) {
    return execute(query, Map.of(), new DummySessionHandler());
  }

  public @NotNull ExecutionResult executeWithoutSession(
      String query, Map<String, Object> variables) {
    return execute(query, variables, new DummySessionHandler());
  }

  public @NotNull ExecutionResult executeReadOnly(
      String query, Map<String, Object> variables, GraphqlSessionHandlerInterface sessionManager) {
    rejectMutations(query);
    return execute(query, variables, sessionManager);
  }

  private static void rejectMutations(String query) {
    Document document;
    try {
      document = Parser.parse(query);
    } catch (InvalidSyntaxException e) {
      // let execute() report the syntax error in the standard graphql response format
      return;
    }
    for (OperationDefinition operation : document.getDefinitionsOfType(OperationDefinition.class)) {
      if (!OperationDefinition.Operation.QUERY.equals(operation.getOperation())) {
        throw new GraphqlException(
            "Only query operations are allowed via HTTP GET. Use a POST request to execute mutations.");
      }
    }
  }

  public @NotNull ExecutionResult execute(
      String query, Map<String, Object> variables, GraphqlSessionHandlerInterface sessionManager) {
    if (sessionManager == null) {
      throw new MolgenisException("sessionManager cannot be null");
    }
    long start = System.currentTimeMillis();
    Map<?, Object> graphQLContext = Map.of(GraphqlSessionHandlerInterface.class, sessionManager);

    // we don't log password calls
    if (logger.isInfoEnabled()) {
      if (query.toLowerCase(Locale.ROOT).contains("password")) {
        logger.info("query: obfuscated because contains parameter with name 'password'");
      } else {
        logger.info("query: {}", query.replaceAll("[\n|\r|\t]", "").replaceAll(" +", " "));
      }
    }

    // we add fragments if contains "..."
    if (query.contains("...")) {
      Matcher matcher = FRAGMENT_PATTERN.matcher(query);
      while (matcher.find()) {
        String name = matcher.group(1);
        if (!graphqlQueryFragments.containsKey(name)) {
          throw new MolgenisException("Graphql fragment not found: " + name);
        }
        query = graphqlQueryFragments.get(name) + "\n" + query;
      }
    }

    // tests show overhead of this step is about 20ms (jooq takes the rest)
    ExecutionResult executionResult =
        graphql.execute(
            ExecutionInput.newExecutionInput(query)
                .graphQLContext(graphQLContext)
                .variables(variables == null ? Map.of() : variables)
                .build());

    for (GraphQLError err : executionResult.getErrors()) {
      if (logger.isErrorEnabled()) {
        logger.error(err.getMessage());
      }
    }
    if (!executionResult.getErrors().isEmpty()) {
      List<GraphQLError> errors = new ArrayList<>(executionResult.getErrors());
      // first, because a caller must not repeat a request while the server is busy
      errors.sort(Comparator.comparing(error -> !isServerBusy(error)));
      MolgenisException exception = toException(errors.getFirst());
      for (GraphQLError remainingError : errors.subList(1, errors.size())) {
        exception.addSuppressed(new MolgenisException(remainingError.getMessage()));
      }
      throw exception;
    }

    if (logger.isInfoEnabled()) {
      logger.info("graphql request completed in {}ms", +(System.currentTimeMillis() - start));
    }

    return executionResult;
  }

  private static boolean isServerBusy(GraphQLError error) {
    return error instanceof ExceptionWhileDataFetching failure
        && failure.getException() instanceof ServerBusyException;
  }

  /** Keeps apart what the user may not ask, and what the server cannot answer now. */
  private static MolgenisException toException(GraphQLError error) {
    if (error instanceof ValidationError) {
      return new GraphqlException(error.getMessage());
    }
    if (error instanceof ExceptionWhileDataFetching failure) {
      if (failure.getException() instanceof PermissionDeniedException) {
        return new PermissionDeniedException(error.getMessage());
      }
    }
    if (isServerBusy(error)) {
      return new ServerBusyException(error.getMessage());
    }
    return new MolgenisException(error.getMessage());
  }

  public static class DummySessionHandler implements GraphqlSessionHandlerInterface {
    @Override
    public void createSession(Username username) {
      // no-op
    }

    @Override
    public void destroySession() {
      // no-op
    }

    @Override
    public Username getCurrentUser() {
      return ANONYMOUS_USER;
    }
  }
}
