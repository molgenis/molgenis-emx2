package org.molgenis.emx2.graphql;

import static graphql.scalars.ExtendedScalars.GraphQLLong;
import static java.util.Objects.requireNonNull;
import static org.molgenis.emx2.graphql.GraphqlConstants.FILTER_ARGUMENT;
import static org.molgenis.emx2.graphql.GraphqlConstants.LIMIT;
import static org.molgenis.emx2.graphql.GraphqlConstants.OFFSET;
import static org.molgenis.emx2.graphql.GraphqlConstants.ORDERBY;
import static org.molgenis.emx2.graphql.GraphqlConstants.SEARCH;
import static org.molgenis.emx2.sql.cube.CubePermissions.canCount;
import static org.molgenis.emx2.sql.cube.CubePermissions.canSearch;
import static org.molgenis.emx2.sql.cube.CubePermissions.canSelect;
import static org.molgenis.emx2.sql.cube.CubePermissions.canUse;
import static org.molgenis.emx2.sql.cube.CubePermissions.canView;

import graphql.Scalars;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.DataFetchingFieldSelectionSet;
import graphql.schema.GraphQLArgument;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLInputType;
import graphql.schema.GraphQLList;
import graphql.schema.GraphQLNamedInputType;
import graphql.schema.GraphQLNamedOutputType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLOutputType;
import graphql.schema.GraphQLScalarType;
import graphql.schema.GraphQLTypeReference;
import graphql.schema.SelectedField;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.cube.CubeFieldType;

/** Builds the types and arguments of {@code <table>_cube}, with only what the user may select. */
class GraphqlCubeFieldFactory {

  private static final String CUBE = "_cube";
  private static final String COUNT = "_count";
  private static final String SUM = "_sum";
  private static final String AVG = "_avg";
  private static final String MIN = "_min";
  private static final String MAX = "_max";
  private static final String LEVEL = "level";
  private static final String TIMEOUT = "timeout";

  /** Holds a space, so it can never be the name of a field that the user selects. */
  private static final String COUNT_TO_ORDER_BY = "count to order by";

  private static final GraphQLObjectType INT_RANGE = rangeType("CubeIntRange", Scalars.GraphQLInt);
  private static final GraphQLObjectType LONG_RANGE = rangeType("CubeLongRange", GraphQLLong);
  private static final GraphQLObjectType DECIMAL_RANGE =
      rangeType("CubeDecimalRange", Scalars.GraphQLFloat);
  private static final GraphQLObjectType DATE_RANGE =
      rangeType("CubeDateRange", Scalars.GraphQLString);

  private final Schema schema;
  private final GraphqlTableFieldFactory tableFields;
  private final Map<String, GraphQLNamedOutputType> cubeTypes = new LinkedHashMap<>();
  private final Map<String, GraphQLNamedInputType> orderByTypes = new LinkedHashMap<>();

  GraphqlCubeFieldFactory(Schema schema, GraphqlTableFieldFactory tableFields) {
    this.schema = requireNonNull(schema);
    this.tableFields = requireNonNull(tableFields);
  }

  boolean hasCube(TableMetadata table) {
    return canUse(table) && !table.getPrimaryKeyFields().isEmpty();
  }

  GraphQLFieldDefinition tableCubeField(TableMetadata table) {
    GraphQLFieldDefinition.Builder field =
        GraphQLFieldDefinition.newFieldDefinition()
            .name(table.getIdentifier() + CUBE)
            .description("Counts the rows of table '" + table.getTableName() + "' per group")
            .type(GraphQLList.list(cubeType(table, true)))
            .dataFetcher(environment -> fetchCube(table, environment))
            .argument(argument(FILTER_ARGUMENT, tableFields.getTableFilterInputType(table)))
            .argument(argument(ORDERBY, GraphQLList.list(orderByType(table, true))))
            .argument(argument(LIMIT, Scalars.GraphQLInt))
            .argument(argument(OFFSET, Scalars.GraphQLInt))
            .argument(argument(TIMEOUT, Scalars.GraphQLInt));
    if (canSearch(table)) {
      field.argument(argument(SEARCH, Scalars.GraphQLString));
    }
    return field.build();
  }

  private GraphQLNamedOutputType cubeType(TableMetadata table, boolean isBase) {
    String name = typeName(table, isBase);
    if (!cubeTypes.containsKey(name)) {
      cubeTypes.put(name, GraphQLTypeReference.typeRef(name));
      GraphQLObjectType.Builder type =
          GraphQLObjectType.newObject().name(name).field(field("_exists", Scalars.GraphQLBoolean));
      if (canCount(table)) {
        type.field(field(COUNT, Scalars.GraphQLInt)).field(field("_range", INT_RANGE));
      }
      addNumberFields(type, name, table);
      for (Column column : table.getColumnsIncludingSubclasses()) {
        if (canSelect(table, isBase, column)) {
          type.field(columnField(table, isBase, column));
        }
      }
      cubeTypes.put(name, type.build());
    }
    return cubeTypes.get(name);
  }

  private void addNumberFields(
      GraphQLObjectType.Builder type, String typeName, TableMetadata table) {
    List<Column> numbers =
        table.getColumnsIncludingSubclasses().stream()
            .filter(column -> column.getColumnType().isNumericType())
            .filter(column -> canView(table) && canView(column.getTable()))
            .toList();
    if (numbers.isEmpty()) {
      return;
    }
    GraphQLObjectType.Builder sums = GraphQLObjectType.newObject().name(typeName + SUM);
    GraphQLObjectType.Builder averages = GraphQLObjectType.newObject().name(typeName + AVG);
    GraphQLObjectType.Builder minimums = GraphQLObjectType.newObject().name(typeName + MIN);
    GraphQLObjectType.Builder maximums = GraphQLObjectType.newObject().name(typeName + MAX);
    for (Column number : numbers) {
      minimums.field(field(number.getIdentifier(), tableFields.graphQLTypeOf(number)));
      maximums.field(field(number.getIdentifier(), tableFields.graphQLTypeOf(number)));
      boolean isDecimal = number.getColumnType().getBaseType() == ColumnType.DECIMAL;
      sums.field(field(number.getIdentifier(), isDecimal ? Scalars.GraphQLFloat : GraphQLLong));
      averages.field(field(number.getIdentifier(), Scalars.GraphQLFloat));
    }
    type.field(field(SUM, sums.build()))
        .field(field(AVG, averages.build()))
        .field(field(MIN, minimums.build()))
        .field(field(MAX, maximums.build()));
  }

  private GraphQLFieldDefinition columnField(TableMetadata table, boolean isBase, Column column) {
    String id = column.getIdentifier();
    return switch (CubeFieldType.of(table, isBase, column)) {
      case LINK -> linkField(column);
      case BIN -> field(id, rangeTypeOf(column));
      case LABEL ->
          field(
              id,
              column.isArray()
                  ? GraphQLList.list(tableFields.graphQLTypeOf(column))
                  : tableFields.graphQLTypeOf(column));
      case VALUE, NONE -> field(id, tableFields.graphQLTypeOf(column));
    };
  }

  private GraphQLFieldDefinition linkField(Column link) {
    TableMetadata linkedTable = link.getRefTable();
    GraphQLArgument filter =
        argument(FILTER_ARGUMENT, tableFields.getTableFilterInputType(linkedTable));
    GraphQLFieldDefinition field = field(link.getIdentifier(), cubeType(linkedTable, false));
    boolean hasLevels = link.isOntology() && linkedTable.getColumn("parent") != null;
    return field.transform(
        builder -> {
          builder.argument(filter);
          if (hasLevels) {
            builder.argument(argument(LEVEL, Scalars.GraphQLInt));
          }
        });
  }

  private GraphQLNamedInputType orderByType(TableMetadata table, boolean isBase) {
    String name = typeName(table, isBase) + "_" + ORDERBY;
    if (!orderByTypes.containsKey(name)) {
      orderByTypes.put(name, GraphQLTypeReference.typeRef(name));
      GraphQLInputObjectType.Builder type = GraphQLInputObjectType.newInputObject().name(name);
      if (canCount(table)) {
        type.field(inputField(COUNT, GraphqlTableFieldFactory.orderByEnum));
      }
      for (Column column : table.getColumnsIncludingSubclasses()) {
        if (canOrderBy(table, isBase, column)) {
          type.field(
              inputField(
                  column.getIdentifier(),
                  column.isReference()
                      ? orderByType(column.getRefTable(), false)
                      : GraphqlTableFieldFactory.orderByEnum));
        }
      }
      orderByTypes.put(name, type.build());
    }
    return orderByTypes.get(name);
  }

  /** GraphQL forbids a type without fields, so a linked table needs a field to order by. */
  private static boolean canOrderBy(TableMetadata table, boolean isBase, Column column) {
    return canSelect(table, isBase, column)
        && (!column.isReference() || hasFieldToOrderBy(column.getRefTable()));
  }

  private static boolean hasFieldToOrderBy(TableMetadata linkedTable) {
    return canCount(linkedTable)
        || linkedTable.getColumnsIncludingSubclasses().stream()
            .anyMatch(column -> !column.isReference() && canSelect(linkedTable, false, column));
  }

  private String typeName(TableMetadata table, boolean isBase) {
    return tableFields.getTableTypeIdentifier(table) + CUBE + (isBase ? "" : "_linked");
  }

  private Object fetchCube(TableMetadata table, DataFetchingEnvironment environment)
      throws Exception {
    DataFetchingFieldSelectionSet selection = environment.getSelectionSet();
    Query cube = schema.getTable(table.getTableName()).cube();
    cube.select(toSelectColumns(table, selection));
    addFilter(cube, table, environment.getArgument(FILTER_ARGUMENT));
    addOrderBy(cube, selection, environment.getArgument(ORDERBY));
    Optional.ofNullable(environment.<Integer>getArgument(LIMIT)).ifPresent(cube::limit);
    Optional.ofNullable(environment.<Integer>getArgument(OFFSET)).ifPresent(cube::offset);
    Optional.ofNullable(environment.<Integer>getArgument(TIMEOUT)).ifPresent(cube::timeout);
    String search = environment.getArgument(SEARCH);
    if (search != null && !search.isBlank()) {
      cube.search(search);
    }
    Map<?, ?> answer = (Map<?, ?>) GraphqlExecutor.transform(cube.retrieveJSON());
    return answer.get(table.getIdentifier() + CUBE);
  }

  private static SelectColumn[] toSelectColumns(
      TableMetadata table, DataFetchingFieldSelectionSet selection) {
    return selection.getImmediateFields().stream()
        .filter(field -> !field.getName().startsWith("__"))
        .map(field -> toSelectColumn(table, field))
        .toArray(SelectColumn[]::new);
  }

  private static SelectColumn toSelectColumn(TableMetadata table, SelectedField field) {
    Column column = table.getColumnByIdIncludingSubclasses(field.getName());
    if (column == null) {
      SelectColumn aggregate = new SelectColumn(field.getName()).as(field.getResultKey());
      return List.of(SUM, AVG, MIN, MAX).contains(field.getName())
          ? aggregate.subselect(toSelectColumns(table, field.getSelectionSet()))
          : aggregate;
    }
    SelectColumn result = new SelectColumn(column.getName()).as(field.getResultKey());
    if (column.isReference()) {
      TableMetadata linkedTable = column.getRefTable();
      result
          .subselect(toSelectColumns(linkedTable, field.getSelectionSet()))
          .level((Integer) field.getArguments().get(LEVEL));
      Map<String, Object> filter = asMap(field.getArguments().get(FILTER_ARGUMENT));
      if (filter != null) {
        result.where(GraphqlTableFieldFactory.convertMapToFilterArray(linkedTable, filter));
      }
    }
    return result;
  }

  private static void addFilter(Query cube, TableMetadata table, Object filter) {
    if (filter != null) {
      cube.where(GraphqlTableFieldFactory.convertMapToFilterArray(table, asMap(filter)));
    }
  }

  private static void addOrderBy(
      Query cube, DataFetchingFieldSelectionSet selection, List<Map<String, Object>> orderBy) {
    if (orderBy == null) {
      return;
    }
    boolean isCountSelected =
        selection.getImmediateFields().stream().anyMatch(field -> COUNT.equals(field.getName()));
    for (Map<String, Object> entry : orderBy) {
      Map<String, Object> order = new LinkedHashMap<>(entry);
      if (!isCountSelected && order.get(COUNT) instanceof Order byCount) {
        cube.select(new SelectColumn(COUNT).as(COUNT_TO_ORDER_BY));
        cube.orderBy(COUNT_TO_ORDER_BY, byCount);
        order.remove(COUNT);
      }
      addOrderBy(cube, "", selection, order);
    }
  }

  /** Orders by the names in the answer, which are the aliases that the user gave. */
  private static void addOrderBy(
      Query cube,
      String parentPath,
      DataFetchingFieldSelectionSet selection,
      Map<String, Object> order) {
    order.forEach(
        (name, value) -> {
          Optional<SelectedField> selected =
              selection.getImmediateFields().stream()
                  .filter(field -> field.getName().equals(name))
                  .findFirst();
          String path = parentPath + selected.map(SelectedField::getResultKey).orElse(name);
          if (value instanceof Order direction) {
            cube.orderBy(path, direction);
          } else if (value != null && selected.isPresent()) {
            addOrderBy(cube, path + ".", selected.get().getSelectionSet(), asMap(value));
          } else if (value != null) {
            cube.orderBy(path, Order.ASC);
          }
        });
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> asMap(Object value) {
    return (Map<String, Object>) value;
  }

  private static GraphQLOutputType rangeTypeOf(Column column) {
    return switch (column.getColumnType().getBaseType()) {
      case INT -> INT_RANGE;
      case LONG -> LONG_RANGE;
      case DECIMAL -> DECIMAL_RANGE;
      default -> DATE_RANGE;
    };
  }

  private static GraphQLObjectType rangeType(String name, GraphQLScalarType type) {
    return GraphQLObjectType.newObject()
        .name(name)
        .field(GraphQLFieldDefinition.newFieldDefinition().name("from").type(type))
        .field(GraphQLFieldDefinition.newFieldDefinition().name("to").type(type))
        .build();
  }

  /** Reads the answer by the alias, because one query can select the same field twice. */
  private static GraphQLFieldDefinition field(String name, GraphQLOutputType type) {
    DataFetcher<Object> byAlias =
        environment ->
            environment.<Map<String, Object>>getSource().get(environment.getField().getResultKey());
    return GraphQLFieldDefinition.newFieldDefinition()
        .name(name)
        .type(type)
        .dataFetcher(byAlias)
        .build();
  }

  private static GraphQLArgument argument(String name, GraphQLInputType type) {
    return GraphQLArgument.newArgument().name(name).type(type).build();
  }

  private static GraphQLInputObjectField inputField(String name, GraphQLInputType type) {
    return GraphQLInputObjectField.newInputObjectField().name(name).type(type).build();
  }
}
