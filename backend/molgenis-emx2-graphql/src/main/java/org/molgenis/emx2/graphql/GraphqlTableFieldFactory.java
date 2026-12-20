package org.molgenis.emx2.graphql;

import static graphql.scalars.ExtendedScalars.GraphQLLong;
import static org.molgenis.emx2.FilterBean.*;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.Status.SUCCESS;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.typeForMutationResult;
import static org.molgenis.emx2.graphql.GraphqlConstants.*;
import static org.molgenis.emx2.graphql.GraphqlCustomTypes.GraphQLJsonAsString;
import static org.molgenis.emx2.graphql.GraphqlExecutor.transform;
import static org.molgenis.emx2.sql.SqlQuery.*;
import static org.molgenis.emx2.utils.TypeUtils.convertToPrimaryKeyRows;

import graphql.Scalars;
import graphql.schema.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.molgenis.emx2.*;
import org.molgenis.emx2.sql.cube.Permissions;
import org.molgenis.emx2.sql.cube.SqlCubeQuery;
import org.molgenis.emx2.utils.TypeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GraphqlTableFieldFactory {
  private static final Logger logger = LoggerFactory.getLogger(GraphqlTableFieldFactory.class);
  // static types
  private static final GraphQLEnumType orderByEnum =
      GraphQLEnumType.newEnum()
          .name("MolgenisOrderByEnum")
          .value(Order.ASC.name(), Order.ASC)
          .value(Order.DESC.name(), Order.DESC)
          .build();
  private static final GraphQLObjectType FILE_DOWNLOAD =
      GraphQLObjectType.newObject()
          .name("MolgenisFileDownload")
          .field(GraphQLFieldDefinition.newFieldDefinition().name("id").type(Scalars.GraphQLString))
          .field(GraphQLFieldDefinition.newFieldDefinition().name("size").type(Scalars.GraphQLInt))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name("filename")
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name("extension")
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name("url").type(Scalars.GraphQLString))
          .build();
  private static final String TIMEOUT = "timeout";
  private static final String CUBE_ORDERBY_SUFFIX = "_cubeOrderby";
  private static final String LEVEL_ARGUMENT = "level";
  private static final GraphQLObjectType CUBE_DATE_RANGE =
      cubeRangeType("CubeDateRange", Scalars.GraphQLString);
  private static final GraphQLObjectType CUBE_DATETIME_RANGE =
      cubeRangeType("CubeDateTimeRange", Scalars.GraphQLString);
  private static final GraphQLObjectType CUBE_INT_RANGE =
      cubeRangeType("CubeIntRange", Scalars.GraphQLInt);
  private static final GraphQLObjectType CUBE_LONG_RANGE =
      cubeRangeType("CubeLongRange", GraphQLLong);
  private static final GraphQLObjectType CUBE_COUNT_RANGE =
      cubeRangeType("CubeCountRange", Scalars.GraphQLInt);
  private static final GraphQLObjectType CUBE_DECIMAL_RANGE =
      cubeRangeType("CubeDecimalRange", Scalars.GraphQLFloat);
  private static final List<String> AGG_FIELDS = List.of("max", "min", SUM_FIELD, "avg");
  private final Schema schema;

  // cache so we can reuse types between tables
  private Map<ColumnType, GraphQLInputObjectType> columnFilterInputTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedOutputType> tableTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedOutputType> tableAggTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedOutputType> tableGroupByTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedOutputType> tableCubeTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedInputType> tableCubeOrderByInputTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedInputType> tableFilterInputTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedInputType> tableOrderByInputTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedInputType> rowInputTypes = new LinkedHashMap<>();
  private Map<String, GraphQLNamedInputType> refTypes = new LinkedHashMap<>();

  public GraphqlTableFieldFactory(Schema schema) {
    this.schema = schema;
  }

  // helper to generate globally unique identifiers
  private String getTableTypeIdentifier(TableMetadata table) {
    if (table.getSchemaName().equals(schema.getName())) {
      // local types we keep as was before
      return table.getIdentifier();
    } else {
      // refschema types we prefix with schema
      return table.getSchema().getIdentifier().replace("-", "") + "_" + table.getIdentifier();
    }
  }

  // schema specific types
  public GraphQLFieldDefinition tableQueryField(TableMetadata table) {
    GraphQLNamedOutputType tableType = createTableObjectType(table);
    return GraphQLFieldDefinition.newFieldDefinition()
        .name(table.getIdentifier())
        .type(GraphQLList.list(tableType))
        .description(
            String.format(
                "Retrieve from table '%s'. Use {%s{...All%sFields}} to select all fields including foreign key nested queries",
                table.getTableName(), table.getIdentifier(), table.getIdentifier()))
        .dataFetcher(fetcherForTableQueryField(table))
        .argument(
            GraphQLArgument.newArgument()
                .name(FILTER_ARGUMENT)
                .type(getTableFilterInputType(table))
                .build())
        .argument(GraphQLArgument.newArgument().name(SEARCH).type(Scalars.GraphQLString).build())
        .argument(GraphQLArgument.newArgument().name(LIMIT).type(Scalars.GraphQLInt).build())
        .argument(GraphQLArgument.newArgument().name(OFFSET).type(Scalars.GraphQLInt).build())
        .argument(
            GraphQLArgument.newArgument()
                .name(ORDERBY)
                .type(GraphQLList.list(createTableOrderByInputType(table)))
                .build())
        .build();
  }

  public GraphQLFieldDefinition tableGroupByField(TableMetadata table) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name(table.getIdentifier() + "_groupBy")
        .type(GraphQLList.list(createTableGroupByType(table)))
        .dataFetcher(fetcherForTableQueryField(table))
        .argument(
            GraphQLArgument.newArgument()
                .name(FILTER_ARGUMENT)
                .type(getTableFilterInputType(table))
                .build())
        .argument(GraphQLArgument.newArgument().name(SEARCH).type(Scalars.GraphQLString).build())
        .build();
  }

  public GraphQLFieldDefinition tableAggField(TableMetadata table) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name(table.getIdentifier() + "_agg")
        .type(createTableAggregationType(table))
        .dataFetcher(fetcherForTableQueryField(table))
        .argument(
            GraphQLArgument.newArgument()
                .name(FILTER_ARGUMENT)
                .type(getTableFilterInputType(table))
                .build())
        .argument(GraphQLArgument.newArgument().name(SEARCH).type(Scalars.GraphQLString).build())
        .build();
  }

  private GraphQLNamedOutputType createTableObjectType(TableMetadata table) {
    String tableObjectType = getTableTypeIdentifier(table);
    if (!tableTypes.containsKey(tableObjectType)) {
      // put reference in case of cyclic references
      tableTypes.put(tableObjectType, GraphQLTypeReference.typeRef(tableObjectType));
      // build the object
      GraphQLObjectType.Builder tableBuilder = GraphQLObjectType.newObject().name(tableObjectType);
      for (Column col : table.getColumnsIncludingSubclassesExcludingHeadings()) {
        createTableField(col, tableBuilder);
      }
      tableTypes.put(tableObjectType, tableBuilder.build());
    }
    return tableTypes.get(tableObjectType);
  }

  private void createTableField(Column col, GraphQLObjectType.Builder tableBuilder) {
    String id = col.getIdentifier();
    switch (col.getColumnType().getBaseType()) {
      case HEADING:
        // nothing to do
        break;
      case FILE:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition().name(id).type(FILE_DOWNLOAD));
        break;
      case BOOL:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition().name(id).type(Scalars.GraphQLBoolean));
        break;
      case BOOL_ARRAY:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(id)
                .type(GraphQLList.list(Scalars.GraphQLBoolean)));
        break;
      case STRING:
      case TEXT:
      case LONG:
      case UUID:
      case DATE:
      case DATETIME:
      case PERIOD:
      case EMAIL:
      case HYPERLINK:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition().name(id).type(Scalars.GraphQLString));
        break;
      case JSON:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition().name(id).type(GraphQLJsonAsString));
        break;
      case STRING_ARRAY:
      case EMAIL_ARRAY:
      case HYPERLINK_ARRAY:
      case TEXT_ARRAY:
      case LONG_ARRAY:
      case DATE_ARRAY:
      case DATETIME_ARRAY:
      case PERIOD_ARRAY:
      case UUID_ARRAY:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(id)
                .type(GraphQLList.list(Scalars.GraphQLString)));
        break;
      case DECIMAL:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition().name(id).type(Scalars.GraphQLFloat));
        break;
      case DECIMAL_ARRAY:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(id)
                .type(GraphQLList.list(Scalars.GraphQLFloat)));
        break;
      case INT:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition().name(id).type(Scalars.GraphQLInt));
        break;
      case INT_ARRAY:
        tableBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(id)
                .type(GraphQLList.list(Scalars.GraphQLInt)));
        break;
      case REF:
        if (hasViewPermission(col.getRefTable())) {
          tableBuilder.field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(id)
                  .type(createTableObjectType(col.getRefTable()))
                  .argument(
                      GraphQLArgument.newArgument()
                          .name(FILTER_ARGUMENT)
                          .type(getTableFilterInputType(col.getRefTable()))
                          .build()));
        }
        break;
      case REF_ARRAY:
      case REFBACK:
        if (hasViewPermission(col.getRefTable())) {
          tableBuilder.field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(id)
                  .type(GraphQLList.list(createTableObjectType(col.getRefTable())))
                  .argument(
                      GraphQLArgument.newArgument()
                          .name(FILTER_ARGUMENT)
                          .type(getTableFilterInputType(col.getRefTable()))
                          .build())
                  .argument(
                      GraphQLArgument.newArgument().name(LIMIT).type(Scalars.GraphQLInt).build())
                  .argument(
                      GraphQLArgument.newArgument().name(OFFSET).type(Scalars.GraphQLInt).build())
                  .argument(
                      GraphQLArgument.newArgument()
                          .name(ORDERBY)
                          .type(GraphQLList.list(createTableOrderByInputType(col.getRefTable())))
                          .build()));
        }
        if (hasAggregatePermission(col.getRefTable())) {
          tableBuilder.field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(id + "_agg")
                  .type(createTableAggregationType(col.getRefTable()))
                  .argument(
                      GraphQLArgument.newArgument()
                          .name(FILTER_ARGUMENT)
                          .type(getTableFilterInputType(col.getRefTable()))
                          .build()));
        }
        if (hasGroupByPermission(col.getRefTable())) {
          tableBuilder.field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(id + "_groupBy")
                  .type(GraphQLList.list(createTableGroupByType(col.getRefTable())))
                  .argument(
                      GraphQLArgument.newArgument()
                          .name(FILTER_ARGUMENT)
                          .type(getTableFilterInputType(col.getRefTable()))
                          .build()));
        }
        break;
      default:
        throw new UnsupportedOperationException("Not yet implemented type " + col.getColumnType());
    }
  }

  boolean hasViewPermission(TableMetadata table) {
    return PermissionEvaluator.canView(schema, table);
  }

  boolean hasAggregatePermission(TableMetadata table) {
    return PermissionEvaluator.canExists(schema, table);
  }

  boolean hasGroupByPermission(TableMetadata table) {
    return PermissionEvaluator.canCount(schema, table);
  }

  boolean hasCubePermission(TableMetadata table) {
    return Permissions.root(schema.getDatabase(), table) != null
        && !table.getPrimaryKeyColumns().isEmpty();
  }

  public GraphQLFieldDefinition tableCubeField(TableMetadata table) {
    Permissions permissions = Permissions.root(schema.getDatabase(), table);
    GraphQLFieldDefinition.Builder field =
        GraphQLFieldDefinition.newFieldDefinition()
            .name(table.getIdentifier() + SqlCubeQuery.CUBE_SUFFIX)
            .type(GraphQLList.list(createTableCubeType(table, permissions)))
            .dataFetcher(fetcherForCubeField(table))
            .argument(
                GraphQLArgument.newArgument()
                    .name(FILTER_ARGUMENT)
                    .type(getTableFilterInputType(table))
                    .build())
            .argument(GraphQLArgument.newArgument().name(LIMIT).type(Scalars.GraphQLInt).build())
            .argument(GraphQLArgument.newArgument().name(OFFSET).type(Scalars.GraphQLInt).build())
            .argument(GraphQLArgument.newArgument().name(TIMEOUT).type(Scalars.GraphQLInt).build());
    if (permissions.isViewer()) {
      field.argument(
          GraphQLArgument.newArgument().name(SEARCH).type(Scalars.GraphQLString).build());
    }
    GraphQLNamedInputType orderBy = createTableCubeOrderByInputType(table, permissions);
    if (orderBy != null) {
      field.argument(
          GraphQLArgument.newArgument().name(ORDERBY).type(GraphQLList.list(orderBy)).build());
    }
    return field.build();
  }

  private static GraphQLObjectType cubeRangeType(String name, GraphQLScalarType scalar) {
    return GraphQLObjectType.newObject()
        .name(name)
        .field(GraphQLFieldDefinition.newFieldDefinition().name("from").type(scalar))
        .field(GraphQLFieldDefinition.newFieldDefinition().name("to").type(scalar))
        .build();
  }

  private static GraphQLObjectType cubeNumberRange(Column col) {
    return switch (col.getColumnType().getBaseType()) {
      case LONG -> CUBE_LONG_RANGE;
      case DECIMAL -> CUBE_DECIMAL_RANGE;
      default -> CUBE_INT_RANGE;
    };
  }

  private GraphQLNamedOutputType createTableCubeType(TableMetadata table, Permissions permissions) {
    String cubeType = getTableTypeIdentifier(table) + SqlCubeQuery.CUBE_SUFFIX;
    if (!tableCubeTypes.containsKey(cubeType)) {
      tableCubeTypes.put(cubeType, GraphQLTypeReference.typeRef(cubeType));
      GraphQLObjectType.Builder builder = GraphQLObjectType.newObject().name(cubeType);
      builder.field(
          GraphQLFieldDefinition.newFieldDefinition()
              .name(SqlCubeQuery.EXISTS_FIELD)
              .type(Scalars.GraphQLBoolean));
      if (permissions.canRange()) {
        builder.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(SqlCubeQuery.RANGE_FIELD)
                .type(CUBE_COUNT_RANGE));
      }
      if (permissions.canCount()) {
        builder.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(SqlCubeQuery.COUNT_FIELD)
                .type(Scalars.GraphQLInt));
        addCubeMeasureFields(table, permissions, cubeType, builder);
      }
      for (Column col : table.getColumnsIncludingSubclassesExcludingHeadings()) {
        createCubeField(col, permissions, builder);
      }
      tableCubeTypes.put(cubeType, builder.build());
    }
    return tableCubeTypes.get(cubeType);
  }

  private void addCubeMeasureFields(
      TableMetadata table,
      Permissions permissions,
      String cubeType,
      GraphQLObjectType.Builder builder) {
    GraphQLObjectType.Builder sum = GraphQLObjectType.newObject().name(cubeType + "Sum");
    GraphQLObjectType.Builder avg = GraphQLObjectType.newObject().name(cubeType + "Avg");
    boolean any = false;
    for (Column col : table.getColumnsIncludingSubclassesExcludingHeadings()) {
      if (permissions.offersMeasureOf(col)) {
        sum.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(col.getIdentifier())
                .type(
                    col.getColumnType().getBaseType() == ColumnType.DECIMAL
                        ? Scalars.GraphQLFloat
                        : GraphQLLong));
        avg.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(col.getIdentifier())
                .type(Scalars.GraphQLFloat));
        any = true;
      }
    }
    if (any) {
      builder
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SqlCubeQuery.SUM_FIELD)
                  .type(sum.build()))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SqlCubeQuery.AVG_FIELD)
                  .type(avg.build()));
    }
  }

  private void createCubeField(
      Column col, Permissions permissions, GraphQLObjectType.Builder builder) {
    Permissions child = cubeChild(col, permissions);
    GraphQLOutputType type =
        switch (permissions.kindAt(col)) {
          case LINK -> child == null ? null : createTableCubeType(col.getRefTable(), child);
          case VALUE -> cubeValueType(col);
          case BIN_DATE -> CUBE_DATE_RANGE;
          case BIN_DATETIME -> CUBE_DATETIME_RANGE;
          case BIN_NUMBER -> cubeNumberRange(col);
          case LABEL -> permissions.isOpen(col) ? cubeLabelType(col) : null;
          case NONE, COUNT, SUM, AVG, EXISTS, RANGE -> null;
        };
    if (type == null) {
      return;
    }
    GraphQLFieldDefinition.Builder field =
        GraphQLFieldDefinition.newFieldDefinition().name(col.getIdentifier()).type(type);
    if (permissions.kindAt(col) == SqlCubeQuery.Kind.LINK) {
      if (isOntology(col)) {
        field.argument(GraphQLArgument.newArgument().name(LEVEL_ARGUMENT).type(Scalars.GraphQLInt));
      }
      field
          .argument(
              GraphQLArgument.newArgument()
                  .name(FILTER_ARGUMENT)
                  .type(getTableFilterInputType(col.getRefTable())))
          .dataFetcher(
              environment ->
                  ((Map<String, Object>) environment.getSource())
                      .get(environment.getField().getResultKey()));
    }
    builder.field(field);
  }

  private static GraphQLOutputType cubeLabelType(Column col) {
    return switch (col.getColumnType().getBaseType()) {
      case INT -> Scalars.GraphQLInt;
      case LONG -> GraphQLLong;
      case DECIMAL -> Scalars.GraphQLFloat;
      case BOOL -> Scalars.GraphQLBoolean;
      default -> Scalars.GraphQLString;
    };
  }

  private static GraphQLOutputType cubeValueType(Column col) {
    return col.getColumnType().getBaseType() == ColumnType.BOOL
            || col.getColumnType().getBaseType() == ColumnType.BOOL_ARRAY
        ? Scalars.GraphQLBoolean
        : Scalars.GraphQLString;
  }

  private static boolean isOntology(Column col) {
    return col.getColumnType() == ColumnType.ONTOLOGY
        || col.getColumnType() == ColumnType.ONTOLOGY_ARRAY;
  }

  private Permissions cubeChild(Column col, Permissions permissions) {
    if (SqlCubeQuery.kindOf(col) != SqlCubeQuery.Kind.LINK
        || col.getRefTable().getPrimaryKeyColumns().isEmpty()) {
      return null;
    }
    return permissions.child(col);
  }

  /** The order by type of a node, or null when the user may order by nothing on it. */
  private GraphQLNamedInputType createTableCubeOrderByInputType(
      TableMetadata table, Permissions permissions) {
    String orderByType = getTableTypeIdentifier(table) + CUBE_ORDERBY_SUFFIX;
    if (!tableCubeOrderByInputTypes.containsKey(orderByType)) {
      tableCubeOrderByInputTypes.put(orderByType, GraphQLTypeReference.typeRef(orderByType));
      GraphQLInputObjectType.Builder builder =
          GraphQLInputObjectType.newInputObject().name(orderByType);
      boolean any = false;
      if (permissions.isExact()) {
        builder.field(
            GraphQLInputObjectField.newInputObjectField()
                .name(SqlCubeQuery.COUNT_FIELD)
                .type(orderByEnum));
        any = true;
      }
      for (Column col : table.getColumnsIncludingSubclassesExcludingHeadings()) {
        any |= createCubeOrderByField(col, permissions, builder);
      }
      if (any) {
        tableCubeOrderByInputTypes.put(orderByType, builder.build());
      } else {
        tableCubeOrderByInputTypes.remove(orderByType);
        return null;
      }
    }
    return tableCubeOrderByInputTypes.get(orderByType);
  }

  private boolean createCubeOrderByField(
      Column col, Permissions permissions, GraphQLInputObjectType.Builder builder) {
    Permissions child = cubeChild(col, permissions);
    GraphQLInputType type =
        switch (permissions.kindAt(col)) {
          case LINK ->
              child == null ? null : createTableCubeOrderByInputType(col.getRefTable(), child);
          case VALUE, BIN_DATE, BIN_DATETIME, BIN_NUMBER -> orderByEnum;
          case LABEL -> permissions.isOpen(col) ? orderByEnum : null;
          case NONE, COUNT, SUM, AVG, EXISTS, RANGE -> null;
        };
    if (type == null) {
      return false;
    }
    builder.field(
        GraphQLInputObjectField.newInputObjectField().name(col.getIdentifier()).type(type));
    return true;
  }

  private DataFetcher<Object> fetcherForCubeField(TableMetadata tableMetadata) {
    Table table = schema.getTable(tableMetadata.getTableName());
    return dataFetchingEnvironment -> {
      Query q = table.cube();
      q.select(
          convertCubeSelection(table.getMetadata(), dataFetchingEnvironment.getSelectionSet()));
      applyCommonArguments(q, table.getMetadata(), dataFetchingEnvironment);
      Integer timeout = dataFetchingEnvironment.getArgument(TIMEOUT);
      if (timeout != null) {
        q.timeout(timeout);
      }
      Object orderBy = dataFetchingEnvironment.getArgument(ORDERBY);
      if (orderBy != null) {
        q.orderBy(convertCubeOrderBy(table.getMetadata(), orderBy));
      }
      Object result = transform(q.retrieveJSON());
      return ((Map<String, Object>) result).get(table.getName() + SqlCubeQuery.CUBE_SUFFIX);
    };
  }

  private SelectColumn[] convertCubeSelection(
      TableMetadata table, DataFetchingFieldSelectionSet selection) {
    Map<String, Column> columnById = new HashMap<>();
    table
        .getColumnsIncludingSubclasses()
        .forEach(column -> columnById.putIfAbsent(column.getIdentifier(), column));
    List<SelectColumn> result = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (SelectedField field : selection.getImmediateFields()) {
      Column column = columnById.get(field.getName());
      boolean isLink = column != null && column.isReference();
      if (!isLink && !seen.add(field.getName())) {
        throw new MolgenisException(
            "Cube failed: field "
                + field.getName()
                + " is selected twice; only a link can be selected under more than one alias");
      }
      if (SqlCubeQuery.COUNT_FIELD.equals(field.getName())
          || SqlCubeQuery.EXISTS_FIELD.equals(field.getName())
          || SqlCubeQuery.RANGE_FIELD.equals(field.getName())) {
        result.add(new SelectColumn(field.getName()));
      } else if (SqlCubeQuery.SUM_FIELD.equals(field.getName())
          || SqlCubeQuery.AVG_FIELD.equals(field.getName())) {
        result.add(new SelectColumn(field.getName(), convertCubeMeasures(columnById, field)));
      } else if (isLink) {
        result.add(convertCubeLink(column, field));
      } else if (column != null) {
        result.add(new SelectColumn(column.getName()));
      }
    }
    return result.toArray(SelectColumn[]::new);
  }

  private SelectColumn convertCubeLink(Column column, SelectedField field) {
    TableMetadata refTable = column.getRefTable();
    SelectColumn link =
        new SelectColumn(column.getName(), convertCubeSelection(refTable, field.getSelectionSet()));
    Map<String, Object> filter = (Map<String, Object>) field.getArguments().get(FILTER_ARGUMENT);
    if (filter != null) {
      link.where(convertMapToFilterArray(refTable, filter));
    }
    link.level((Integer) field.getArguments().get(LEVEL_ARGUMENT));
    if (!field.getResultKey().equals(field.getName())) {
      link.as(field.getResultKey());
    }
    return link;
  }

  private SelectColumn[] convertCubeMeasures(Map<String, Column> columnById, SelectedField field) {
    List<SelectColumn> result = new ArrayList<>();
    for (SelectedField sub : field.getSelectionSet().getImmediateFields()) {
      Column column = columnById.get(sub.getName());
      if (column != null) {
        result.add(new SelectColumn(column.getName()));
      }
    }
    return result.toArray(SelectColumn[]::new);
  }

  private Map<String, Order> convertCubeOrderBy(TableMetadata table, Object orderBy) {
    Map<String, Order> result = new LinkedHashMap<>();
    for (Map<String, Object> entry : (List<Map<String, Object>>) orderBy) {
      flattenCubeOrderBy(table, "", entry, result);
    }
    return result;
  }

  private void flattenCubeOrderBy(
      TableMetadata table, String prefix, Map<String, Object> entry, Map<String, Order> result) {
    for (Map.Entry<String, Object> field : entry.entrySet()) {
      if (field.getValue() instanceof Map) {
        String name = resolveColumnName(table, field.getKey());
        flattenCubeOrderBy(
            table.getColumnByNameIncludingSubclasses(name).getRefTable(),
            prefix + name + ".",
            (Map<String, Object>) field.getValue(),
            result);
      } else if (SqlCubeQuery.COUNT_FIELD.equals(field.getKey())) {
        result.put(prefix + SqlCubeQuery.COUNT_FIELD, (Order) field.getValue());
      } else {
        result.put(prefix + resolveColumnName(table, field.getKey()), (Order) field.getValue());
      }
    }
  }

  private GraphQLNamedOutputType createTableGroupByType(TableMetadata table) {
    String tableGroupByType = getTableTypeIdentifier(table) + "GroupBy";

    if (tableGroupByTypes.containsKey(tableGroupByType)) {
      // add reference in case of self reference
      return tableGroupByTypes.get(tableGroupByType);
    }

    tableGroupByTypes.put(tableGroupByType, GraphQLTypeReference.typeRef(tableGroupByType));

    GraphQLObjectType.Builder groupByBuilder = GraphQLObjectType.newObject().name(tableGroupByType);
    groupByBuilder.field(
        GraphQLFieldDefinition.newFieldDefinition().name("count").type(Scalars.GraphQLInt));
    List<Column> aggCols =
        table.getColumnsIncludingSubclasses().stream()
            .filter(c -> c.getColumnType().isNumericType())
            .toList();
    if (!aggCols.isEmpty()) {
      GraphQLObjectType.Builder sumBuilder =
          GraphQLObjectType.newObject().name(tableGroupByType + "_" + SUM_FIELD);
      for (Column aggCol : aggCols) {
        sumBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(aggCol.getIdentifier())
                .type(graphQLTypeOf(aggCol)));
      }
      groupByBuilder.field(
          GraphQLFieldDefinition.newFieldDefinition().name(SUM_FIELD).type(sumBuilder.build()));
    }

    for (Column column : table.getColumnsIncludingSubclasses()) {
      if (column.isReference()
          && (PermissionEvaluator.canView(schema, table) || column.isOntology())) {
        groupByBuilder.field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(column.getIdentifier())
                .type(createTableObjectType(column.getRefTable())));
      } else if (!column.isReference() && PermissionEvaluator.canView(schema, table)) {
        createTableField(column, groupByBuilder);
      }
    }
    tableGroupByTypes.put(tableGroupByType, groupByBuilder.build());

    return tableGroupByTypes.get(tableGroupByType);
  }

  private GraphQLNamedOutputType createTableAggregationType(TableMetadata table) {
    String tableAggregationType = getTableTypeIdentifier(table) + "Aggregate";

    if (tableAggTypes.containsKey(tableAggregationType)) {
      return tableAggTypes.get(tableAggregationType);
    }

    // put reference in case of self reference
    tableAggTypes.put(tableAggregationType, GraphQLTypeReference.typeRef(tableAggregationType));
    // aggregate type
    GraphQLObjectType.Builder builder = GraphQLObjectType.newObject().name(tableAggregationType);
    if (PermissionEvaluator.canExists(schema, table)) {
      builder.field(
          GraphQLFieldDefinition.newFieldDefinition().name("exists").type(Scalars.GraphQLBoolean));
    }
    if (PermissionEvaluator.canRange(schema, table)) {
      builder.field(
          GraphQLFieldDefinition.newFieldDefinition().name("count").type(Scalars.GraphQLInt));
    }
    if (PermissionEvaluator.canView(schema, table)) {
      List<Column> aggCols =
          table.getColumnsIncludingSubclasses().stream()
              .filter(c -> c.getColumnType().isNumericType())
              .toList();

      if (!aggCols.isEmpty()) {
        GraphQLObjectType.Builder max =
            GraphQLObjectType.newObject().name(tableAggregationType + "_max");
        GraphQLObjectType.Builder min =
            GraphQLObjectType.newObject().name(tableAggregationType + "_min");
        GraphQLObjectType.Builder sum =
            GraphQLObjectType.newObject().name(tableAggregationType + "_sum");
        GraphQLObjectType.Builder avg =
            GraphQLObjectType.newObject().name(tableAggregationType + "_avg");
        for (Column col : aggCols) {
          max.field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(col.getIdentifier())
                  .type(graphQLTypeOf(col)));
          min.field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(col.getIdentifier())
                  .type(graphQLTypeOf(col)));
          avg.field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(col.getIdentifier())
                  .type(Scalars.GraphQLFloat));
          sum.field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(col.getIdentifier())
                  .type(graphQLTypeOf(col)));
        }
        builder
            .field(GraphQLFieldDefinition.newFieldDefinition().name(MAX_FIELD).type(max))
            .field(GraphQLFieldDefinition.newFieldDefinition().name(MIN_FIELD).type(min))
            .field(GraphQLFieldDefinition.newFieldDefinition().name(AVG_FIELD).type(avg))
            .field(GraphQLFieldDefinition.newFieldDefinition().name(SUM_FIELD).type(sum));
      }
    }
    tableAggTypes.put(tableAggregationType, builder.build());

    return tableAggTypes.get(tableAggregationType);
  }

  private GraphQLNamedInputType getTableFilterInputType(TableMetadata table) {
    String tableFilterInputType = getTableTypeIdentifier(table) + FILTER;
    if (!tableFilterInputTypes.containsKey(tableFilterInputType)) {
      // put reference in case of self reference\
      tableFilterInputTypes.put(
          tableFilterInputType, GraphQLTypeReference.typeRef(tableFilterInputType));
      GraphQLInputObjectType.Builder filterBuilder =
          GraphQLInputObjectType.newInputObject().name(tableFilterInputType);
      if (!table.getPrimaryKeyColumns().isEmpty()) {
        filterBuilder
            .field(
                GraphQLInputObjectField.newInputObjectField()
                    .name(FILTER_EQUALS)
                    .type(GraphQLList.list(getPrimaryKeyInput(table)))
                    .build())
            .field(
                GraphQLInputObjectField.newInputObjectField()
                    .name(FILTER_NOT_EQUALS)
                    .type(GraphQLList.list(getPrimaryKeyInput(table)))
                    .build());
      }
      if (TableType.ONTOLOGIES.equals(table.getTableType())) {
        filterBuilder.field(
            GraphQLInputObjectField.newInputObjectField()
                .name(FILTER_MATCH_INCLUDING_CHILDREN)
                .type(GraphQLList.list(Scalars.GraphQLString))
                .build());
        filterBuilder.field(
            GraphQLInputObjectField.newInputObjectField()
                .name(FILTER_MATCH_INCLUDING_PARENTS)
                .type(GraphQLList.list(Scalars.GraphQLString))
                .build());
        filterBuilder.field(
            GraphQLInputObjectField.newInputObjectField()
                .name(FILTER_SEARCH_INCLUDING_PARENTS)
                .type(GraphQLList.list(Scalars.GraphQLString))
                .build());
        filterBuilder.field(
            GraphQLInputObjectField.newInputObjectField()
                .name(FILTER_MATCH_PATH)
                .type(GraphQLList.list(Scalars.GraphQLString))
                .build());
      }
      filterBuilder.field(
          GraphQLInputObjectField.newInputObjectField()
              .name(FILTER_SEARCH)
              .type(Scalars.GraphQLString)
              .build());
      filterBuilder.field(
          GraphQLInputObjectField.newInputObjectField()
              .name(FILTER_OR)
              .type(GraphQLList.list(GraphQLTypeReference.typeRef(tableFilterInputType)))
              .build());
      filterBuilder.field(
          GraphQLInputObjectField.newInputObjectField()
              .name(FILTER_AND)
              .type(GraphQLList.list(GraphQLTypeReference.typeRef(tableFilterInputType)))
              .build());
      for (Column col : table.getColumnsIncludingSubclasses()) {
        if (col.isReference()) {
          filterBuilder.field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(col.getIdentifier())
                  .type(getTableFilterInputType(col.getRefTable()))
                  .build());
          // prefix _is to ensure we can't clash with column named 'is'
          filterBuilder.field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(FILTER_IS_NULL)
                  .type(Scalars.GraphQLBoolean)
                  .build());
          // in case of single primary key we don't need nested filter object
          GraphQLInputType refType =
              col.getReferences().size() == 1
                  ? getGraphQLInputType(col.getReferences().get(0).getPrimitiveType())
                  : getPrimaryKeyInput(table);
          filterBuilder.field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(FILTER_MATCH_ALL)
                  .type(GraphQLList.list(refType))
                  .build());
          filterBuilder.field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(FILTER_MATCH_ANY)
                  .type(GraphQLList.list(refType))
                  .build());
        } else if (col.getColumnType().getOperators().length > 0) {
          filterBuilder.field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(col.getIdentifier())
                  .type(getColumnFilterInputType(col))
                  .build());
        }
      }
      // replace reference with the actual thing
      tableFilterInputTypes.put(tableFilterInputType, filterBuilder.build());
    }
    return tableFilterInputTypes.get(tableFilterInputType);
  }

  private GraphQLNamedInputType createTableOrderByInputType(TableMetadata table) {
    String tableOrderByInputType = getTableTypeIdentifier(table) + ORDERBY;
    if (!tableOrderByInputTypes.containsKey(tableOrderByInputType)) {
      // put reference in case of self reference
      tableOrderByInputTypes.put(
          tableOrderByInputType, GraphQLTypeReference.typeRef(tableOrderByInputType));
      // build the type
      GraphQLInputObjectType.Builder orderByBuilder =
          GraphQLInputObjectType.newInputObject().name(tableOrderByInputType);
      for (Column col : table.getColumnsIncludingSubclasses()) {
        orderByBuilder.field(
            GraphQLInputObjectField.newInputObjectField()
                .name(col.getIdentifier())
                .type(orderByEnum));
      }
      tableOrderByInputTypes.put(tableOrderByInputType, orderByBuilder.build());
    }
    return tableOrderByInputTypes.get(tableOrderByInputType);
  }

  private GraphQLInputObjectType getColumnFilterInputType(Column column) {
    ColumnType type = column.getColumnType();
    // singleton
    if (this.columnFilterInputTypes.get(type) == null) {
      String typeName = type.toString().toLowerCase();
      typeName = typeName.substring(0, 1).toUpperCase() + typeName.substring(1);
      GraphQLInputObjectType.Builder builder =
          GraphQLInputObjectType.newInputObject().name("Molgenis" + typeName + FILTER);
      for (Operator operator : type.getOperators()) {
        if (IS_NULL.equals(operator)) {
          builder.field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(operator.getName())
                  .type(Scalars.GraphQLBoolean));
        } else {
          builder.field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(operator.getName())
                  .type(GraphQLList.list(graphQLTypeOf(column))));
        }
      }
      columnFilterInputTypes.put(type, builder.build());
    }
    return columnFilterInputTypes.get(type);
  }

  private GraphQLScalarType graphQLTypeOf(Column col) {
    switch (col.getColumnType().getBaseType()) {
      case BOOL, BOOL_ARRAY:
        return Scalars.GraphQLBoolean;
      case INT, INT_ARRAY:
        return Scalars.GraphQLInt;
      case LONG, LONG_ARRAY:
        return GraphQLLong;
      case DECIMAL, DECIMAL_ARRAY:
        return Scalars.GraphQLFloat;
      case JSON:
        return GraphQLJsonAsString;
      case DATE,
      DATETIME,
      PERIOD,
      STRING,
      TEXT,
      UUID,
      FILE,
      DATE_ARRAY,
      DATETIME_ARRAY,
      PERIOD_ARRAY,
      STRING_ARRAY,
      TEXT_ARRAY,
      EMAIL_ARRAY,
      HYPERLINK_ARRAY:
      case UUID_ARRAY:
        return Scalars.GraphQLString;
      case REF_ARRAY, REF, REFBACK:
      default:
        throw new UnsupportedOperationException("Type not supported yet: " + col.getColumnType());
    }
  }

  public static FilterBean[] convertMapToFilterArray(
      TableMetadata table, Map<String, Object> filter) {
    List<Filter> subFilters = new ArrayList<>();
    for (Map.Entry<String, Object> entry : filter.entrySet()) {
      if (FILTER_OR.equals(entry.getKey()) || FILTER_AND.equals(entry.getKey())) {
        List<Map<String, Object>> nested = (List<Map<String, Object>>) entry.getValue();
        List<Filter> nestedFilters =
            nested.stream().map(m -> and(convertMapToFilterArray(table, m))).toList();
        if (FILTER_OR.equals(entry.getKey())) {
          subFilters.add(or(nestedFilters.toArray(new Filter[0])));
        } else {
          subFilters.add(and(nestedFilters.toArray(new Filter[0])));
        }
      } else if (FILTER_SEARCH.equals(entry.getKey())) {
        if (entry.getValue() instanceof String && !"".equals(entry.getValue().toString().trim())) {
          subFilters.add(
              f(
                  Operator
                      .TEXT_SEARCH, // might change to trigram search if we learn how to tune for
                  // short terms
                  Arrays.stream(entry.getValue().toString().split(" ")).toArray(String[]::new)));
        }
      } else if (FILTER_EQUALS.equals(entry.getKey())) {
        //  complex filter, should be a list of maps per graphql contract
        if (entry.getValue() != null) {
          subFilters.add(
              or(
                  ((List<Map<String, Object>>) entry.getValue())
                      .stream().map(v -> createKeyFilter(table, v, Operator.EQUALS)).toList()));
        }
      } else if (FILTER_NOT_EQUALS.equals(entry.getKey())) {
        if (entry.getValue() != null) {
          subFilters.add(
              or(
                  ((List<Map<String, Object>>) entry.getValue())
                      .stream().map(v -> createKeyFilter(table, v, Operator.NOT_EQUALS)).toList()));
        }

      } else if (FILTER_MATCH_INCLUDING_CHILDREN.equals(entry.getKey())
          || FILTER_MATCH_INCLUDING_PARENTS.equals(entry.getKey())
          || FILTER_MATCH_PATH.equals(entry.getKey())
          || FILTER_SEARCH_INCLUDING_PARENTS.equals(entry.getKey())
          || FILTER_MATCH_ALL.equals(entry.getKey())) {
        switch (entry.getKey()) {
          case FILTER_MATCH_INCLUDING_CHILDREN ->
              subFilters.add(
                  f(Operator.MATCH_ANY_INCLUDING_CHILDREN, ((List) entry.getValue()).toArray()));
          case FILTER_MATCH_INCLUDING_PARENTS ->
              subFilters.add(
                  f(Operator.MATCH_ANY_INCLUDING_PARENTS, ((List) entry.getValue()).toArray()));
          case FILTER_MATCH_PATH ->
              subFilters.add(f(Operator.MATCH_PATH, ((List) entry.getValue()).toArray()));
          case FILTER_SEARCH_INCLUDING_PARENTS ->
              subFilters.add(
                  f(Operator.SEARCH_INCLUDING_PARENTS, ((List) entry.getValue()).toArray()));
        }
        // skip match all, handled on parent column
      } else {
        // find column by escaped name
        Column c = table.getColumnByIdIncludingSubclasses(entry.getKey());
        if (c == null) {
          throw new GraphqlException(
              "Graphql API error: Column "
                  + entry.getKey()
                  + " unknown in table "
                  + table.getTableName());
        }
        Map remainingOperators = new LinkedHashMap<>((Map) entry.getValue());
        // although nested, this should apply on this level, not sublevel
        if (remainingOperators.containsKey(FILTER_MATCH_INCLUDING_CHILDREN)) {
          subFilters.add(
              f(
                  c.getName(),
                  Operator.MATCH_ANY_INCLUDING_CHILDREN,
                  ((List) remainingOperators.get(FILTER_MATCH_INCLUDING_CHILDREN))
                      .toArray(new String[0])));
          remainingOperators.remove(FILTER_MATCH_INCLUDING_CHILDREN);
        } else if (remainingOperators.containsKey(FILTER_SEARCH_INCLUDING_PARENTS)) {
          subFilters.add(
              f(
                  c.getName(),
                  Operator.SEARCH_INCLUDING_PARENTS,
                  ((List) remainingOperators.get(FILTER_SEARCH_INCLUDING_PARENTS))
                      .toArray(new String[0])));
          remainingOperators.remove(FILTER_SEARCH_INCLUDING_PARENTS);
        } else if (remainingOperators.containsKey(FILTER_MATCH_PATH)) {
          subFilters.add(
              f(
                  c.getName(),
                  Operator.MATCH_PATH,
                  ((List) remainingOperators.get(FILTER_MATCH_PATH)).toArray(new String[0])));
          remainingOperators.remove(FILTER_MATCH_PATH);
        } else if (remainingOperators.containsKey(FILTER_IS_NULL)) {
          subFilters.add(f(c.getName(), IS_NULL, remainingOperators.get(FILTER_IS_NULL)));
          remainingOperators.remove(FILTER_IS_NULL);
        } else if (remainingOperators.containsKey(FILTER_MATCH_ALL)) {
          //  complex filter, should be an list of maps per graphql contract
          if (entry.getValue() != null && c.getReferences().size() > 1) {
            subFilters.add(
                f(
                    c.getName(),
                    Operator.MATCH_ALL,
                    convertToPrimaryKeyRows(
                            c.getRefTable(),
                            (List<Map<String, Object>>) remainingOperators.get(FILTER_MATCH_ALL))
                        .toArray()));
          } else if (entry.getValue() != null) {
            subFilters.add(
                f(
                    c.getName(),
                    Operator.MATCH_ALL,
                    (List<Object>) remainingOperators.get(FILTER_MATCH_ALL)));
          }
          remainingOperators.remove(FILTER_MATCH_ALL);
        }

        if (remainingOperators.isEmpty()) {
          continue;
        }
        if (c.isReference()) {
          subFilters.add(
              f(
                  c.getName(),
                  convertMapToFilterArray(
                      table
                          .getSchema()
                          .getSchemaMetadataProvider()
                          .getSchemaMetadata(c.getRefTable().getSchemaName())
                          .getTableMetadata(c.getRefTableName()),
                      remainingOperators)));
        } else {
          subFilters.add(convertMapToFilter(c.getName(), (Map<String, Object>) entry.getValue()));
        }
      }
    }
    return subFilters.toArray(new FilterBean[0]);
  }

  private static Filter createKeyFilter(
      TableMetadata table, Map<String, Object> map, Operator operator) {
    Objects.requireNonNull(table);
    Objects.requireNonNull(map);
    List<Filter> result = new ArrayList<>();
    for (Map.Entry<String, Object> entry : map.entrySet()) {
      Optional<Column> column = findColumnById(table, entry.getKey());
      if (column.isEmpty()) {
        throw new MolgenisException(
            "Filter " + entry.getKey() + " unknown in table " + table.getIdentifier());
      }
      if (entry.getValue() instanceof Map) {
        result.add(
            f(
                column.get().getName(),
                createKeyFilter(
                    column.get().getRefTable(), (Map<String, Object>) entry.getValue(), operator)));
      } else {
        result.add(f(column.get().getName(), operator, entry.getValue()));
      }
    }
    return and(result);
  }

  private static Filter convertMapToFilter(String name, Map<String, Object> subFilter) {
    int count = 0;
    for (Map.Entry<String, Object> operatorEntry : subFilter.entrySet()) {
      count++;
      if (count > 1) {
        throw new MolgenisException("Can only have one operator, found multiple for " + name);
      }
      Operator op = Operator.fromAbbreviation(operatorEntry.getKey());
      if (operatorEntry.getValue() instanceof List<?> values) {
        // cast selects the List overload of f instead of wrapping the list in varargs
        return f(name, op, (List<Object>) values);
      } else {
        return f(name, op, operatorEntry.getValue());
      }
    }
    return null;
  }

  /** creates a list like List.of(field1,field2, path1, List.of(pathsubfield1), ...) */
  private SelectColumn[] convertMapSelection(
      TableMetadata table, DataFetchingFieldSelectionSet selection) {
    List<SelectColumn> result = new ArrayList<>();
    if (selection == null) {
      return new SelectColumn[0];
    }
    Map<String, Column> columnIdentifierMap =
        table != null
            ? table.getColumnsIncludingSubclasses().stream()
                .collect(
                    Collectors.toMap(
                        Column::getIdentifier,
                        Function.identity(),
                        // might be duplicates from subclass
                        (existing, replacement) -> existing))
            :
            // in case of file table will be empty
            Map.of();
    for (SelectedField s : selection.getFields()) {
      String name = s.getName();

      // Skip nested GraphQL paths like "foo/bar"
      if (s.getQualifiedName().contains("/")) {
        continue;
      }

      List<SelectedField> subFields = s.getSelectionSet().getFields();
      Map<String, Object> args = s.getArguments();
      Column column = columnIdentifierMap.get(name.replaceAll("(_agg|_groupBy)$", ""));

      if (subFields.isEmpty()) {
        // --- Simple leaf field ---
        result.add(new SelectColumn(column != null ? column.getName() : name));

      } else {
        // --- Nested or aggregate field ---
        String suffix =
            name.endsWith("_agg") ? "_agg" : name.endsWith("_groupBy") ? "_groupBy" : "";

        if (column != null) {
          TableMetadata refTable = column.isReference() ? column.getRefTable() : null;

          SelectColumn nested =
              new SelectColumn(
                  column.getName() + suffix, convertMapSelection(refTable, s.getSelectionSet()));

          // --- Handle filters, limits, offsets, orderby ---
          if (args != null && !args.isEmpty()) {
            if (args.containsKey(FILTER_ARGUMENT)) {
              nested.where(
                  convertMapToFilterArray(
                      refTable, (Map<String, Object>) args.get(FILTER_ARGUMENT)));
            }
            if (args.containsKey(LIMIT)) {
              nested.setLimit((int) args.get(LIMIT));
            }
            if (args.containsKey(OFFSET)) {
              nested.setOffset((int) args.get(OFFSET));
            }
            if (args.containsKey(ORDERBY)) {
              TableMetadata orderByTable =
                  column.isReference() ? column.getRefTable() : column.getTable();
              nested.setOrderBy(convertOrderByIdsToNames(orderByTable, args));
            }
          }
          result.add(nested);

        } else if (AGG_FIELDS.contains(name)) {
          // --- Aggregate pseudo-field ---
          result.add(new SelectColumn(name, convertMapSelection(table, s.getSelectionSet())));
        }
      }
    }

    return result.toArray(SelectColumn[]::new);
  }

  private static Optional<Column> findColumnById(TableMetadata aTable, String id) {
    if (aTable != null) {
      return aTable.getColumnsIncludingSubclasses().stream()
          .filter(
              c ->
                  c.getIdentifier().equals(id)
                      || (c.getIdentifier() + "_agg").equals(id)
                      || (c.getIdentifier() + "_groupBy").equals(id))
          .findFirst();
    } else {
      return Optional.empty();
    }
  }

  private DataFetcher fetcherForTableQueryField(TableMetadata tableMetadata) {
    Table table = schema.getTable(tableMetadata.getTableName());
    return dataFetchingEnvironment -> {
      Query q = table.query();
      String fieldName = dataFetchingEnvironment.getField().getName();
      if (fieldName.endsWith("_agg")) {
        q = table.agg();
      } else if (fieldName.endsWith("_groupBy")) {
        q = table.groupBy();
      }
      long step = System.currentTimeMillis();
      q.select(convertMapSelection(table.getMetadata(), dataFetchingEnvironment.getSelectionSet()));
      applyCommonArguments(q, table.getMetadata(), dataFetchingEnvironment);
      if (dataFetchingEnvironment.getArgument(ORDERBY) != null) {
        q.orderBy(
            convertOrderByIdsToNames(table.getMetadata(), dataFetchingEnvironment.getArguments()));
      }
      logger.info("converted graphql to molgenis query in {}ms", System.currentTimeMillis() - step);
      Object result = transform(q.retrieveJSON());
      // bit silly, we have to remove root field here. Some refactoring makes this look nicer
      if (result != null) {
        return ((Map<String, Object>) result).get(fieldName);
      } else {
        return null;
      }
    };
  }

  private void applyCommonArguments(
      Query q, TableMetadata table, DataFetchingEnvironment dataFetchingEnvironment) {
    if (dataFetchingEnvironment.getArgument(FILTER_ARGUMENT) != null) {
      q.where(convertMapToFilterArray(table, dataFetchingEnvironment.getArgument(FILTER_ARGUMENT)));
    }
    Integer limit = dataFetchingEnvironment.getArgument(LIMIT);
    if (limit != null) {
      q.limit(limit);
    }
    Integer offset = dataFetchingEnvironment.getArgument(OFFSET);
    if (offset != null) {
      q.offset(offset);
    }
    String search = dataFetchingEnvironment.getArgument(SEARCH);
    if (search != null && !"".equals(search.trim())) {
      q.search(search);
    }
  }

  private Map<String, Order> convertOrderByIdsToNames(
      TableMetadata aTable, Map<String, Object> args) {
    List<Map<String, Order>> orderByList = (List<Map<String, Order>>) args.get(ORDERBY);
    Map<String, Order> result = new LinkedHashMap<>();
    for (Map<String, Order> orderByEntry : orderByList) {
      orderByEntry.forEach((id, order) -> result.put(resolveColumnName(aTable, id), order));
    }
    return result;
  }

  private String resolveColumnName(TableMetadata table, String id) {
    return findColumnById(table, id)
        .map(Column::getName)
        .orElseThrow(() -> new MolgenisException("Unknown order by column id: " + id));
  }

  private GraphQLFieldDefinition getMutationDefinition(Schema schema, MutationType type) {
    GraphQLFieldDefinition.Builder fieldBuilder =
        GraphQLFieldDefinition.newFieldDefinition()
            .name(type.name().toLowerCase())
            .type(typeForMutationResult)
            .dataFetcher(fetcher(schema, type));
    for (TableMetadata table : schema.getMetadata().getTables()) {
      if (!table.getColumnsIncludingSubclassesExcludingHeadings().isEmpty()) {
        fieldBuilder.argument(
            GraphQLArgument.newArgument()
                .name(table.getIdentifier())
                .type(GraphQLList.list(rowInputType(table))));
      }
    }
    return fieldBuilder.build();
  }

  public GraphQLFieldDefinition insertMutation(Schema schema) {
    return getMutationDefinition(schema, MutationType.INSERT);
  }

  public GraphQLFieldDefinition updateMutation(Schema schema) {
    return getMutationDefinition(schema, MutationType.UPDATE);
  }

  public GraphQLFieldDefinition upsertMutation(Schema schema) {
    return getMutationDefinition(schema, MutationType.SAVE);
  }

  public GraphQLFieldDefinition deleteMutation(Schema schema) {
    GraphQLFieldDefinition.Builder fieldBuilder =
        GraphQLFieldDefinition.newFieldDefinition()
            .name("delete")
            .type(typeForMutationResult)
            .dataFetcher(fetcher(schema, MutationType.DELETE));

    fieldBuilder.argument(
        GraphQLArgument.newArgument().name("strict").type(Scalars.GraphQLBoolean).build());

    for (Table table : schema.getTablesSorted()) {
      // if no pkey is provided, you cannot delete rows
      if (!schema.getMetadata().getTableMetadata(table.getName()).getPrimaryKeys().isEmpty()) {
        fieldBuilder.argument(
            GraphQLArgument.newArgument()
                .name(table.getIdentifier())
                // reuse same input as insert
                .type(
                    GraphQLList.list(
                        GraphQLTypeReference.typeRef(
                            getTableTypeIdentifier(table.getMetadata()) + INPUT))));
      }
    }
    return fieldBuilder.build();
  }

  private DataFetcher fetcher(Schema schema, MutationType mutationType) {
    return environment -> {
      Schema transactionalSchema =
          GraphqlTransactionalMutationStrategy.currentSchema(environment, schema);
      if (transactionalSchema.getMetadata().getTables().stream()
          .noneMatch(t -> environment.getArgument(t.getIdentifier()) != null)) {
        throw new MolgenisException("None or invalid tables provided");
      }

      StringBuilder result = new StringBuilder();
      transactionalSchema
          .getDatabase()
          .tx(
              db -> {
                Schema txSchema = db.getSchema(schema.getName());
                for (Table table : txSchema.getTablesSorted()) {
                  List<Map<String, Object>> rowsAsListOfMaps =
                      environment.getArgument(table.getMetadata().getIdentifier());
                  if (rowsAsListOfMaps == null) {
                    continue;
                  }
                  String tableName = table.getName();
                  List<Row> rows = TypeUtils.convertToRows(table.getMetadata(), rowsAsListOfMaps);
                  result.append(
                      switch (mutationType) {
                        case INSERT ->
                            "inserted %d records to %s%n".formatted(table.insert(rows), tableName);
                        case UPDATE ->
                            "updated %d records to %s%n".formatted(table.update(rows), tableName);
                        case SAVE ->
                            "upserted %d records to %s%n".formatted(table.save(rows), tableName);
                        case DELETE ->
                            "delete %d records from %s%n"
                                .formatted(
                                    table.delete(
                                        rows, environment.getArgumentOrDefault("strict", false)),
                                    tableName);
                      });
                }
              });
      return new GraphqlApiMutationResult(SUCCESS, result.toString());
    };
  }

  private GraphQLNamedInputType rowInputType(TableMetadata table) {
    String rowInputType = getTableTypeIdentifier(table);
    if (rowInputTypes.get(rowInputType) == null) {
      // in case of self reference
      rowInputTypes.put(rowInputType, GraphQLTypeReference.typeRef(rowInputType + INPUT));
      GraphQLInputObjectType.Builder inputBuilder =
          GraphQLInputObjectType.newInputObject().name(rowInputType + INPUT);
      for (Column col : table.getColumnsIncludingSubclassesExcludingHeadings()) {
        GraphQLInputType type;
        if (col.isReference()) {
          if (col.isRef()) {
            type = rowInputType(col.getRefTable());
          } else {
            type = GraphQLList.list(rowInputType(col.getRefTable()));
          }
        } else {
          ColumnType columnType = col.getPrimitiveColumnType();
          type = getGraphQLInputType(columnType);
        }
        inputBuilder.field(
            GraphQLInputObjectField.newInputObjectField().name(col.getIdentifier()).type(type));
      }
      rowInputTypes.put(rowInputType, inputBuilder.build());
    }
    return rowInputTypes.get(rowInputType);
  }

  public GraphQLNamedInputType getPrimaryKeyInput(TableMetadata table) {
    String primaryKeyInput = getTableTypeIdentifier(table) + "PkeyInput";
    if (!refTypes.containsKey(primaryKeyInput)) {
      // in case circular reference
      refTypes.put(primaryKeyInput, GraphQLTypeReference.typeRef(primaryKeyInput));
      GraphQLInputObjectType.Builder refTypeBuilder =
          GraphQLInputObjectType.newInputObject().name(primaryKeyInput);
      for (Column ref : table.getPrimaryKeyColumns()) {
        GraphQLInputType type;
        ColumnType columnType = ref.getColumnType();
        if (ref.isReference()) {
          type = getPrimaryKeyInput(ref.getRefTable());
        } else {
          type = getGraphQLInputType(columnType);
        }
        refTypeBuilder.field(
            GraphQLInputObjectField.newInputObjectField().name(ref.getIdentifier()).type(type));
      }
      refTypes.put(primaryKeyInput, refTypeBuilder.build());
    }
    return refTypes.get(primaryKeyInput);
  }

  private GraphQLInputType getGraphQLInputType(ColumnType columnType) {
    return switch (columnType.getBaseType()) {
      case FILE -> GraphqlCustomTypes.GraphQLFileUpload;
      case BOOL -> Scalars.GraphQLBoolean;
      case INT -> Scalars.GraphQLInt;
      case LONG -> GraphQLLong;
      case DECIMAL -> Scalars.GraphQLFloat;
      case UUID, STRING, TEXT, DATE, DATETIME, PERIOD -> Scalars.GraphQLString;
      case BOOL_ARRAY -> GraphQLList.list(Scalars.GraphQLBoolean);
      case INT_ARRAY -> GraphQLList.list(Scalars.GraphQLInt);
      case LONG_ARRAY -> GraphQLList.list(GraphQLLong);
      case DECIMAL_ARRAY -> GraphQLList.list(Scalars.GraphQLFloat);
      case JSON -> GraphQLJsonAsString;
      case STRING_ARRAY, TEXT_ARRAY, DATE_ARRAY, DATETIME_ARRAY, PERIOD_ARRAY, UUID_ARRAY ->
          GraphQLList.list(Scalars.GraphQLString);
      default ->
          throw new MolgenisException(
              "Internal error: Type " + columnType + " not expected at this place");
    };
  }
}
