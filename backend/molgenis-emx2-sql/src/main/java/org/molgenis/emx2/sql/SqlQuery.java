package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.Operator.*;
import static org.molgenis.emx2.Query.Option.EXCLUDE_MG_COLUMNS;
import static org.molgenis.emx2.Query.Option.INCLUDE_FILE_CONTENTS;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.searchColumnName;
import static org.molgenis.emx2.utils.TypeUtils.*;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jooq.*;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.molgenis.emx2.*;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.utils.TypeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SqlQuery extends QueryBean {

  private static final String REFBACK_PREFIX = "_refback_";
  public static final int AGGREGATE_COUNT_THRESHOLD = 10;
  public static final int AGGREGATE_RANGE_STEPSIZE = 10;
  public static final String COUNT_FIELD = "count";
  public static final String EXISTS_FIELD = "exists";
  public static final String MAX_FIELD = "max";
  public static final String MIN_FIELD = "min";
  public static final String AVG_FIELD = "avg";
  public static final String SUM_FIELD = "_sum";
  public static final String FACET_SUFFIX = "_facet";
  public static final String UNNEST_0 = "UNNEST({0})";

  private static final String QUERY_FAILED = "Query failed: ";

  private static final int STREAMING_ROWS_PER_FETCH = 1000;

  private static final String ANY_SQL = "{0} = ANY ({1})";
  private static final String JSON_AGG_SQL = "jsonb_agg(item)";
  private static final String ROW_TO_JSON_SQL = "to_jsonb(item)";
  private static final String ITEM = "item";
  private static final String FACET_ROWS = "mg_facet_rows";
  private static final String FACET_ROW_TERMS = "mg_facet_row_terms";
  private static final String FACET_ANCESTORS = "mg_facet_ancestors";
  private static final String FACET_COUNTS = "mg_facet_counts";
  private static final String FACET_ROW_ID = "mg_facet_row_id";
  private static final String FACET_TERM = "mg_facet_term";
  private static final String FACET_ANCESTOR = "mg_facet_ancestor";
  private static final String BETWEEN_ERROR_MESSAGE =
      "Operator BETWEEEN a AND b expects even number of parameters to define each pair of a,b. Found: %s";

  private static final Logger logger = LoggerFactory.getLogger(SqlQuery.class);

  private final SqlSchemaMetadata schema;
  private final List<String> tableAliasList = new LinkedList<>();

  public SqlQuery(SqlSchemaMetadata schema, String field) {
    super(field);
    this.schema = schema;
  }

  public SqlQuery(SqlSchemaMetadata schema, String field, SelectColumn[] selection) {
    super(field);
    this.schema = schema;
    this.select(selection);
  }

  /** Create alias that is short enough for postgresql to not complain */
  public String alias(String label) {
    if (!label.contains(SUBSELECT_SEPARATOR)) {
      // we only need aliases for subquery tables
      return label;
    }
    if (!tableAliasList.contains(label)) {
      tableAliasList.add(label);
    }
    return "a" + tableAliasList.indexOf(label);
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    SelectConnectByStep<Record> query = buildRowQuery(options);
    try {
      List<Row> result = new ArrayList<>();
      Result<Record> fetch = query.fetch();
      for (Record r : fetch) {
        result.add(new SqlRow(r));
      }
      return result;
    } catch (Exception e) {
      throw new SqlMolgenisException(QUERY_FAILED, e);
    }
  }

  @Override
  public void streamRows(Consumer<Row> consumer, Option... options) {
    SelectConnectByStep<Record> query = buildRowQuery(options);
    try {
      schema
          .getJooq()
          .transaction(
              config -> {
                query.attach(config);
                try (Cursor<Record> cursor =
                    query.fetchSize(STREAMING_ROWS_PER_FETCH).fetchLazy()) {
                  for (Record r : cursor) {
                    consumer.accept(new SqlRow(r));
                  }
                }
              });
    } catch (MolgenisException e) {
      throw e;
    } catch (Exception e) {
      throw new SqlMolgenisException(QUERY_FAILED, e);
    }
  }

  private SelectConnectByStep<Record> buildRowQuery(Option... options) {
    SelectColumn select = getSelect();
    Filter filter = getFilter();
    String[] searchTerms = getSearchTerms();

    SqlTableMetadata table = schema.getTableMetadata(select.getColumn());
    if (table == null) {
      throw new MolgenisException(
          "Query failed: Field "
              + select.getColumn()
              + " unknown for retrieve rows in schema "
              + schema.getName());
    }
    checkHasViewPermission(table);
    String tableAlias = "root-" + table.getTableName();

    // if empty selection, we will add the default selection here, incl File and Refback
    // will generally be all you need
    if (select.getColumnNames().isEmpty()) {
      for (Column c :
          table.getColumns().stream()
              .filter(
                  column ->
                      Arrays.stream(options).noneMatch(option -> option == EXCLUDE_MG_COLUMNS)
                          || !column.getName().startsWith("mg_"))
              .toList()) {
        if (c.isFile()) {
          if (Arrays.stream(options).anyMatch(option -> option == INCLUDE_FILE_CONTENTS)) {
            select.subselect(
                s(
                    c.getName(),
                    s("id"),
                    s("contents"),
                    s("filename"),
                    s("size"),
                    s("mimetype"),
                    s("extension")));
          } else {
            select.subselect(
                s(c.getName(), s("id"), s("filename"), s("size"), s("mimetype"), s("extension")));
          }
        } else if (c.isReference()) {
          select.subselect(getRefPrimaryKeySubselect(c));
        } else if (!c.isHeading()) {
          select.select(c.getName());
        }
      }
    }

    // we don't accept '.' notation in query select anymore
    else {
      if (select.getColumnNames().stream().anyMatch(name -> name.contains("."))) {
        throw new MolgenisException(
            "select columns cannot contain dot. Use subselects. Error: "
                + select.getColumnNames().stream()
                    .filter(name -> name.contains("."))
                    .collect(Collectors.joining(",")));
      }
    }

    // basequery
    SelectJoinStep<Record> from =
        table
            .getJooq()
            .select(rowSelectFields(table, tableAlias, select))
            .from(tableWithInheritanceJoin(table).as(alias(tableAlias)));

    // joins, only filtered tables
    from = refJoins(table, tableAlias, from, filter, select, new ArrayList<>());

    // where
    Condition condition = whereConditions(table, tableAlias, filter, searchTerms);
    SelectConnectByStep<Record> where = condition != null ? from.where(condition) : from;
    SelectConnectByStep<Record> query = limitOffsetOrderBy(table, select, where);
    if (logger.isInfoEnabled()) {
      logger.info(query.getSQL(ParamType.INLINED));
    }
    return query;
  }

  private SelectColumn getRefPrimaryKeySubselect(Column c) {
    List<SelectColumn> result = new ArrayList<>();
    c.getRefTable()
        .getPrimaryKeyColumns()
        .forEach(
            key -> {
              if (key.isReference()) {
                result.add(s(key.getName(), getRefPrimaryKeySubselect(key)));
              } else {
                result.add(s(key.getName()));
              }
            });
    return s(c.getName(), result.toArray(SelectColumn[]::new));
  }

  private void checkHasViewPermission(SqlTableMetadata table) {
    if (!PermissionEvaluator.canView(getSchema(), table)) {
      throw new MolgenisException(
          "Cannot retrieve rows: requires VIEWER permission for table: " + table.getTableName());
    }
  }

  private List<Field<?>> rowSelectFields(
      TableMetadata table, String tableAlias, SelectColumn selection) {

    List<Field<?>> fields = new ArrayList<>();
    for (SelectColumn select : selection.getSubselect()) {
      Column column = getColumnByName(table, select.getColumn());
      if (column.isFile()) {
        // check what they want to get, contents, mimetype, size, filename and/or extension
        if (select.getSubselect().isEmpty() || select.has("id")) {
          fields.add(field(name(alias(tableAlias), column.getName())));
        }
        if (select.has("contents")) {
          fields.add(field(name(alias(tableAlias), column.getName() + FILE_CONTENTS)));
        }
        if (select.has("size")) {
          fields.add(field(name(alias(tableAlias), column.getName() + FILE_SIZE)));
        }
        if (select.has("mimetype")) {
          fields.add(field(name(alias(tableAlias), column.getName() + FILE_MIMETYPE)));
        }
        if (select.has("filename")) {
          fields.add(field(name(alias(tableAlias), column.getName() + FILE_FILENAME)));
        }
        if (select.has("extension")) {
          fields.add(field(name(alias(tableAlias), column.getName() + FILE_EXTENSION)));
        }
      } else if (column.isRef() || column.isRefArray()) {
        checkNotExpandedBeyondPkey(select, column);
        fields.addAll(
            column.getReferences().stream()
                .map(ref -> field(name(alias(tableAlias), ref.getColumnName())))
                .toList());
      } else if (column.isRefback()) {
        checkNotExpandedBeyondPkey(select, column);
        // will come from refJoin table
        fields.addAll(
            column.getReferences().stream()
                .map(
                    ref ->
                        field(
                            name(
                                alias(tableAlias + "-refbackjoin-" + column.getName()),
                                ref.getColumnName())))
                .toList());
      } else if (!column.isHeading()) {
        fields.add(field(name(alias(tableAlias), column.getName()), column.getJooqType()));
      }
    }
    return fields;
  }

  private static void checkNotExpandedBeyondPkey(SelectColumn select, Column column) {
    select
        .getSubselect()
        .forEach(
            subselect -> {
              if (!column.getRefTable().getPrimaryKeys().contains(subselect.getColumn())) {
                throw new MolgenisException(
                    "Row subselect can only contain primary keys. Found: " + subselect.getColumn());
              }
            });
  }

  private Field<String> intervalField(String tableAlias, Column column) {
    Field<?> intervalField = field(name(alias(tableAlias), column.getName()));
    Field<String> functionCallField =
        function("\"MOLGENIS\".interval_to_iso8601", String.class, intervalField);
    return functionCallField.as(name(column.getIdentifier()));
  }

  private Field<String[]> intervalFieldArray(String tableAlias, Column column) {
    Field<?> intervalField = field(name(alias(tableAlias), column.getName()));
    Field<String[]> functionCallField =
        function("\"MOLGENIS\".interval_array_to_iso8601", String[].class, intervalField);
    return functionCallField.as(name(column.getIdentifier()));
  }

  @Override
  public String retrieveJSON() {
    SelectColumn select = getSelect();
    List<Field<?>> fields = new ArrayList<>();
    DSLContext sql = schema.getJooq();

    // get the table from root select
    SqlTableMetadata table = schema.getTableMetadata(select.getColumn());
    if (table == null && select.getColumn().endsWith("_agg")) {
      table =
          schema.getTableMetadata(select.getColumn().substring(0, select.getColumn().length() - 4));
    } else if (table == null && select.getColumn().endsWith("_groupBy")) {
      table =
          schema.getTableMetadata(select.getColumn().substring(0, select.getColumn().length() - 8));
    } else if (table == null && select.getColumn().endsWith(FACET_SUFFIX)) {
      table =
          schema.getTableMetadata(
              select.getColumn().substring(0, select.getColumn().length() - FACET_SUFFIX.length()));
    }
    if (table == null) {
      throw new MolgenisException(
          "RetrieveJSON failed: Field "
              + select.getColumn()
              + " unknown for JSON queries in schema "
              + schema.getName());
    }
    String tableAlias = "gql_" + table.getTableName();
    if (select.getColumn().endsWith("_agg")) {
      fields.add(
          jsonAggregateSelect(table, null, tableAlias, select, getFilter(), getSearchTerms())
              .as(convertToPascalCase(select.getColumn())));
    } else if (select.getColumn().endsWith("_groupBy")) {
      fields.add(
          jsonGroupBySelect(table, null, tableAlias, select, getFilter(), getSearchTerms())
              .as(convertToPascalCase(select.getColumn())));
    } else if (select.getColumn().endsWith(FACET_SUFFIX)) {
      fields.add(
          jsonFacetSelect(table, select, getFilter(), getSearchTerms())
              .as(convertToPascalCase(select.getColumn())));
    } else {
      // select all on root level as default
      if (select.getSubselect().isEmpty()) {
        for (Column c : table.getColumns()) {
          if (!c.isHeading()) {
            select.select(c.getName());
          }
        }
      }
      fields.add(
          jsonSubselect(table, null, tableAlias, select, getFilter(), getSearchTerms())
              .as(name(convertToPascalCase(select.getColumn()))));
    }

    // asemble final query
    SelectJoinStep<Record1<Object>> query =
        sql.select(field(ROW_TO_JSON_SQL)).from(table(sql.select(fields)).as(ITEM));

    long start = System.currentTimeMillis();
    String result = query.fetchOne().get(0, String.class);
    if (logger.isInfoEnabled()) {
      logger.info(
          "query in {}ms: {}", System.currentTimeMillis() - start, query.getSQL(ParamType.INLINED));
    }
    return result;
  }

  private Field<?> jsonSubselect(
      SqlTableMetadata table,
      Column parentColumn,
      String tableAlias,
      SelectColumn select,
      Filter filters,
      String[] searchTerms) {
    checkHasViewPermission(table);
    String subAlias = tableAlias + (parentColumn != null ? "-" + parentColumn.getName() : "");
    Collection<Field<?>> selection = jsonSubselectFields(table, subAlias, select);
    return jsonField(
        table, parentColumn, tableAlias, select, filters, searchTerms, subAlias, selection);
  }

  private Field<?> jsonField(
      SqlTableMetadata table,
      Column column,
      String tableAlias,
      SelectColumn select,
      Filter filters,
      String[] searchTerms,
      String subAlias,
      Collection<Field<?>> selection) {
    DSLContext jooq = table.getJooq();

    // query without all nested joins for the json
    // note: another optimization would be to only include fields needed instead of asterisk
    SelectConnectByStep<Record> filterQuery =
        jsonFilterQuery(
            table, List.of(asterisk()), column, tableAlias, subAlias, filters, searchTerms);
    filterQuery = limitOffsetOrderBy(table, select, filterQuery);

    // use filtered/sorted/limited/offsetted to produce json including only the joins needed
    SelectConnectByStep<Record> from =
        jooq.select(selection).from(filterQuery.asTable(alias(subAlias)));

    // agg
    String agg =
        select.getColumn().endsWith("_agg")
                || select.getColumn().endsWith("_groupBy")
                || column != null && column.isRef() && !column.isArray()
            ? ROW_TO_JSON_SQL
            : JSON_AGG_SQL;

    return field(jooq.select(field(agg)).from(from.asTable(ITEM)));
  }

  // overload for backwards compatibility with other uses of this part
  private SelectConditionStep<Record> jsonFilterQuery(
      SqlTableMetadata table,
      Column column,
      String tableAlias,
      String subAlias,
      Filter filters,
      String[] searchTerms) {
    return jsonFilterQuery(
        table,
        table.getPrimaryKeyFields().stream().map(f -> (SelectFieldOrAsterisk) f).toList(),
        column,
        tableAlias,
        subAlias,
        filters,
        searchTerms);
  }

  private SelectConditionStep<Record> jsonFilterQuery(
      SqlTableMetadata table,
      List<SelectFieldOrAsterisk> selection,
      Column column,
      String tableAlias,
      String subAlias,
      Filter filters,
      String[] searchTerms) {

    String filterAlias = subAlias + "_filter";

    List<Condition> conditions = new ArrayList<>();
    if (filters != null) {
      conditions.addAll(
          // column should be null when nesting (is only used for refJoinCondition)
          jsonFilterQueryConditions(table, null, tableAlias, filterAlias, filters, searchTerms));
    }
    if (searchTerms.length > 0) {
      conditions.add(jsonSearchConditions(table, filterAlias, searchTerms));
    }
    if (column != null) {
      conditions.add(refJoinCondition(column, tableAlias, filterAlias));
    }

    // create the subquery
    if (!conditions.isEmpty()) {
      return table
          .getJooq()
          .select(selection)
          .from(tableWithInheritanceJoin(table).as(alias(filterAlias)))
          .where(conditions);
    } else {
      return (SelectConditionStep<Record>)
          table
              .getJooq()
              .select(selection)
              .from(tableWithInheritanceJoin(table).as(alias(filterAlias)));
    }
  }

  private List<Condition> jsonFilterQueryConditions(
      SqlTableMetadata table,
      Column column,
      String tableAlias,
      String subAlias,
      Filter filters,
      String[] searchTerms) {
    List<Condition> conditions = new ArrayList<>();
    if (filters != null) {
      for (Filter f : filters.getSubfilters()) {
        if (f == null) {
          continue;
        }

        if (f.getOperator() != null) {
          conditions.add(
              jsonFilterQueryConditions(table, column, tableAlias, subAlias, searchTerms, f));
        } else {
          // nested query
          Column c = getColumnByName(table, f.getColumn());
          SelectSelectStep subQuery =
              (SelectSelectStep<?>)
                  jsonFilterQuery(
                      (SqlTableMetadata) c.getRefTable(),
                      column,
                      tableAlias,
                      subAlias,
                      f,
                      new String[0]);
          conditions.add(whereColumnInSubquery(c, subQuery));
        }
      }
    }
    return conditions;
  }

  private Condition jsonFilterQueryConditions(
      SqlTableMetadata table,
      Column column,
      String tableAlias,
      String subAlias,
      String[] searchTerms,
      Filter filter) {
    if (filter.getOperator() != null) {
      switch (filter.getOperator()) {
        case OR:
          return or(
              jsonFilterQueryConditions(table, column, tableAlias, subAlias, filter, searchTerms));
        case AND:
          return and(
              jsonFilterQueryConditions(table, column, tableAlias, subAlias, filter, searchTerms));
        case TRIGRAM_SEARCH, TEXT_SEARCH:
          return jsonSearchConditions(table, subAlias, toStringArray(filter.getValues()));
        case MATCH_ANY_INCLUDING_PARENTS,
        MATCH_PATH,
        MATCH_ALL,
        MATCH_ANY_INCLUDING_CHILDREN,
        SEARCH_INCLUDING_PARENTS:
          // check for table level filter for ontologies (weird getColumn), apply to "name" columm
          if (filter.getOperator().getName().equals(filter.getColumn())) {
            return whereColumnOperator(
                subAlias,
                // use the table itself
                new Column("name")
                    .setType(ColumnType.ONTOLOGY)
                    .setRefSchemaName(table.getSchemaName())
                    .setRefTable(table.getTableName()),
                filter.getOperator(),
                filter.getValues());
          }
        // fall through to default
        default:
          // then it must be a column filter
          return whereColumnOperator(
              subAlias,
              getColumnByName(table, filter.getColumn()),
              filter.getOperator(),
              filter.getValues());
      }
    }
    throw new MolgenisException("Unkown exception");
  }

  private Condition jsonSearchConditions(
      SqlTableMetadata table, String subAlias, String[] searchTerms) {
    // create search
    List<Condition> searchCondition = new ArrayList<>();
    for (String term : searchTerms) {
      List<Condition> search = new ArrayList<>();
      search.add(
          field(name(alias(subAlias), searchColumnName(table.getTableName())))
              .likeIgnoreCase("%" + term + "%"));
      // also search in ontology tables linked to current table
      table.getColumns().stream()
          .filter(Column::isOntology)
          .forEach(
              ontologyColumn -> {
                Table<Record> ontologyTable = ontologyColumn.getRefTable().getJooqTable();
                if (ontologyColumn.isArray()) {
                  // include if array overlap between ontology table and our selected values in our
                  // ref_array
                  search.add(
                      condition(
                          "{0} && ARRAY({1})",
                          ontologyColumn.getJooqField(),
                          DSL.select(field("name"))
                              .from(ontologyTable)
                              .where(
                                  field(
                                          name(
                                              ontologyTable.getName(),
                                              searchColumnName(ontologyTable.getName())))
                                      .likeIgnoreCase("%" + term + "%"))));
                } else {
                  // include if our ref is in the ontology terms list that would be found given our
                  // search terms
                  search.add(
                      ontologyColumn
                          .getJooqField()
                          .in(
                              DSL.select(field("name"))
                                  .from(ontologyTable)
                                  .where(
                                      field(
                                              name(
                                                  ontologyTable.getName(),
                                                  searchColumnName(ontologyTable.getName())))
                                          .likeIgnoreCase("%" + term + "%"))));
                }
              });

      TableMetadata parent = table.getInheritedTable();
      while (parent != null) {
        search.add(
            field(name(alias(subAlias), searchColumnName(parent.getTableName())))
                .likeIgnoreCase("%" + term + "%"));
        parent = parent.getInheritedTable();
      }
      searchCondition.add(or(search));
    }
    return and(searchCondition);
  }

  private Collection<Field<?>> jsonSubselectFields(
      TableMetadata table, String tableAlias, SelectColumn selection) {
    List<Field<?>> fields = new ArrayList<>();

    // if no subselect, we will select primary keys
    if (selection.getSubselect().isEmpty()) {
      selection =
          s(
              selection.getColumn(),
              table.getPrimaryKeyColumns().stream()
                  .map(key -> s(key.getName()))
                  .toArray(SelectColumn[]::new));
    }

    for (SelectColumn select : selection.getSubselect()) {
      Column column =
          select.getColumn().endsWith("_agg") || select.getColumn().endsWith("_groupBy")
              ? getColumnByName(
                  table, select.getColumn().replace("_agg", "").replace("_groupBy", ""))
              : getColumnByName(table, select.getColumn());

      // add the fields, using subselects for references
      if (column.isFile()) {
        fields.add(jsonFileField((SqlTableMetadata) table, tableAlias, select, column));
      } else if (column.isReference() && select.getColumn().endsWith("_agg")) {
        // aggregation subselect
        fields.add(
            jsonAggregateSelect(
                    (SqlTableMetadata) column.getRefTable(),
                    column,
                    tableAlias,
                    select,
                    select.getFilter(),
                    new String[0])
                .as(convertToCamelCase(select.getColumn())));
      } else if (column.isReference() && select.getColumn().endsWith("_groupBy")) {
        // aggregation subselect
        fields.add(
            jsonGroupBySelect(
                    (SqlTableMetadata) column.getRefTable(),
                    column,
                    tableAlias,
                    select,
                    select.getFilter(),
                    new String[0])
                .as(convertToCamelCase(select.getColumn())));
      } else if (column.isReference()) {
        // normal subselect
        fields.add(
            jsonSubselect(
                    (SqlTableMetadata) column.getRefTable(),
                    column,
                    tableAlias,
                    select,
                    select.getFilter(),
                    new String[0])
                .as(name(convertToCamelCase(select.getColumn()))));
      } else if (column.isHeading()) {
        // Ignore headings, not part of rows. Fixme: must ignore to allow JSON subqueries, but
        // unsure if this can cause any problems elsewhere.
      } else if (column.getJooqType().getSQLDataType() == SQLDataType.INTERVAL) {
        fields.add(intervalField(tableAlias, column));
      } else if (column.getColumnType().getBaseType() == ColumnType.PERIOD_ARRAY) {
        fields.add(intervalFieldArray(tableAlias, column));
      } else {
        // primitive fields
        fields.add(
            field(name(alias(tableAlias), column.getName())).as(name(column.getIdentifier())));
      }
    }
    return fields;
  }

  private Field<Object> jsonFileField(
      SqlTableMetadata table, String tableAlias, SelectColumn select, Column column) {
    DSLContext jooq = table.getJooq();
    List<Field<?>> subFields = new ArrayList<>();
    for (String ext :
        new String[] {"id", "contents", "size", "filename", "extension", "mimetype", "url"}) {
      if (select.has(ext)) {
        if ("id".equals(ext)) {
          subFields.add(field(name(alias(tableAlias), column.getName())).as(ext));
        } else if ("url".equals(ext)) {
          subFields.add(
              field(
                      "'/"
                          + table.getSchemaName()
                          + "/api/file/"
                          + table.getTableName()
                          + "/"
                          + column.getName()
                          + "/' || {0}",
                      field(name(alias(tableAlias), column.getName())))
                  .as(ext));
        } else {
          subFields.add(field(name(alias(tableAlias), column.getName() + "_" + ext)).as(ext));
        }
      }
    }
    return field(
            "case when {0} is null then null else {1} end",
            field(name(alias(tableAlias), column.getName())),
            field(jooq.select(field(ROW_TO_JSON_SQL)).from(jooq.select(subFields).asTable(ITEM))))
        .as(column.getIdentifier());
  }

  private Field<?> jsonAggregateSelect(
      SqlTableMetadata table,
      Column column,
      String tableAlias,
      SelectColumn select,
      Filter filters,
      String[] searchTerms) {
    String subAlias = tableAlias + (column != null ? "-" + column.getName() : "");
    List<Field<?>> fields = new ArrayList<>();
    for (SelectColumn field : select.getSubselect()) {
      if (COUNT_FIELD.equals(field.getColumn())) {
        fields.add(getCountField(table).as(COUNT_FIELD));
      } else if (EXISTS_FIELD.equals(field.getColumn())) {
        if (PermissionEvaluator.canExists(getSchema(), table)) {
          fields.add(field("COUNT(*) > 0").as(EXISTS_FIELD));
        }
      } else if (List.of(MAX_FIELD, MIN_FIELD, AVG_FIELD, SUM_FIELD).contains(field.getColumn())) {
        checkHasViewPermission(table);
        List<JSONEntry<?>> result = new ArrayList<>();
        for (SelectColumn sub : field.getSubselect()) {
          Column c = getColumnByName(table, sub.getColumn());
          switch (field.getColumn()) {
            case MAX_FIELD ->
                result.add(
                    key(c.getIdentifier()).value(max(field(name(alias(subAlias), c.getName())))));
            case MIN_FIELD ->
                result.add(
                    key(c.getIdentifier()).value(min(field(name(alias(subAlias), c.getName())))));
            case AVG_FIELD ->
                result.add(
                    key(c.getIdentifier())
                        .value(avg(field(name(alias(subAlias), c.getName()), c.getJooqType()))));
            case SUM_FIELD ->
                result.add(
                    key(c.getIdentifier())
                        .value(sum(field(name(alias(subAlias), c.getName()), c.getJooqType()))));
            default ->
                throw new MolgenisException(
                    "Unknown aggregate type provided: " + field.getColumn());
          }
        }
        fields.add(jsonObject(result.toArray(new JSONEntry[0])).as(field.getColumn()));
      }
    }
    return jsonField(table, column, tableAlias, select, filters, searchTerms, subAlias, fields);
  }

  private Field<Integer> getCountField(SqlTableMetadata table) {
    return switch (PermissionEvaluator.getAggregateLevel(getSchema(), table)) {
      case COUNT -> count();
      case AGGREGATOR -> field("GREATEST(COUNT(*),{0})", Integer.class, AGGREGATE_COUNT_THRESHOLD);
      case RANGE ->
          field("CEIL(COUNT(*)::numeric / {0}) * {0}", Integer.class, AGGREGATE_RANGE_STEPSIZE);
      default -> throw new MolgenisException("Need permission >= RANGE to perform count queries");
    };
  }

  private Field<Object> jsonGroupBySelect(
      SqlTableMetadata table,
      Column column,
      String tableAlias,
      SelectColumn groupBy,
      Filter filter,
      String[] searchTerms) {
    DSLContext jooq = table.getJooq();
    String subAlias = tableAlias + (column != null ? "-" + column.getName() : "");

    if (!PermissionEvaluator.canCount(getSchema(), table)) {
      throw new MolgenisException(
          "Need permission >= COUNT to perform group by queries on table: " + table.getTableName());
    }

    if (groupBy.getSubselect(COUNT_FIELD) == null && groupBy.getSubselect(SUM_FIELD) == null) {
      throw new MolgenisException("COUNT or SUM is required when using group by");
    }

    // filter conditions
    Condition condition = null;
    if (filter != null || searchTerms.length > 1) {
      condition =
          row(table.getPrimaryKeyFields())
              .in(jsonFilterQuery(table, column, tableAlias, subAlias, filter, searchTerms));
    }

    Set<Field> aggregationFields = new HashSet<>(); // sum(x), count, etc
    Set<Field> groupByFields = new HashSet<>(); // name, ref{otherName}, etc
    Set<Field> nonArraySourceFields = new HashSet<>(); // xo x, name, except those from ref_array
    List<SelectConnectByStep> refArraySubqueries = new ArrayList<>(); // for the ref_array columns

    for (SelectColumn field : groupBy.getSubselect()) {
      if (COUNT_FIELD.equals(field.getColumn())) {
        aggregationFields.add(getCountField(table).as(COUNT_FIELD));
      } else if (SUM_FIELD.equals(field.getColumn())) {
        List sumFields = new ArrayList<>();
        // sum precision depends on count
        field
            .getSubselect()
            .forEach(
                sub -> {
                  Column col = getColumnByName(table, sub.getColumn());
                  sumFields.add(
                      key(col.getIdentifier())
                          .value(
                              field(
                                  "SUM({0})",
                                  field(name(alias(subAlias), col.getName())),
                                  AGGREGATE_COUNT_THRESHOLD)));
                  nonArraySourceFields.add(col.getJooqField());
                });
        aggregationFields.add(jsonObject(sumFields).as(field.getColumn()));
      } else {
        Column col = getColumnByName(table, field.getColumn());
        if (!col.isOntology()) {
          checkHasViewPermission(table);
        }
        String subQueryAlias = tableAlias + "_" + col.getIdentifier();
        // in case of 'ref' we need a subselect
        if (col.isReference()) {
          Column copy = new Column(col.getTable(), col);
          copy.setType(ColumnType.REF); // ref_array should be treated as ref
          groupByFields.add(
              jsonSubselect(
                      (SqlTableMetadata) copy.getRefTable(),
                      copy,
                      tableAlias,
                      field,
                      field.getFilter(),
                      new String[0])
                  .as(convertToCamelCase(field.getColumn())));
        } else {
          groupByFields.add(col.getJooqField().as(convertToCamelCase(field.getColumn())));
        }

        if (col.isRef() || !col.isArray()) {
          nonArraySourceFields.addAll(col.getCompositeFields());
        } else if (col.isRefback()) {
          // convert so it looks like a ref_array
          Set<Field> subselectFields = new HashSet<>();
          if (col.getRefBackColumn().isRefArray()) {
            subselectFields.addAll(
                col.getRefBackColumn().getReferences().stream()
                    .map(
                        ref ->
                            field(UNNEST_0, name(ref.getColumnName()))
                                .as(ref.getReferencedColumnName()))
                    .toList());
          } else {
            subselectFields.addAll(
                col.getRefBackColumn().getReferences().stream()
                    .map(ref -> field(name(ref.getColumnName())).as(ref.getReferencedColumnName()))
                    .toList());
          }
          subselectFields.addAll(
              col.getReferences().stream()
                  .map(ref -> field(name(ref.getReferencedColumnName())).as(ref.getColumnName()))
                  .toList());

          refArraySubqueries.add(
              jooq.select(asterisk())
                  .from(
                      jooq.select(subselectFields)
                          .from(
                              tableWithInheritanceJoin(col.getRefTable())
                                  .as(alias(subQueryAlias)))));
        } else {
          // must be array or ref_array
          // need subquery to unnest ref_array fields
          Set<Field> subselectFields = new HashSet<>();
          subselectFields.addAll(table.getPrimaryKeyFields());
          for (Field compositeField : col.getCompositeFields()) {
            subselectFields.add(field(UNNEST_0, compositeField).as(compositeField.getName()));
          }
          refArraySubqueries.add(
              jooq.select(subselectFields)
                  .from(tableWithInheritanceJoin(table).as(alias(subQueryAlias))));
        }
      }
    }

    // create source query for the sourceColumns
    nonArraySourceFields.addAll(table.getPrimaryKeyFields());
    SelectJoinStep<Record> sourceQuery =
        jooq.select(asterisk())
            .from(
                jooq.select(nonArraySourceFields)
                    .from(tableWithInheritanceJoin(table))
                    .where(condition));
    for (SelectConnectByStep unnestQuery : refArraySubqueries) {
      // joining on primary key in natural join
      sourceQuery = sourceQuery.naturalLeftOuterJoin(unnestQuery);
    }

    // sort by groupBy fields to make deterministic
    final List<OrderField<?>> orderByFields = new ArrayList<>();
    groupByFields.forEach(field -> orderByFields.add(field.asc().nullsLast()));

    // aggregate into one field
    List<Field> selectFields = new ArrayList<>();
    selectFields.addAll(aggregationFields);
    selectFields.addAll(groupByFields);
    return field(
            jooq.select(field(JSON_AGG_SQL))
                .from(
                    jooq.select(selectFields)
                        .from(sourceQuery.asTable(name(tableAlias)))
                        .groupBy(groupByFields)
                        .orderBy(orderByFields)
                        .asTable(ITEM)))
        .as(convertToCamelCase(groupBy.getColumn()));
  }

  /**
   * Counts, in one statement, the rows per ontology term or referenced row that is used in any of
   * the selected paths. A row counts at most once per option, and for ontologies also for all
   * ancestors of its terms. The count of an option equals the count of the same query with that
   * option added to the filter at the selected path, so filters nested along the path apply to the
   * same referenced row that holds the option.
   */
  private Field<?> jsonFacetSelect(
      SqlTableMetadata table, SelectColumn select, Filter filter, String[] searchTerms) {
    if (!PermissionEvaluator.canCount(getSchema(), table)) {
      throw new MolgenisException(
          "Need permission >= COUNT to perform facet queries on table: " + table.getTableName());
    }
    List<List<Column>> paths = getFacetPaths(table, select);
    Column facetColumn = getFacetColumn(paths);
    boolean isOntology = facetColumn.isOntology();

    Field<Long> rowId = field(name(FACET_ROW_ID), Long.class);
    Field<String> term = field(name(FACET_TERM), String.class);
    Field<String> ancestor = field(name(FACET_ANCESTOR), String.class);
    Field<String> parent = field(name(ITEM, "parent"), String.class);
    Field<?> key = field(name(ITEM, facetColumn.getReferences().get(0).getReferencedColumnName()));
    Table<Record> optionTable = facetColumn.getRefTable().getJooqTable().as(ITEM);

    CommonTableExpression<?> rows =
        name(FACET_ROWS).as(facetRowsSelect(table, paths, filter, searchTerms));
    CommonTableExpression<?> rowTerms =
        name(FACET_ROW_TERMS)
            .as(
                paths.stream()
                    .map(path -> facetPathSelect(path, filter))
                    .reduce(Select::union)
                    .orElseThrow());
    CommonTableExpression<?> ancestors =
        name(FACET_ANCESTORS)
            .fields(FACET_TERM, FACET_ANCESTOR)
            .as(
                selectDistinct(term, term)
                    .from(name(FACET_ROW_TERMS))
                    .union(
                        DSL.select(term, parent.cast(SQLDataType.VARCHAR))
                            .from(name(FACET_ANCESTORS))
                            .join(optionTable)
                            .on(field(name(ITEM, "name"), String.class).eq(ancestor))
                            .where(parent.isNotNull())));
    CommonTableExpression<?> counts =
        name(FACET_COUNTS)
            .as(
                isOntology
                    ? DSL.select(ancestor, count().as(COUNT_FIELD))
                        .from(
                            selectDistinct(rowId, ancestor)
                                .from(name(FACET_ROW_TERMS))
                                .join(name(FACET_ANCESTORS))
                                .using(term))
                        .groupBy(ancestor)
                    : DSL.select(term.as(FACET_ANCESTOR), count().as(COUNT_FIELD))
                        .from(name(FACET_ROW_TERMS))
                        .groupBy(term));
    List<CommonTableExpression<?>> expressions =
        isOntology ? List.of(rows, rowTerms, ancestors, counts) : List.of(rows, rowTerms, counts);
    Field<String> none = castNull(SQLDataType.VARCHAR);

    Table<?> options =
        DSL.select(
                key.cast(SQLDataType.VARCHAR).as("name"),
                (isOntology ? field(name(ITEM, "label")) : none).as("label"),
                (isOntology ? field(name(ITEM, "definition")) : none).as("definition"),
                (isOntology ? parent : none).as("parent"),
                field(name(FACET_COUNTS, COUNT_FIELD)))
            .from(name(FACET_COUNTS))
            .join(optionTable)
            .on(key.cast(SQLDataType.VARCHAR).eq(ancestor))
            .orderBy(
                isOntology
                    ? List.of(field(name(ITEM, "order")).asc().nullsLast(), key.asc())
                    : List.of(key.asc()))
            .asTable(ITEM);
    return field(
        table
            .getJooq()
            .withRecursive(expressions)
            .select(field("COALESCE(" + JSON_AGG_SQL + ", '[]'::jsonb)"))
            .from(options));
  }

  private Select<Record> facetRowsSelect(
      SqlTableMetadata table, List<List<Column>> paths, Filter filter, String[] searchTerms) {
    Map<String, Field<?>> fields = new LinkedHashMap<>();
    table.getPrimaryKeyFields().forEach(field -> fields.put(field.getName(), field));
    for (List<Column> path : paths) {
      Column first = path.get(0);
      if (!first.isRefback()) {
        for (Field<?> field : first.getCompositeFields()) {
          fields.put(field.getName(), field);
        }
      }
    }
    List<SelectFieldOrAsterisk> selection = new ArrayList<>(fields.values());
    selection.add(rowNumber().over().cast(SQLDataType.BIGINT).as(name(FACET_ROW_ID)));
    String rowsAlias = "gql_" + table.getTableName();
    return jsonFilterQuery(table, selection, null, rowsAlias, rowsAlias, filter, searchTerms);
  }

  private Select<Record2<Long, String>> facetPathSelect(List<Column> path, Filter filter) {
    String tableAlias = FACET_ROWS;
    Table<?> from = table(name(FACET_ROWS));
    Filter pathFilter = filter;
    for (Column column : path.subList(0, path.size() - 1)) {
      String subAlias = tableAlias + SUBSELECT_SEPARATOR + column.getName();
      pathFilter = getNestedFilter(pathFilter, column);
      from =
          from.join(
                  jsonFilterQuery(
                          (SqlTableMetadata) column.getRefTable(),
                          List.of(asterisk()),
                          null,
                          subAlias,
                          subAlias,
                          pathFilter,
                          new String[0])
                      .asTable(name(alias(subAlias))))
              .on(refJoinCondition(column, tableAlias, subAlias));
      tableAlias = subAlias;
    }

    Column facetColumn = path.get(path.size() - 1);
    Field<?> value =
        field(name(alias(tableAlias), facetColumn.getReferences().get(0).getColumnName()));
    Field<?> term = facetColumn.isArray() ? field(UNNEST_0, value) : value;
    return selectDistinct(
            field(name(FACET_ROWS, FACET_ROW_ID), Long.class),
            term.cast(SQLDataType.VARCHAR).as(name(FACET_TERM)))
        .from(from)
        .where(value.isNotNull());
  }

  private static Filter getNestedFilter(Filter filter, Column column) {
    return filter.getSubfilters().stream()
        .filter(sub -> sub.getOperator() == null && column.getName().equals(sub.getColumn()))
        .findFirst()
        .orElseGet(() -> new FilterBean(AND));
  }

  private List<List<Column>> getFacetPaths(TableMetadata table, SelectColumn select) {
    List<List<Column>> paths = new ArrayList<>();
    for (SelectColumn sub : select.getSubselect()) {
      Column column = getColumnByName(table, sub.getColumn());
      if (sub.getSubselect().isEmpty()) {
        checkCanBeCounted(table, column);
        paths.add(List.of(column));
      } else {
        if (!column.isReference()) {
          throw new MolgenisException(
              "Facet query failed: column '"
                  + column.getName()
                  + "' in table "
                  + table.getTableName()
                  + " is not a reference");
        }
        checkCanFollowReferencesOf(table);
        checkCanFollowReferencesOf(column.getRefTable());
        for (List<Column> subPath : getFacetPaths(column.getRefTable(), sub)) {
          List<Column> path = new ArrayList<>(List.of(column));
          path.addAll(subPath);
          paths.add(path);
        }
      }
    }
    return paths;
  }

  private void checkCanBeCounted(TableMetadata table, Column column) {
    if (column.isOntology()) {
      return;
    }
    if (!column.isReference() || column.isRefback() || column.getReferences().size() != 1) {
      throw new MolgenisException(
          "Facet query failed: column '"
              + column.getName()
              + "' in table "
              + table.getTableName()
              + " must be an ontology, or a reference to a table with a key of one column");
    }
    checkCanFollowReferencesOf(table);
    checkCanFollowReferencesOf(column.getRefTable());
  }

  private void checkCanFollowReferencesOf(TableMetadata table) {
    Schema owner = schema.getDatabase().getSchema(table.getSchemaName());
    if (!PermissionEvaluator.canView(owner, table)) {
      throw new MolgenisException(
          "Facet query failed: requires VIEWER permission for table: " + table.getTableName());
    }
  }

  /** Returns the last column of the paths, which must all refer to the same options. */
  private static Column getFacetColumn(List<List<Column>> paths) {
    if (paths.isEmpty()) {
      throw new MolgenisException("Facet query failed: at least one path is required");
    }
    List<Column> columns = paths.stream().map(path -> path.get(path.size() - 1)).toList();
    Column first = columns.get(0);
    for (Column other : columns) {
      if (first.isOntology() != other.isOntology()
          || !first.getRefSchemaName().equals(other.getRefSchemaName())
          || !first.getRefTableName().equals(other.getRefTableName())) {
        throw new MolgenisException(
            "Facet query failed: all paths must refer to the same ontology or table, found '"
                + first.getName()
                + "' and '"
                + other.getName()
                + "'");
      }
    }
    return first;
  }

  private static Table<Record> tableWithInheritanceJoin(TableMetadata table) {

    Table<Record> result = table.getJooqTable();
    TableMetadata inheritedTable = table.getInheritedTable();
    // root and intermediate levels have mg_tableclass column
    Column mgTableClass = table.getLocalColumn(MG_TABLECLASS);
    while (inheritedTable != null) {
      List<Field<?>> using = inheritedTable.getPrimaryKeyFields();
      if (mgTableClass != null) {
        using.add(mgTableClass.getJooqField());
      }
      result = result.join(inheritedTable.getJooqTable()).using(using.toArray(new Field<?>[0]));
      inheritedTable = inheritedTable.getInheritedTable();
      if (inheritedTable != null) {
        mgTableClass = inheritedTable.getLocalColumn(MG_TABLECLASS);
      }
    }
    // join subclass tables also
    for (TableMetadata subclassTable : table.getSubclassTables()) {
      List<Field<?>> using = subclassTable.getPrimaryKeyFields();
      mgTableClass = subclassTable.getLocalColumn(MG_TABLECLASS);
      if (mgTableClass != null) {
        using.add(mgTableClass.getJooqField());
      }
      result = result.leftJoin(subclassTable.getJooqTable()).using(using.toArray(new Field<?>[0]));
    }

    return result;
  }

  @SuppressWarnings("PMD.UnusedReturnValue") // jOOQ step is changed in place
  private SelectJoinStep<Record> refJoins(
      TableMetadata table,
      String tableAlias,
      SelectJoinStep<Record> join,
      Filter filters,
      SelectColumn selection,
      List<String> aliasList) {

    // filter based joins
    if (filters != null) {
      for (Filter filter : filters.getSubfilters()) {
        if (OR.equals(filter.getOperator()) || AND.equals(filter.getOperator())) {
          join = refJoins(table, tableAlias, join, filter, selection, aliasList);
        } else {
          Column column = getColumnByName(table, filter.getColumn());
          if (column.isReference() && !filter.getSubfilters().isEmpty()) {
            String subAlias = tableAlias + "-" + column.getName();
            if (!aliasList.contains(subAlias)) {
              // to ensure only join once
              aliasList.add(subAlias);
              // the join
              join.leftJoin(tableWithInheritanceJoin(column.getRefTable()).as(alias(subAlias)))
                  .on(refJoinCondition(column, tableAlias, subAlias));
              // recurse
              join =
                  refJoins(
                      column.getRefTable(),
                      subAlias,
                      join,
                      filter,
                      selection != null ? selection.getSubselect(column.getName()) : null,
                      aliasList);
            }
          }
        }
      }
    }
    // add missing selection joins, only used for row based queries
    if (selection != null) {
      for (SelectColumn select : selection.getSubselect()) {
        // check if is refback for join (cut of the part behind .)
        Column column = getColumnByName(table, select.getColumn());
        if (column.isRefback()) {
          String subAlias = alias(tableAlias + "-refbackjoin-" + column.getName());
          if (!aliasList.contains(subAlias)) {
            // to ensure only join once
            aliasList.add(subAlias);
            Column refBack = column.getRefBackColumn();
            List<Field> refbackSelection = new ArrayList<>();
            refbackSelection.addAll(
                column.getReferences().stream()
                    .map(
                        ref ->
                            field("array_agg({0})", name(ref.getReferencedColumnName()))
                                .as(name(ref.getColumnName())))
                    .toList());
            if (refBack.isRefArray()) {
              refbackSelection.addAll(
                  refBack.getReferences().stream()
                      .map(
                          reference ->
                              field(UNNEST_0, name(reference.getColumnName()))
                                  .as(name(REFBACK_PREFIX + reference.getReferencedColumnName())))
                      .toList());
            } else {
              refbackSelection.addAll(
                  refBack.getReferences().stream()
                      .map(
                          reference ->
                              field(name(reference.getColumnName()))
                                  .as(name(REFBACK_PREFIX + reference.getReferencedColumnName())))
                      .toList());
            }
            // we create a natural joinable representation of refback that looks same as ref_array
            join =
                join.leftJoin(
                        DSL.select(refbackSelection)
                            .from(tableWithInheritanceJoin(column.getRefTable()))
                            .groupBy(
                                refBack.getReferences().stream()
                                    .map(
                                        ref ->
                                            field(
                                                name(
                                                    REFBACK_PREFIX
                                                        + ref.getReferencedColumnName())))
                                    .toList())
                            .asTable(name(subAlias)))
                    .on(
                        refBack.getReferences().stream()
                            .map(
                                ref ->
                                    field(
                                            name(
                                                subAlias,
                                                REFBACK_PREFIX + ref.getReferencedColumnName()))
                                        .eq(
                                            field(
                                                name(
                                                    alias(tableAlias),
                                                    ref.getReferencedColumnName()))))
                            .toArray(Condition[]::new));
          }
        }
      }
    }
    return join;
  }

  private Condition refJoinCondition(Column column, String tableAlias, String subAlias) {
    List<Condition> foreignKeyMatch = new ArrayList<>();

    if (column.isRef()) {
      if (column.getReferences().size() == 1) {
        Reference ref = column.getReferences().get(0);
        foreignKeyMatch.add(
            field(name(alias(subAlias), ref.getReferencedColumnName()))
                .eq(field(name(alias(tableAlias), ref.getColumnName()))));
      } else {
        foreignKeyMatch.add(
            and(
                // at least one column not null
                or(
                    column.getReferences().stream()
                        .map(ref -> field(name(alias(tableAlias), ref.getColumnName())).isNotNull())
                        .toList()),
                // and matches on values or nulls
                and(
                    column.getReferences().stream()
                        .map(
                            ref ->
                                field(name(alias(subAlias), ref.getReferencedColumnName()))
                                    .eq(field(name(alias(tableAlias), ref.getColumnName()))))
                        .toList())));
      }
    } else if (column.isRefArray()) {
      if (column.getReferences().size() == 1) {
        Reference ref = column.getReferences().get(0);
        // simple array comparison
        foreignKeyMatch.add(
            condition(
                ANY_SQL,
                name(alias(subAlias), ref.getReferencedColumnName()),
                name(alias(tableAlias), ref.getColumnName())));
      } else {
        // expensive 'in' query to enable join on all fields
        List<Field<Object>> to =
            column.getReferences().stream()
                .map(ref -> field(name(alias(subAlias), ref.getReferencedColumnName()).toString()))
                .toList();

        List<Field<Object>> unnest =
            column.getReferences().stream()
                .map(
                    r ->
                        r.isOverlappingRef()
                            ? field(name(alias(tableAlias), r.getColumnName()))
                            : field(UNNEST_0, name(alias(tableAlias), r.getColumnName())))
                .toList();
        foreignKeyMatch.add(row(to).in(DSL.select(unnest)));
      }
    } else if (column.isRefback()) {
      Column refBack = column.getRefBackColumn();
      if (refBack.isRef()) {
        foreignKeyMatch.addAll(
            refBack.getReferences().stream()
                .map(
                    ref ->
                        field(name(alias(subAlias), ref.getColumnName()))
                            .eq(field(name(alias(tableAlias), ref.getReferencedColumnName()))))
                .toList());
      } else if (refBack.isRefArray()) {
        foreignKeyMatch.addAll(
            refBack.getReferences().stream()
                .map(
                    ref ->
                        ref.isOverlappingRef()
                            ? field(name(alias(tableAlias), ref.getReferencedColumnName()))
                                .eq(field(name(alias(subAlias), ref.getColumnName())))
                            : condition(
                                ANY_SQL,
                                field(name(alias(tableAlias), ref.getReferencedColumnName())),
                                field(name(alias(subAlias), ref.getColumnName()))))
                .toList());
      }
    } else {
      throw new SqlQueryException(
          "Internal error: For column "
              + column.getTable().getTableName()
              + "."
              + column.getName());
    }
    return and(foreignKeyMatch);
  }

  private Condition whereConditions(
      TableMetadata table, String tableAlias, Filter filter, String[] searchTerms) {
    Condition searchCondition = whereConditionSearch(table, tableAlias, searchTerms);
    Condition filterCondition = whereConditionsFilter(table, tableAlias, filter);

    if (searchCondition != null && filterCondition != null) {
      return and(searchCondition, filterCondition);
    } else if (searchCondition != null) {
      return searchCondition;
    } else if (filterCondition != null) {
      return filterCondition;
    } else {
      return null;
    }
  }

  private Condition whereConditionsFilter(TableMetadata table, String tableAlias, Filter filters) {
    List<Condition> conditions = new ArrayList<>();
    if (OR.equals(filters.getOperator())) {
      conditions.add(
          or(
              filters.getSubfilters().stream()
                  .map(f -> whereConditionsFilter(table, tableAlias, f))
                  .toList()));
    } else if (AND.equals(filters.getOperator())) {
      conditions.add(
          and(
              filters.getSubfilters().stream()
                  .map(f -> whereConditionsFilter(table, tableAlias, f))
                  .toList()));
    } else {
      Column column =
          getColumnByName(
              table,
              filters.getColumn(),
              filters.getSubfilters().isEmpty() ? filters.getOperator() : null);
      if (column.isReference()
          && column.getReferences().size() > 1
          && filters.getSubfilters().isEmpty()) {
        throw new MolgenisException(
            "Filter of '"
                + column.getName()
                + " not supported for compound key, use individual elements or nested filters.");
      }
      if (!filters.getSubfilters().isEmpty()) {
        for (Filter subfilter : filters.getSubfilters()) {
          if (column.isReference()) {
            conditions.add(
                whereConditionsFilter(
                    column.getRefTable(), tableAlias + "-" + column.getName(), subfilter));
          } else if (column.isFile()) {
            Filter sub = filters.getSubfilter("id");
            if (sub != null && EQUALS.equals(sub.getOperator())) {
              conditions.add(field(name(column.getName())).in(sub.getValues()));
            } else {
              throw new MolgenisException("Invalid filter for file");
            }
          }
        }
      } else {
        conditions.add(
            whereColumnOperator(tableAlias, column, filters.getOperator(), filters.getValues()));
      }
    }
    return conditions.isEmpty() ? null : and(conditions);
  }

  private Condition whereColumnOperator(
      String tableAlias, Column column, Operator operator, Object[] values) {
    Name columnName = name(alias(tableAlias), column.getName());
    ColumnType columnType = column.getColumnType();
    if (!List.of(columnType.getOperators()).contains(operator)) {
      throw new MolgenisException(
          "Operator="
              + operator
              + " not supported for columnType="
              + columnType
              + ". Condition: "
              + tableAlias
              + "."
              + column.getName()
              + " "
              + operator
              + " "
              + values);
    }
    // cast value to match the column type
    // for IS_NULL and references type casting is handled below
    if (!IS_NULL.equals(operator) && !columnType.isReference()) {
      if (columnType.isFile()) {
        values = toStringArray(values);
      } else if (ColumnType.JSON.equals(columnType)) {
        values = toJsonbArray(values); // doesn't have a array type
      } else if (values.length > 0) {
        values =
            (Object[])
                (columnType.isArray()
                    ? getTypedValue(values, columnType)
                    : getTypedValue(values, getArrayType(columnType)));
      }
    }
    switch (operator) {
      case MATCH_ANY, EQUALS: // equals to be deprecated for ref columns,
        return whereContainsAnyOrEquals(tableAlias, columnName, column, values);
      case NOT_EQUALS: // non_equals to be deprecated for ref columns,
        return or(
            whereColumnIsNullOrNotNull(tableAlias, columnName, column, new Boolean[] {true}),
            not(whereContainsAnyOrEquals(tableAlias, columnName, column, values)));
      case MATCH_ALL:
        return whereColumnContainsAll(tableAlias, columnName, column, values);
      case IS_NULL:
        return whereColumnIsNullOrNotNull(tableAlias, columnName, column, values);
      case LIKE:
        return whereColumnLike(columnName, columnType.isArray(), values);
      case NOT_LIKE:
        return not(whereColumnLike(columnName, columnType.isArray(), values));
      case TRIGRAM_SEARCH:
        return whereColumnTrigramSearch(columnName, columnType.isArray(), values);
      case TEXT_SEARCH:
        return whereColumnTextSearch(columnName, columnType.isArray(), (String[]) values);
      case NOT_BETWEEN:
        return not(whereColumnBetween(columnName, columnType.isArray(), values));
      case BETWEEN:
        return whereColumnBetween(columnName, columnType.isArray(), values);
      case MATCH_ANY_INCLUDING_PARENTS:
        return whereColumnMatchAnyIncludingParents(column, columnName, values);
      case SEARCH_INCLUDING_PARENTS:
        return whereColumnSearchIncludingParents(column, columnName, values);
      case MATCH_ANY_INCLUDING_CHILDREN:
        return whereColumnMatchAnyIncludingChildren(column, columnName, values);
      case MATCH_PATH:
        return or(
            whereColumnMatchAnyIncludingParents(column, columnName, values),
            whereColumnMatchAnyIncludingChildren(column, columnName, values));
      default:
        throw new MolgenisException("Unknown operator: " + operator);
    }
  }

  private Condition whereColumnMatchAnyIncludingChildren(
      Column column, Name columnName, Object[] values) {
    if (column.isArray()) {
      return condition(
          "{0} && ARRAY({1})",
          columnName,
          DSL.select(
              field(
                  "\"MOLGENIS\".get_terms_including_children({0},{1},{2})",
                  column.getRefSchemaName(), column.getRefTableName(), toStringArray(values))));
    } else {
      return condition(
          "{0} = ANY(ARRAY({1}))",
          columnName,
          DSL.select(
              field(
                  "\"MOLGENIS\".get_terms_including_children({0},{1},{2})",
                  column.getRefSchemaName(), column.getRefTableName(), toStringArray(values))));
    }
  }

  private Condition whereColumnMatchAnyIncludingParents(
      Column column, Name columnName, Object[] values) {
    if (column.isArray()) {
      return condition(
          "{0} && ARRAY({1})",
          columnName,
          DSL.select(
              field(
                  "\"MOLGENIS\".get_terms_including_parents({0},{1},{2})",
                  column.getRefSchemaName(),
                  column.getRefTableName(),
                  value(toStringArray(values)))));
    } else {
      return condition(
          "{0} = ANY(ARRAY({1}))",
          columnName,
          DSL.select(
              field(
                  "\"MOLGENIS\".get_terms_including_parents({0},{1},{2})",
                  column.getRefSchemaName(),
                  column.getRefTableName(),
                  value(toStringArray(values)))));
    }
  }

  private Condition whereColumnSearchIncludingParents(
      Column column, Name columnName, Object[] values) {
    if (column.isArray()) {
      return condition(
          "{0} && ARRAY({1})",
          columnName,
          DSL.select(
              field(
                  "\"MOLGENIS\".search_terms_including_parents({0},{1},{2})",
                  column.getRefSchemaName(),
                  column.getRefTableName(),
                  value(toStringArray(values)))));
    } else {
      return condition(
          "{0} = ANY(ARRAY({1}))",
          columnName,
          DSL.select(
              field(
                  "\"MOLGENIS\".search_terms_including_parents({0},{1},{2})",
                  column.getRefSchemaName(),
                  column.getRefTableName(),
                  value(toStringArray(values)))));
    }
  }

  private static @NotNull Condition whereColumnTextSearch(
      Name columnName, boolean isArray, String[] values) {
    if (isArray) {
      return or(
          Arrays.stream(values)
              .map(
                  value ->
                      condition(
                          "0 < ( SELECT COUNT(*) FROM unnest({1}) AS v WHERE to_tsquery({0}) @@ to_tsvector(v)",
                          value.trim().replaceAll("\\s+", ":* & ") + ":*", field(columnName)))
              .toList());
    } else {
      // NOTE WE ONLY SEARCH ON LONGER STRINGS
      return or(
          Arrays.stream(values)
              .map(
                  value ->
                      value.length() > 2
                          ? condition(
                              "to_tsquery({0}) @@ to_tsvector({1})",
                              value.trim().replaceAll("\\s+", ":* & ") + ":*", field(columnName))
                          : field(columnName).likeIgnoreCase("%" + value + "%"))
              .toList());
    }
  }

  private static @NotNull Condition whereColumnTrigramSearch(
      Name columnName, boolean isArray, Object[] values) {
    if (isArray) {
      return or(
          Arrays.stream(values)
              .map(
                  value ->
                      condition(
                          "0 < ( SELECT COUNT(*) FROM unnest({1}) AS v WHERE word_similarity({0},v) > 0.6",
                          value, field(columnName)))
              .toList());
    } else {
      return or(
          Arrays.stream(values)
              .map(
                  value ->
                      ((String) value).length() > 2
                          ? condition("word_similarity({0},{1}) > 0.6", value, field(columnName))
                          : field(columnName).likeIgnoreCase("%" + value + "%"))
              .toList());
    }
  }

  private static Condition whereColumnIsNullOrNotNull(
      String tableAlias, Name columnName, Column columnMetadata, Object[] values) {
    ColumnType type = columnMetadata.getColumnType().getBaseType();
    if (type.isRefback()) {
      // check if any reference (not)exist
      return Boolean.TRUE.equals(values[0])
          ? not(exists(getRefbackQuery(tableAlias, columnMetadata).limit(1)))
          : exists(getRefbackQuery(tableAlias, columnMetadata).limit(1));
    } else if (type.isArray()) {
      String sqlTemplate =
          Boolean.TRUE.equals(values[0])
              ? "({0} IS NULL OR {0} = '{}')"
              : "({0} IS NOT NULL AND {0} <> '{}')";
      if (type.isReference() && columnMetadata.getReferences().size() > 1) {
        return and(
            columnMetadata.getReferences().stream()
                .map(ref -> condition(sqlTemplate, field(name(tableAlias, ref.getColumnName()))))
                .toList());
      } else {
        return condition(sqlTemplate, field(columnName));
      }
    } else {
      if (Boolean.TRUE.equals(values[0])) {
        return field(columnName).isNull();
      } else {
        return field(columnName).isNotNull();
      }
    }
  }

  private static @NotNull Condition whereColumnLike(
      Name columnName, boolean isArray, Object[] values) {
    Field<Object> field = isArray ? field(name("like_element", "v")) : field(columnName);
    Condition terms =
        or(Arrays.stream(values).map(value -> field.likeIgnoreCase("%" + value + "%")).toList());
    if (!isArray) {
      return terms;
    }
    return condition(
        "exists (select 1 from unnest({0}) as like_element(v) where {1})", columnName, terms);
  }

  private static @NotNull Condition whereContainsAnyOrEquals(
      String tableAlias, Name columnName, Column columnDefinition, Object[] values) {
    ColumnType type = columnDefinition.getColumnType().getBaseType();
    if (type.isRef()) {
      if (columnDefinition.getReferences().size() == 1) {
        return columnDefinition.getJooqField().in(values);
      } else {
        Table<Record> compositeKeyValuesTempTable =
            getCompositeKeyValuesAsTempTable(tableAlias, columnDefinition, values);
        return row(columnDefinition.getReferences().stream()
                .map(ref -> field(name(tableAlias, ref.getColumnName())))
                .toList())
            .in(selectFrom(compositeKeyValuesTempTable));
      }
    } else if (type.isRefArray()) {
      if (columnDefinition.getReferences().size() == 1) {
        return condition(
            "{0} && {1}",
            field(columnName), getTypedValue(values, columnDefinition.getPrimitiveColumnType()));
      } else {
        // when size == 1 then use same as array below
        return exists(
            selectFrom(getUnnestedRefArrayAsTable(tableAlias, columnDefinition))
                .where(
                    row(getUnnestedRefArrayFields(columnDefinition))
                        .in(
                            selectFrom(
                                getCompositeKeyValuesAsTempTable(
                                    tableAlias, columnDefinition, values)))));
      }
    } else if (type.isRefback()) {
      if (columnDefinition.getReferences().size() == 1) {
        return row(columnDefinition.getTable().getPrimaryKeyFields())
            .in(
                getRefBackSelect(columnDefinition)
                    .where(
                        condition(
                            ANY_SQL,
                            field(name(columnDefinition.getRefTable().getPrimaryKeys().get(0))),
                            getTypedValue(values, columnDefinition.getPrimitiveColumnType()))));
      } else {
        return row(columnDefinition.getTable().getPrimaryKeyFields())
            .in(
                getRefBackSelect(columnDefinition)
                    .where(
                        row(columnDefinition.getRefBackColumn().getTable().getPrimaryKeyFields())
                            .in(
                                selectFrom(
                                    getCompositeKeyValuesAsTempTable(
                                        tableAlias, columnDefinition, values)))));
      }
    } else if (type.isArray()) {
      return condition("{0} && {1}", field(columnName), values);
    } else {
      return condition(ANY_SQL, field(columnName), values);
    }
  }

  private static @NotNull Condition whereColumnContainsAll(
      String tableAlias, Name columnName, Column columnMetadata, Object[] values) {
    ColumnType type = columnMetadata.getColumnType().getBaseType();
    if (type.isRefArray()) {
      if (columnMetadata.getReferences().size() == 1) {
        return condition("{0} <@ {1}", values, field(columnName));
      } else {
        List<Field> compositeKeyFields =
            columnMetadata.getReferences().stream()
                .map(
                    ref -> field(name(ref.getTargetColumn()), ref.getJooqType().getArrayBaseType()))
                .toList();
        return notExists(
            selectOne()
                .from(getCompositeKeyValuesAsTempTable(tableAlias, columnMetadata, values))
                .where(
                    row(compositeKeyFields)
                        .notIn(
                            DSL.select(getUnnestedRefArrayFields(columnMetadata))
                                .from(getUnnestedRefArrayAsTable(tableAlias, columnMetadata)))));
      }
    } else if (type.isRefback()) {
      // complex, both the refback as well as id of target can have multiple columns
      // moreover the ref could be a single value or an array
      // first simplest implementation is to convert to temp table in all cases
      // might not be efficient
      // so select from refTable where values in compositeKeyTable and then check there is none that
      SelectConditionStep<Record> refBackSelect = getRefbackQuery(tableAlias, columnMetadata);
      if (columnMetadata.getReferences().size() == 1) {
        // will be value array
        return condition(
            "{0} <@ {1}",
            getTypedValue(values, columnMetadata.getPrimitiveColumnType()), array(refBackSelect));
      } else {
        // will be rows in compsite key values temp table
        List<Field> compositeKeyFields =
            columnMetadata.getReferences().stream()
                .map(
                    ref -> field(name(ref.getTargetColumn()), ref.getJooqType().getArrayBaseType()))
                .toList();
        return notExists(
            selectOne()
                .from(getCompositeKeyValuesAsTempTable(tableAlias, columnMetadata, values))
                .where(row(compositeKeyFields).notIn(refBackSelect)));
      }
    } else if (type.isArray()) {
      return condition("{0} <@ {1}", values, field(columnName));
    } else {
      throw new MolgenisException("Can apply CONTAINS_ALL only to array columns");
    }
  }

  private static @NotNull SelectConditionStep<Record> getRefbackQuery(
      String tableAlias, Column columnMetadata) {
    Column refBack = columnMetadata.getRefBackColumn();
    Condition refBackFilter =
        refBack.isRef()
            ?
            // refback is simple ref so just equals on all columns
            and(
                refBack.getReferences().stream()
                    .map(
                        ref ->
                            field(name(ref.getColumnName()))
                                .eq(field(name(tableAlias, ref.getTargetColumn()))))
                    .toList())
            // refBack is an array so unnest
            : row(refBack.getReferences().stream()
                    .map(ref -> field(name(tableAlias, ref.getTargetColumn())))
                    .toList())
                .in(
                    DSL.select(getUnnestedRefArrayFields(refBack))
                        .from(getUnnestedRefArrayAsTable(tableAlias, refBack)));

    return DSL.select(
            refBack.getTable().getPrimaryKeyColumns().stream()
                .map(
                    ref ->
                        ref.isArray()
                            ? field(UNNEST_0, name(ref.getName())).as(name(ref.getName()))
                            : field(name(ref.getName())))
                .toList())
        .from(refBack.getJooqTable())
        .where(refBackFilter);
  }

  private static Condition whereColumnBetween(Name columnName, boolean isArray, Object[] values) {
    Field<Object> field = isArray ? field(name("between_element", "v")) : field(columnName);
    List<Condition> conditions = new ArrayList<>();
    for (int i = 0; i < values.length; i++) {
      if (i + 1 > values.length) {
        throw new SqlQueryException(
            QUERY_FAILED + BETWEEN_ERROR_MESSAGE, TypeUtils.toString(values));
      }
      if (values[i] != null && values[i + 1] != null) {
        conditions.add(field.between(values[i], values[i + 1]));
      } else if (values[i] != null && values[i + 1] == null) {
        conditions.add(field.greaterOrEqual(values[i]));
      } else if (values[i] == null && values[i + 1] != null) {
        conditions.add(field.lessOrEqual(values[i + 1]));
      }
      i++; // NOSONAR
    }
    Condition ranges = or(conditions);
    if (!isArray || conditions.isEmpty()) {
      return ranges;
    }
    return condition(
        "exists (select 1 from unnest({0}) as between_element(v) where {1})", columnName, ranges);
  }

  private Condition whereConditionSearch(
      TableMetadata table, String tableAlias, String[] searchTerms) {
    List<Condition> searchConditions = new ArrayList<>();
    while (table != null) {
      List<Condition> subConditions = new ArrayList<>();
      // will get inherit tables too
      for (String term : searchTerms) {
        for (String subTerm : term.split(" ")) {
          subTerm = subTerm.trim();
          Field<Object> field =
              field(name(alias(tableAlias), searchColumnName(table.getTableName())));
          // short terms with 'like', longer with trigram
          subConditions.add(field.likeIgnoreCase("%" + subTerm + "%"));
        }
      }
      table = table.getInheritedTable();
      if (!subConditions.isEmpty()) {
        searchConditions.add(and(subConditions));
      }
    }
    return searchConditions.isEmpty() ? null : and(searchConditions);
  }

  private Condition whereColumnInSubquery(Column c, SelectSelectStep subQuery) {
    if (c.isRefArray()) {
      // if not composite it is simple array overlap
      if (c.getReferences().size() == 1) {
        return condition("{0} && ARRAY({1})", name(c.getName()), subQuery);
      } else {
        // otherwise exists(unnest(ref_array) natural join (filterQuery))
        List<Field<?>> unnest =
            c.getReferences().stream()
                .map(
                    ref ->
                        ref.isOverlappingRef()
                            ? field(name(ref.getColumnName()))
                                .as(name(ref.getReferencedColumnName()))
                            : field(UNNEST_0, name(ref.getColumnName()))
                                .as(name(ref.getReferencedColumnName())))
                .collect(Collectors.toCollection(ArrayList::new));

        return exists(selectFrom(DSL.select(unnest).asTable().naturalJoin(subQuery)));
      }
    } else if (c.isRefback()) {
      Column refBack = c.getRefBackColumn();
      List<Field<?>> pkey = c.getTable().getPrimaryKeyFields().stream().toList();
      List<Field> backRef =
          c.getRefBackColumn().getReferences().stream().map(Reference::getJooqField).toList();
      List<Field<?>> backRefKey =
          c.getRefBackColumn().getTable().getPrimaryKeyFields().stream().toList();
      // can be ref, ref_array (mref is checked above)
      if (refBack.isRef()) {
        // pkey in (backref from refBack table where backrefKey in subquery)
        return row(pkey)
            .in(
                DSL.select(backRef)
                    .from(c.getRefTable().getRootTable().getJooqTable())
                    .where(row(backRefKey).in(subQuery)));
      } else {
        // ref_array
        // pkey in (unnest(backref) from mappedByTable where backrefKey in subquery)
        return row(pkey)
            .in(
                DSL.select(
                        c.getRefBackColumn().getReferences().stream()
                            .map(
                                bref ->
                                    bref.isOverlappingRef()
                                        ? field(name(bref.getColumnName()))
                                        : field(UNNEST_0, name(bref.getColumnName()))
                                            .as(name(bref.getColumnName())))
                            .toList())
                    .from(c.getRefTable().getJooqTable())
                    .where(row(backRefKey).in(subQuery)));
      }
    } else {
      // normal ref
      List<Field> refs = c.getReferences().stream().map(Reference::getJooqField).toList();
      return row(refs).in(subQuery);
    }
  }

  private static SelectJoinStep<Record> limitOffsetOrderBy(
      TableMetadata table, SelectColumn select, SelectConnectByStep<Record> query) {
    query = SqlQueryBuilderHelpers.orderBy(table, select, query);
    if (select.getLimit() > 0) {
      query = (SelectConditionStep) query.limit(select.getLimit());
    }
    if (select.getOffset() > 0) {
      query = (SelectConditionStep) query.offset(select.getOffset());
    }
    return (SelectJoinStep<Record>) query;
  }

  private static @NotNull SelectJoinStep<Record> getRefBackSelect(Column column) {
    return DSL.select(
            column.getRefBackColumn().getReferences().stream()
                .map(
                    bref ->
                        bref.isArray()
                            ? field(UNNEST_0, name(bref.getColumnName()))
                                .as(name(bref.getColumnName()))
                            : field(name(bref.getColumnName())))
                .toList())
        .from(column.getRefTable().getJooqTable());
  }

  private static Table<Record> getUnnestedRefArrayAsTable(String subAlias, Column containsColumn) {
    return containsColumn.getReferences().stream()
        .map(
            ref ->
                unnest(field(name(ref.getColumnName()), ref.getJooqType()))
                    .withOrdinality()
                    .as(
                        subAlias + "_" + ref.getColumnName() + "_unnested",
                        "unnested_" + ref.getColumnName(),
                        "ordinality"))
        .reduce(Table::naturalJoin)
        .orElseThrow(() -> new IllegalStateException("No references available"));
  }

  private static @NotNull List<Field> getUnnestedRefArrayFields(Column containsColumn) {
    return containsColumn.getReferences().stream()
        .map(
            ref ->
                field(
                    name("unnested_" + ref.getColumnName()), ref.getJooqType().getArrayBaseType()))
        .toList();
  }

  private static @NotNull Table<Record> getCompositeKeyValuesAsTempTable(
      String subAlias, Column refColumn, Object[] values) {
    return DSL.values(
            Arrays.stream(values)
                .map(
                    value ->
                        row(
                            refColumn.getReferences().stream()
                                .map(
                                    ref ->
                                        val(
                                            ((Row) value)
                                                .get(
                                                    ref.getTargetColumn(),
                                                    refColumn
                                                        .getRefTable()
                                                        .getColumn(ref.getTargetColumn())
                                                        .getPrimitiveColumnType()),
                                            ref.getJooqType().getArrayBaseDataType()))
                                .toArray(Field[]::new)))
                .toArray(RowN[]::new))
        .as(
            subAlias + "_" + refColumn.getName() + "_values",
            refColumn.getReferences().stream()
                .map(Reference::getTargetColumn)
                .toArray(String[]::new));
  }

  private static Column getColumnByName(TableMetadata table, String columnName) {
    return getColumnByName(table, columnName, null);
  }

  private static Column getColumnByName(
      TableMetadata table, String columnName, Operator rowQueryOperator) {
    boolean isRowQuery = rowQueryOperator != null;
    // is search?
    if (TEXT_SEARCH_COLUMN_NAME.equals(columnName)) {
      return new Column(table, searchColumnName(table.getTableName()));
    }
    // is scalar column
    Column column = table.getColumnByNameIncludingSubclasses(columnName);
    if (isRowQuery
        && column != null
        && column.isReference()
        && column.getReferences().size() == 1
        && !accepts(column.getReferences().get(0).getPrimitiveType(), rowQueryOperator)
        && accepts(column.getColumnType(), rowQueryOperator)) {
      return column;
    }
    if (column == null || (isRowQuery && column.isReference())) {
      // is reference?
      for (Column c : table.getColumnsIncludingSubclasses()) {
        if (c.isReference()) {
          for (Reference ref : c.getReferences()) {
            // can also request composite reference columns, can only be used on row level queries
            if (ref.getColumnName().equals(columnName)) {
              return new Column(table, columnName, true).setType(ref.getPrimitiveType());
            }
          }
        }
      }
      // is file?
      for (Column c : table.getColumnsIncludingSubclasses()) {
        if (c.isFile()
            && columnName.startsWith(c.getName())
            && (columnName.equals(c.getName())
                || columnName.endsWith(FILE_MIMETYPE)
                || columnName.endsWith(FILE_FILENAME)
                || columnName.endsWith(FILE_EXTENSION)
                || columnName.endsWith(FILE_SIZE)
                || columnName.endsWith(FILE_CONTENTS))) {
          return new Column(table, columnName);
        }
      }
      throw new MolgenisException(
          "Query failed: Column '" + columnName + "' is unknown in table " + table.getTableName());
    }
    return column;
  }

  private static boolean accepts(ColumnType type, Operator operator) {
    return List.of(type.getOperators()).contains(operator);
  }

  private Schema getSchema() {
    return schema.getDatabase().getSchema(schema.getName());
  }
}
