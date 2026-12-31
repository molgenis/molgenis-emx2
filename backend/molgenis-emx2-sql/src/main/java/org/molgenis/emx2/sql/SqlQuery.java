package org.molgenis.emx2.sql;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.Operator.*;
import static org.molgenis.emx2.Query.Option.EXCLUDE_MG_COLUMNS;
import static org.molgenis.emx2.Query.Option.INCLUDE_FILE_CONTENTS;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.isInSearchText;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.searchColumnName;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.canView;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.canViewLink;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkAggregateFilterPermitted;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkRowFilterPermitted;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkStoredNamePermitted;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkViewLinkPermitted;
import static org.molgenis.emx2.utils.TypeUtils.*;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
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
import org.molgenis.emx2.sql.groupby.GroupByBin;
import org.molgenis.emx2.utils.TypeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SqlQuery extends QueryBean {

  static final int MAX_KEYS_FOR_OVERLAP = 100;
  private static final String INCLUDING_PARENTS_FUNCTION = "get_terms_including_parents";
  private static final String INCLUDING_CHILDREN_FUNCTION = "get_terms_including_children";
  private static final String SEARCH_INCLUDING_PARENTS_FUNCTION = "search_terms_including_parents";
  private static final String KEYS = "keys";
  private static final String REFBACK_PREFIX = "_refback_";
  private static final String UNNESTED_PREFIX = "unnested_";
  public static final int AGGREGATE_RANGE_STEPSIZE = 10;
  public static final String COUNT_FIELD = "count";
  public static final String EXISTS_FIELD = "exists";
  public static final String MAX_FIELD = "max";
  public static final String MIN_FIELD = "min";
  public static final String AVG_FIELD = "avg";
  public static final String SUM_FIELD = "_sum";
  public static final String UNNEST_0 = "UNNEST({0})";

  private static final String QUERY_FAILED = "Query failed: ";

  private static final int STREAMING_ROWS_PER_FETCH = 1000;

  private static final String ANY_SQL = "{0} = ANY ({1})";
  private static final String JSON_AGG_SQL = "jsonb_agg(item)";
  private static final String ROW_TO_JSON_SQL = "to_jsonb(item)";
  private static final String ITEM = "item";
  private static final Name ARRAY_ELEMENT = name("range_element", "v");
  private static final String BETWEEN_ERROR_MESSAGE =
      "Operator BETWEEEN a AND b expects even number of parameters to define each pair of a,b. Found: %s";

  private static final Logger logger = LoggerFactory.getLogger(SqlQuery.class);

  private final SqlSchemaMetadata schema;
  private final Supplier<DSLContext> jooq;
  private final List<String> tableAliasList = new LinkedList<>();

  public SqlQuery(SqlSchemaMetadata schema, String field) {
    this(schema, field, schema::getJooq);
  }

  /** Runs all its queries with the given jOOQ context, such as the one of an open transaction. */
  public SqlQuery(SqlSchemaMetadata schema, String field, Supplier<DSLContext> jooq) {
    super(field);
    this.schema = schema;
    this.jooq = requireNonNull(jooq);
  }

  public SqlQuery(SqlSchemaMetadata schema, String field, SelectColumn[] selection) {
    this(schema, field);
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
      jooq.get()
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
    checkRowFilterPermitted(table, filter);
    String tableAlias = "root-" + table.getTableName();

    // if empty selection, we will add the default selection here, incl File and Refback
    // will generally be all you need
    if (select.getColumnNames().isEmpty()) {
      for (Column c :
          table.getColumns().stream()
              .filter(SqlQuery::isVisible)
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
        jooq.get()
            .select(rowSelectFields(table, tableAlias, select))
            .from(tableWithInheritanceJoin(table).as(alias(tableAlias)));

    // joins for refback selection
    from = refJoins(table, tableAlias, from, select, new ArrayList<>());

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

  private static boolean isVisible(Column column) {
    return !column.isReference() || canViewLink(column);
  }

  private void checkHasViewPermission(SqlTableMetadata table) {
    if (!canView(table)) {
      throw new MolgenisException(
          "Cannot retrieve rows: requires VIEWER permission for table: " + table.getTableName());
    }
  }

  private List<Field<?>> rowSelectFields(
      TableMetadata table, String tableAlias, SelectColumn selection) {

    List<Field<?>> fields = new ArrayList<>();
    for (SelectColumn select : selection.getSubselect()) {
      Column column = getSelectedColumn(table, select.getColumn());
      if (column.isReference()) {
        checkViewLinkPermitted(column);
      }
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
    DSLContext sql = jooq.get();

    // get the table from root select
    SqlTableMetadata table = schema.getTableMetadata(select.getColumn());
    if (table == null && select.getColumn().endsWith("_agg")) {
      table =
          schema.getTableMetadata(select.getColumn().substring(0, select.getColumn().length() - 4));
    } else if (table == null && select.getColumn().endsWith("_groupBy")) {
      table =
          schema.getTableMetadata(select.getColumn().substring(0, select.getColumn().length() - 8));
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
    } else {
      // select all on root level as default
      if (select.getSubselect().isEmpty()) {
        for (Column c : table.getColumns()) {
          if (!c.isHeading() && isVisible(c)) {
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
    checkRowFilterPermitted(table, filters);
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
    DSLContext jooq = this.jooq.get();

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

  /** The rows of the table that match filter and search, as the row query selects them. */
  public SelectConditionStep<Record> filteredRows(
      SqlTableMetadata table, String alias, Filter filter, String[] searchTerms) {
    return jsonFilterQuery(table, List.of(asterisk()), null, alias, alias, filter, searchTerms);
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
      conditions.add(whereSearch(table, filterAlias, searchTerms));
    }
    if (column != null) {
      conditions.add(refJoinCondition(column, alias(tableAlias), alias(filterAlias)));
    }

    // create the subquery
    if (!conditions.isEmpty()) {
      return jooq.get()
          .select(selection)
          .from(tableWithInheritanceJoin(table).as(alias(filterAlias)))
          .where(conditions);
    } else {
      return (SelectConditionStep<Record>)
          jooq.get().select(selection).from(tableWithInheritanceJoin(table).as(alias(filterAlias)));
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
          boolean isCorrelated = c.isRefback() && c.getRefBackColumn().isRef();
          SelectSelectStep subQuery =
              (SelectSelectStep<?>)
                  jsonFilterQuery(
                      (SqlTableMetadata) c.getRefTable(),
                      isCorrelated ? c : column,
                      isCorrelated ? subAlias : tableAlias,
                      subAlias,
                      f,
                      new String[0]);
          conditions.add(whereColumnInSubquery(c, subQuery, subAlias));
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
          return whereSearch(table, subAlias, toStringArray(filter.getValues()));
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

  /** Each term must be in the own fields of the row, or in a row that a visible link points to. */
  private Condition whereSearch(TableMetadata table, String tableAlias, String... terms) {
    return and(
        Arrays.stream(terms).map(term -> whereTermIsFound(table, tableAlias, term)).toList());
  }

  /**
   * PostgreSQL cannot combine the indexes of several tables in one condition, and an array with
   * many keys inside an "or" does not fit in memory. Both are therefore a part of a union of keys.
   */
  private Condition whereTermIsFound(TableMetadata table, String tableAlias, String term) {
    List<TableMetadata> levels = new ArrayList<>();
    for (TableMetadata level = table; level != null; level = level.getInheritedTable()) {
      levels.add(level);
    }
    Map<Table<Record>, FoundKeys> keys = new HashMap<>();
    List<Column> largeArrays = new ArrayList<>();
    for (TableMetadata level : levels) {
      for (Column link : searchedLinks(level)) {
        TableMetadata linked = link.getRefTable();
        FoundKeys found =
            keys.computeIfAbsent(
                linked.getJooqTable(), name -> firstKeys(selectKeys(linked, term)));
        if (link.isRefArray() && found.isMany() && !table.getPrimaryKeyFields().isEmpty()) {
          largeArrays.add(link);
        }
      }
    }
    boolean fewKeys = keys.values().stream().noneMatch(FoundKeys::isMany);
    if (largeArrays.isEmpty() && (levels.size() == 1 || !fewKeys)) {
      return or(
          levels.stream()
              .map(level -> whereLevelMatches(level, tableAlias, term, keys, largeArrays))
              .toList());
    }
    List<Select<Record>> found = new ArrayList<>();
    for (TableMetadata level : levels) {
      String levelAlias = tableAlias + "-" + level.getTableName();
      found.add(
          selectKeys(
              level, levelAlias, whereLevelMatches(level, levelAlias, term, keys, largeArrays)));
    }
    for (Column link : largeArrays) {
      String linkAlias = tableAlias + "-" + link.getTableName() + "-" + link.getName();
      FoundKeys linkedKeys = keys.get(link.getRefTable().getJooqTable());
      found.add(
          selectKeys(link.getTable(), linkAlias, whereLinkPointsTo(link, linkAlias, linkedKeys)));
    }
    List<Field<?>> primaryKey = new ArrayList<>();
    for (Field<?> key : table.getPrimaryKeyFields()) {
      primaryKey.add(field(name(alias(tableAlias), key.getName())));
    }
    return row(primaryKey).in(found.stream().reduce(Select::unionAll).orElseThrow());
  }

  private Condition whereLevelMatches(
      TableMetadata level,
      String tableAlias,
      String term,
      Map<Table<Record>, FoundKeys> keys,
      List<Column> largeArrays) {
    List<Condition> matches = new ArrayList<>();
    matches.add(searchText(level, tableAlias).likeIgnoreCase("%" + term + "%"));
    for (Column link : searchedLinks(level)) {
      if (!largeArrays.contains(link)) {
        matches.add(
            whereLinkPointsTo(link, tableAlias, keys.get(link.getRefTable().getJooqTable())));
      }
    }
    return or(matches);
  }

  private Select<Record> selectKeys(TableMetadata table, String tableAlias, Condition where) {
    return DSL.select(table.getPrimaryKeyFields())
        .from(table.getJooqTable().as(alias(tableAlias)))
        .where(where);
  }

  private Field<?> searchText(TableMetadata table, String tableAlias) {
    return field(name(alias(tableAlias), searchColumnName(table.getTableName())));
  }

  /** A key that a level has from the table it inherits from is searched at that table. */
  private static List<Column> searchedLinks(TableMetadata level) {
    return level.getStoredColumns().stream()
        .filter(column -> column.isReference() && !isInSearchText(column) && isVisible(column))
        .filter(column -> level.getInheritedTable() == null || column.getKey() != 1)
        .toList();
  }

  /** An index helps only when there are few keys, so it reads some of them first. */
  private FoundKeys firstKeys(Select<?> keys) {
    return new FoundKeys(
        keys, jooq.get().selectFrom(keys.asTable(KEYS)).limit(MAX_KEYS_FOR_OVERLAP + 1).fetch());
  }

  private record FoundKeys(Select<?> all, Result<?> first) {
    boolean isMany() {
      return first.size() > MAX_KEYS_FOR_OVERLAP;
    }
  }

  /** An ontology is searched by all its text, and another table only by its key. */
  private Select<Record> selectKeys(TableMetadata table, String term) {
    String tableAlias = "searched-" + table.getTableName();
    String pattern = "%" + term + "%";
    Condition inText = searchText(table, tableAlias).likeIgnoreCase(pattern);
    List<Condition> matches = new ArrayList<>();
    if (table.getTableType() == TableType.ONTOLOGIES) {
      matches.add(inText);
    } else {
      List<Field<?>> ownKey = new ArrayList<>();
      for (Column key : table.getPrimaryKeyColumns()) {
        if (key.isReference()) {
          matches.add(
              whereLinkPointsTo(key, tableAlias, firstKeys(selectKeys(key.getRefTable(), term))));
        } else {
          ownKey.add(field(name(alias(tableAlias), key.getName())));
        }
      }
      if (!ownKey.isEmpty()) {
        Field<String> keyText = field("concat_ws(' ', {0})", String.class, list(ownKey));
        matches.add(and(inText, keyText.likeIgnoreCase(pattern)));
      }
    }
    return selectKeys(table, tableAlias, or(matches));
  }

  private Condition whereLinkPointsTo(Column link, String tableAlias, FoundKeys keys) {
    if (link.isRefArray()) {
      return whereRefArrayContainsAny(link, tableAlias, keys);
    }
    List<Reference> references = link.getReferences();
    if (keys.isMany()) {
      List<Field<?>> fields = new ArrayList<>();
      references.forEach(ref -> fields.add(field(name(alias(tableAlias), ref.getColumnName()))));
      return row(fields).in(keys.all());
    }
    List<Condition> eachKey = new ArrayList<>();
    for (Record key : keys.first()) {
      eachKey.add(
          and(
              references.stream()
                  .map(
                      ref ->
                          field(name(alias(tableAlias), ref.getColumnName()))
                              .eq(key.get(ref.getReferencedColumnName())))
                  .toList()));
    }
    return eachKey.isEmpty() ? falseCondition() : or(eachKey);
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
              ? getSelectedColumn(
                  table, select.getColumn().replace("_agg", "").replace("_groupBy", ""))
              : getSelectedColumn(table, select.getColumn());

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
    DSLContext jooq = this.jooq.get();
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
    checkAggregateFilterPermitted(table, filters);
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
          Column c = getSelectedColumn(table, sub.getColumn());
          if (c.isReference()) {
            checkViewLinkPermitted(c);
          }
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
      case AGGREGATOR, RANGE ->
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
    DSLContext jooq = this.jooq.get();
    String subAlias = tableAlias + (column != null ? "-" + column.getName() : "");

    if (!PermissionEvaluator.canCount(getSchema(), table)) {
      throw new MolgenisException(
          "Need permission >= COUNT to perform group by queries on table: " + table.getTableName());
    }

    checkAggregateFilterPermitted(table, filter);

    if (!groupBy.has(COUNT_FIELD) && !groupBy.has(SUM_FIELD)) {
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
                  Column col = getSelectedColumn(table, sub.getColumn());
                  sumFields.add(
                      key(col.getIdentifier())
                          .value(field("SUM({0})", field(name(alias(subAlias), col.getName())))));
                  nonArraySourceFields.add(col.getJooqField());
                });
        aggregationFields.add(jsonObject(sumFields).as(field.getColumn()));
      } else {
        Column col = getSelectedColumn(table, field.getColumn());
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
    List<Field<?>> groupByPositions =
        IntStream.rangeClosed(aggregationFields.size() + 1, selectFields.size())
            .<Field<?>>mapToObj(DSL::inline)
            .toList();
    return field(
            jooq.select(field(JSON_AGG_SQL))
                .from(
                    jooq.select(selectFields)
                        .from(sourceQuery.asTable(name(tableAlias)))
                        .groupBy(groupByPositions)
                        .orderBy(orderByFields)
                        .asTable(ITEM)))
        .as(convertToCamelCase(groupBy.getColumn()));
  }

  public static Table<Record> tableWithInheritanceJoin(TableMetadata table) {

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
      SelectColumn selection,
      List<String> aliasList) {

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
                              (reference.isOverlappingRef()
                                      ? field(name(reference.getColumnName()))
                                      : field(UNNEST_0, name(reference.getColumnName())))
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

  public static Condition refJoinCondition(Column column, String tableAlias, String subAlias) {
    List<Condition> foreignKeyMatch = new ArrayList<>();

    if (column.isRef()) {
      if (column.getReferences().size() == 1) {
        Reference ref = column.getReferences().get(0);
        foreignKeyMatch.add(
            field(name(subAlias, ref.getReferencedColumnName()))
                .eq(field(name(tableAlias, ref.getColumnName()))));
      } else {
        foreignKeyMatch.add(
            and(
                // at least one column not null
                or(
                    column.getReferences().stream()
                        .map(ref -> field(name(tableAlias, ref.getColumnName())).isNotNull())
                        .toList()),
                // and matches on values or nulls
                and(
                    column.getReferences().stream()
                        .map(
                            ref ->
                                field(name(subAlias, ref.getReferencedColumnName()))
                                    .eq(field(name(tableAlias, ref.getColumnName()))))
                        .toList())));
      }
    } else if (column.isRefArray()) {
      if (column.getReferences().size() == 1) {
        Reference ref = column.getReferences().get(0);
        // simple array comparison
        foreignKeyMatch.add(
            condition(
                ANY_SQL,
                name(subAlias, ref.getReferencedColumnName()),
                name(tableAlias, ref.getColumnName())));
      } else {
        // expensive 'in' query to enable join on all fields
        List<Field<Object>> to =
            column.getReferences().stream()
                .map(ref -> field(name(subAlias, ref.getReferencedColumnName()).toString()))
                .toList();

        List<Field<Object>> unnest =
            column.getReferences().stream()
                .map(
                    r ->
                        r.isOverlappingRef()
                            ? field(name(tableAlias, r.getColumnName()))
                            : field(UNNEST_0, name(tableAlias, r.getColumnName())))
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
                        field(name(subAlias, ref.getColumnName()))
                            .eq(field(name(tableAlias, ref.getReferencedColumnName()))))
                .toList());
      } else if (refBack.isRefArray()) {
        foreignKeyMatch.add(refArrayBackCondition(refBack, tableAlias, subAlias));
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

  private static Condition refArrayBackCondition(
      Column refBack, String tableAlias, String subAlias) {
    List<Reference> references = refBack.getReferences();
    if (references.size() == 1) {
      Reference ref = references.get(0);
      return condition(
          ANY_SQL,
          field(name(tableAlias, ref.getReferencedColumnName())),
          field(name(subAlias, ref.getColumnName())));
    }
    List<Condition> eachPartHeld = new ArrayList<>();
    List<Field<Object>> key = new ArrayList<>();
    List<Field<Object>> held = new ArrayList<>();
    for (Reference ref : references) {
      Field<Object> keyPart = field(name(tableAlias, ref.getReferencedColumnName()));
      Field<Object> column = field(name(subAlias, ref.getColumnName()));
      key.add(keyPart);
      if (ref.isOverlappingRef()) {
        eachPartHeld.add(keyPart.eq(column));
        held.add(column);
      } else {
        eachPartHeld.add(condition(ANY_SQL, keyPart, column));
        held.add(field(UNNEST_0, column));
      }
    }
    // each part alone also matches keys no row holds, so it only narrows what the unnest checks
    return and(eachPartHeld).and(row(key).in(DSL.select(held)));
  }

  private Condition whereConditions(
      TableMetadata table, String tableAlias, Filter filter, String[] searchTerms) {
    String[] words =
        Arrays.stream(searchTerms)
            .flatMap(term -> Stream.of(term.split(" ")))
            .toArray(String[]::new);
    Condition searchCondition = words.length == 0 ? null : whereSearch(table, tableAlias, words);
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
    } else if (isSearch(filters)) {
      conditions.add(whereSearch(table, tableAlias, toStringArray(filters.getValues())));
    } else {
      Column column =
          getColumnByName(
              table,
              filters.getColumn(),
              filters.getSubfilters().isEmpty() ? filters.getOperator() : null);
      if (!filters.getSubfilters().isEmpty()) {
        if (column.isReference()) {
          return exists(
              jsonFilterQuery(
                  (SqlTableMetadata) column.getRefTable(),
                  column,
                  tableAlias,
                  tableAlias + "-" + column.getName(),
                  filters,
                  new String[0]));
        }
        if (column.isFile()) {
          Filter sub = filters.getSubfilter("id");
          if (sub != null && EQUALS.equals(sub.getOperator())) {
            conditions.add(field(name(column.getName())).in(sub.getValues()));
          } else {
            throw new MolgenisException("Invalid filter for file");
          }
        }
      } else {
        conditions.add(
            whereColumnOperator(tableAlias, column, filters.getOperator(), filters.getValues()));
      }
    }
    return conditions.isEmpty() ? null : and(conditions);
  }

  private static boolean isSearch(Filter filter) {
    return TEXT_SEARCH_COLUMN_NAME.equals(filter.getColumn())
        && List.of(TEXT_SEARCH, TRIGRAM_SEARCH).contains(filter.getOperator());
  }

  private Condition whereColumnOperator(
      String tableAlias, Column column, Operator operator, Object[] values) {
    String fromAlias = alias(tableAlias);
    Name columnName = name(fromAlias, column.getName());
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
    if (IN_BIN.equals(operator)) {
      return whereColumnInBin(columnName, column, values);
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
        return whereContainsAnyOrEquals(fromAlias, columnName, column, values);
      case NOT_EQUALS: // non_equals to be deprecated for ref columns,
        return or(
            whereColumnIsNullOrNotNull(fromAlias, columnName, column, new Boolean[] {true}),
            not(whereContainsAnyOrEquals(fromAlias, columnName, column, values)));
      case MATCH_ALL:
        return whereColumnContainsAll(fromAlias, columnName, column, values);
      case IS_NULL:
        return whereColumnIsNullOrNotNull(fromAlias, columnName, column, values);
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
        return whereColumnContainsAnyTerm(tableAlias, column, INCLUDING_PARENTS_FUNCTION, values);
      case SEARCH_INCLUDING_PARENTS:
        return whereColumnContainsAnyTerm(
            tableAlias, column, SEARCH_INCLUDING_PARENTS_FUNCTION, values);
      case MATCH_ANY_INCLUDING_CHILDREN:
        return whereColumnContainsAnyTerm(tableAlias, column, INCLUDING_CHILDREN_FUNCTION, values);
      case MATCH_PATH:
        return or(
            whereColumnContainsAnyTerm(tableAlias, column, INCLUDING_PARENTS_FUNCTION, values),
            whereColumnContainsAnyTerm(tableAlias, column, INCLUDING_CHILDREN_FUNCTION, values));
      default:
        throw new MolgenisException("Unknown operator: " + operator);
    }
  }

  private Condition whereColumnContainsAnyTerm(
      String tableAlias, Column column, String termsFunction, Object[] values) {
    Select<?> terms =
        DSL.select(
            field(
                    "unnest({0}({1},{2},{3}))",
                    name("MOLGENIS", termsFunction),
                    value(column.getRefSchemaName()),
                    value(column.getRefTableName()),
                    value(toStringArray(values)))
                .as("name"));
    return column.isArray()
        ? whereRefArrayContainsAny(column, tableAlias, terms)
        : condition("{0} = ANY(ARRAY({1}))", name(alias(tableAlias), column.getName()), terms);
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
    }
    Condition isNotEmpty =
        type.isReference()
            ? and(
                columnMetadata.getReferences().stream()
                    .map(
                        ref ->
                            hasValue(
                                name(tableAlias, ref.getColumnName()),
                                type.isArray() && !ref.isOverlappingRef()))
                    .toList())
            : hasValue(columnName, type.isArray());
    return Boolean.TRUE.equals(values[0]) ? not(isNotEmpty) : isNotEmpty;
  }

  private static Condition hasValue(Name columnName, boolean isArray) {
    return isArray
        ? condition("({0} IS NOT NULL AND {0} <> '{}')", field(columnName))
        : field(columnName).isNotNull();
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
                        isAnyOf(
                            field(name(columnDefinition.getRefTable().getPrimaryKeys().get(0))),
                            (Object[])
                                getTypedValue(values, columnDefinition.getPrimitiveColumnType()))));
      } else {
        return row(columnDefinition.getTable().getPrimaryKeyFields())
            .in(
                getRefBackSelect(columnDefinition)
                    .where(
                        row(columnDefinition.getRefBackColumn().getTable().getPrimaryKeyFields())
                            .in(
                                selectFrom(
                                    getRefBackKeyValuesAsTempTable(
                                        tableAlias, columnDefinition, values)))));
      }
    } else if (type.isArray()) {
      return condition("{0} && {1}", field(columnName), values);
    } else {
      return isAnyOf(field(columnName), values);
    }
  }

  private static Condition isAnyOf(Field<?> field, Object[] values) {
    // PostgreSQL estimates the rows of "= value" much better than those of "= ANY (one value)"
    return values.length == 1
        ? condition("{0} = {1}", field, value(values[0]))
        : condition(ANY_SQL, field, values);
  }

  private static @NotNull Condition whereColumnContainsAll(
      String tableAlias, Name columnName, Column columnMetadata, Object[] values) {
    ColumnType type = columnMetadata.getColumnType().getBaseType();
    if (type.isRefArray()) {
      if (columnMetadata.getReferences().size() == 1) {
        return condition(
            "{0} <@ {1}",
            getTypedValue(values, columnMetadata.getPrimitiveColumnType()), field(columnName));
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
      if (values.length == 0) {
        return trueCondition();
      } else if (columnMetadata.getReferences().size() == 1) {
        return whereRefBackLinksAll(columnMetadata, values);
      } else {
        SelectConditionStep<Record> refBackSelect = getRefbackQuery(tableAlias, columnMetadata);
        List<Field> compositeKeyFields =
            columnMetadata.getReferences().stream()
                .map(
                    ref ->
                        field(
                            name(ref.getReferencedColumnName()),
                            ref.getJooqType().getArrayBaseType()))
                .toList();
        return notExists(
            selectOne()
                .from(getRefBackKeyValuesAsTempTable(tableAlias, columnMetadata, values))
                .where(row(compositeKeyFields).notIn(refBackSelect)));
      }
    } else if (type.isArray()) {
      return condition("{0} <@ {1}", values, field(columnName));
    } else {
      throw new MolgenisException("Can apply CONTAINS_ALL only to array columns");
    }
  }

  /** Rows whose refback links all values, grouped so Postgres needs no subquery per row. */
  private static Condition whereRefBackLinksAll(Column refBackColumn, Object[] values) {
    Field<Object> linkedKey = field(name(refBackColumn.getRefTable().getPrimaryKeys().get(0)));
    String linkedKeyAlias = REFBACK_PREFIX + linkedKey.getName();
    List<Field<?>> rowKey = refBackKeyFields(refBackColumn.getRefBackColumn());
    Object[] typedValues = (Object[]) getTypedValue(values, refBackColumn.getPrimitiveColumnType());
    Table<Record> links =
        DSL.select(rowKey)
            .select(linkedKey.as(name(linkedKeyAlias)))
            .from(tableWithInheritanceJoin(refBackColumn.getRefTable()))
            .where(condition(ANY_SQL, linkedKey, (Object) typedValues))
            .asTable("links");
    List<Field<?>> linksRowKey =
        rowKey.stream().<Field<?>>map(f -> links.field(f.getName())).toList();
    return row(refBackColumn.getTable().getPrimaryKeyFields())
        .in(
            DSL.select(linksRowKey)
                .from(links)
                .groupBy(linksRowKey)
                .having(
                    countDistinct(links.field(linkedKeyAlias))
                        .eq((int) Arrays.stream(typedValues).distinct().count())));
  }

  private static @NotNull SelectConditionStep<Record> getRefbackQuery(
      String tableAlias, Column columnMetadata) {
    Column refBack = columnMetadata.getRefBackColumn();
    SelectJoinStep<Record> refBackSelect =
        DSL.select(refBack.getTable().getPrimaryKeyFields())
            .from(tableWithInheritanceJoin(columnMetadata.getRefTable()));
    if (refBack.isRef()) {
      return refBackSelect.where(
          and(
              refBack.getReferences().stream()
                  .map(
                      ref ->
                          field(name(ref.getColumnName()))
                              .eq(field(name(tableAlias, ref.getReferencedColumnName()))))
                  .toList()));
    }
    // equality on the joined unnest lets Postgres hash it; a correlated IN (select unnest) loops
    List<Reference> arrayParts =
        refBack.getReferences().stream().filter(ref -> !ref.isOverlappingRef()).toList();
    return refBackSelect
        .crossJoin(getUnnestedRefArrayAsTable(tableAlias, arrayParts))
        .where(
            and(
                refBack.getReferences().stream()
                    .map(
                        ref ->
                            field(
                                    name(
                                        ref.isOverlappingRef()
                                            ? ref.getColumnName()
                                            : UNNESTED_PREFIX + ref.getColumnName()))
                                .eq(field(name(tableAlias, ref.getReferencedColumnName()))))
                    .toList()));
  }

  private static Condition whereColumnBetween(Name columnName, boolean isArray, Object[] values) {
    Field<Object> field = isArray ? field(ARRAY_ELEMENT) : field(columnName);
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
    return whereAnyRange(columnName, isArray, conditions);
  }

  private static Condition whereColumnInBin(Name columnName, Column column, Object[] values) {
    ColumnType type = column.getColumnType();
    Field<Object> field = type.isArray() ? field(ARRAY_ELEMENT) : field(columnName);
    List<Condition> bins =
        Arrays.stream(values)
            .map(value -> GroupByBin.of(column, String.valueOf(value)).holds(field, type))
            .toList();
    return whereAnyRange(columnName, type.isArray(), bins);
  }

  private static Condition whereAnyRange(
      Name columnName, boolean isArray, List<Condition> conditions) {
    Condition ranges = or(conditions);
    if (!isArray || conditions.isEmpty()) {
      return ranges;
    }
    return condition(
        "exists (select 1 from unnest({0}) as range_element(v) where {1})", columnName, ranges);
  }

  private Condition whereColumnInSubquery(Column c, SelectSelectStep subQuery, String outerAlias) {
    if (c.isRefArray()) {
      return whereRefArrayContainsAny(c, outerAlias, subQuery);
    } else if (c.isRefback()) {
      Column refBack = c.getRefBackColumn();
      if (refBack.isRef()) {
        return exists(subQuery);
      }
      return row(c.getTable().getPrimaryKeyFields())
          .in(
              DSL.select(refBackKeyFields(refBack))
                  .from(refBack.getJooqTable())
                  .where(row(refBack.getTable().getPrimaryKeyFields()).in(subQuery)));
    } else {
      // normal ref
      List<Field> refs = c.getReferences().stream().map(Reference::getJooqField).toList();
      return row(refs).in(subQuery);
    }
  }

  /**
   * Reads the keys first, because a subquery that depends on the row runs again for each row. An
   * overlap uses the index on the array, but compares each array with all keys. With many keys it
   * is faster to join the elements of all arrays with the keys.
   */
  private Condition whereRefArrayContainsAny(Column column, String tableAlias, Select<?> keys) {
    return whereRefArrayContainsAny(column, tableAlias, firstKeys(keys));
  }

  private Condition whereRefArrayContainsAny(Column column, String tableAlias, FoundKeys keys) {
    List<Reference> ownReferences =
        column.getReferences().stream().filter(ref -> !ref.isOverlappingRef()).toList();
    if (ownReferences.size() == 1 && !keys.isMany()) {
      return whereArrayOverlaps(column, tableAlias, ownReferences.getFirst(), keys.first());
    }
    return whereArrayElementIsIn(column, tableAlias, keys.all());
  }

  /** One overlap for each combination of values in the columns that the key shares with the row. */
  private Condition whereArrayOverlaps(
      Column column, String tableAlias, Reference array, Result<?> keys) {
    List<Reference> sharedReferences =
        column.getReferences().stream().filter(Reference::isOverlappingRef).toList();
    Map<List<Object>, List<Object>> elementsPerSharedKey = new LinkedHashMap<>();
    for (Record key : keys) {
      List<Object> sharedKey =
          sharedReferences.stream().map(ref -> key.get(ref.getReferencedColumnName())).toList();
      elementsPerSharedKey
          .computeIfAbsent(sharedKey, k -> new ArrayList<>())
          .add(key.get(array.getReferencedColumnName()));
    }
    List<Condition> overlaps = new ArrayList<>();
    elementsPerSharedKey.forEach(
        (sharedKey, elements) -> {
          List<Condition> conditions = new ArrayList<>();
          for (int i = 0; i < sharedKey.size(); i++) {
            Name sharedColumn = name(alias(tableAlias), sharedReferences.get(i).getColumnName());
            conditions.add(field(sharedColumn).eq(sharedKey.get(i)));
          }
          Name arrayColumn = name(alias(tableAlias), array.getColumnName());
          DataType<?> arrayType = array.getJooqField().getDataType();
          conditions.add(condition("{0} && {1}", arrayColumn, val(elements.toArray(), arrayType)));
          overlaps.add(and(conditions));
        });
    return overlaps.isEmpty() ? falseCondition() : or(overlaps);
  }

  /** Rows without a primary key can only be tested one by one. */
  private Condition whereArrayElementIsIn(Column column, String tableAlias, Select<?> keys) {
    List<Field<?>> primaryKey = column.getTable().getPrimaryKeyFields();
    boolean perRow = primaryKey.isEmpty();
    List<Field<?>> elementFields = new ArrayList<>();
    List<Field<?>> elementKey = new ArrayList<>();
    List<Field<?>> selectedKey = new ArrayList<>();
    for (Reference ref : column.getReferences()) {
      Name element = name("element_" + elementKey.size());
      Name refColumn =
          perRow ? name(alias(tableAlias), ref.getColumnName()) : name(ref.getColumnName());
      elementFields.add(
          (ref.isOverlappingRef() ? field(refColumn) : field(UNNEST_0, refColumn)).as(element));
      elementKey.add(field(element));
      selectedKey.add(field(name(ref.getReferencedColumnName())));
    }
    Condition elementIsSelected =
        row(elementKey).in(DSL.select(selectedKey).from(keys.asTable(KEYS)));
    if (perRow) {
      return exists(
          selectFrom(DSL.select(elementFields).asTable("elements")).where(elementIsSelected));
    }
    List<Field<?>> outerKey = new ArrayList<>();
    primaryKey.forEach(key -> outerKey.add(field(name(alias(tableAlias), key.getName()))));
    Table<Record> elements =
        DSL.select(primaryKey)
            .select(elementFields)
            .from(tableWithInheritanceJoin(column.getTable()))
            .asTable("elements");
    return row(outerKey).in(DSL.select(primaryKey).from(elements).where(elementIsSelected));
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
    return DSL.select(refBackKeyFields(column.getRefBackColumn()))
        .from(tableWithInheritanceJoin(column.getRefTable()));
  }

  private static List<Field<?>> refBackKeyFields(Column refBack) {
    return refBack.getReferences().stream()
        .<Field<?>>map(
            bref ->
                bref.isRef() || bref.isOverlappingRef()
                    ? field(name(bref.getColumnName()))
                    : field(UNNEST_0, name(bref.getColumnName())).as(name(bref.getColumnName())))
        .toList();
  }

  private static Table<Record> getUnnestedRefArrayAsTable(String subAlias, Column containsColumn) {
    return getUnnestedRefArrayAsTable(subAlias, containsColumn.getReferences());
  }

  private static Table<Record> getUnnestedRefArrayAsTable(
      String subAlias, List<Reference> references) {
    return references.stream()
        .map(
            ref ->
                unnest(field(name(ref.getColumnName()), ref.getJooqType()))
                    .withOrdinality()
                    .as(
                        subAlias + "_" + ref.getColumnName() + "_unnested",
                        UNNESTED_PREFIX + ref.getColumnName(),
                        "ordinality"))
        .reduce(Table::naturalJoin)
        .orElseThrow(() -> new IllegalStateException("No references available"));
  }

  private static @NotNull List<Field> getUnnestedRefArrayFields(Column containsColumn) {
    return containsColumn.getReferences().stream()
        .map(
            ref ->
                field(
                    name(UNNESTED_PREFIX + ref.getColumnName()),
                    ref.getJooqType().getArrayBaseType()))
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

  private static Column getSelectedColumn(TableMetadata table, String columnName) {
    checkStoredNamePermitted(table, columnName);
    return getColumnByName(table, columnName);
  }

  /** Key values of the rows a refback links to, named after the linking table's own columns. */
  private static Table<Record> getRefBackKeyValuesAsTempTable(
      String subAlias, Column refBackColumn, Object[] values) {
    List<Reference> references = refBackColumn.getReferences();
    return DSL.values(
            Arrays.stream(values)
                .map(
                    value ->
                        row(
                            references.stream()
                                .map(
                                    ref -> {
                                      DataType<?> type = ref.getJooqType().getArrayBaseDataType();
                                      return val(
                                          ((Row) value)
                                              .get(ref.getReferencedColumnName(), type.getType()),
                                          type);
                                    })
                                .toArray(Field[]::new)))
                .toArray(RowN[]::new))
        .as(
            subAlias + "_" + refBackColumn.getName() + "_values",
            references.stream().map(Reference::getReferencedColumnName).toArray(String[]::new));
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
    if (column == null
        || (isRowQuery
            && column.isReference()
            && !column.isRefback()
            && rowQueryOperator != IS_NULL)) {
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
