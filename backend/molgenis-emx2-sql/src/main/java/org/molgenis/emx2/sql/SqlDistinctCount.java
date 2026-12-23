package org.molgenis.emx2.sql;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.*;

import java.sql.SQLException;
import java.util.*;
import java.util.Comparator;
import java.util.function.BinaryOperator;
import org.jooq.*;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.conf.ParamType;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.SQLDataType;
import org.molgenis.emx2.*;
import org.postgresql.PGStatement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Counts distinct rows of the table of a {@link SqlQuery}, in total or per value of a path */
final class SqlDistinctCount {
  private static final String COUNT_ROWS = "count_rows";
  private static final String COUNT_PATH = "count_path";
  private static final String COUNT_PATH_ROWS = "count_path_rows";
  private static final String COUNT_PATH_KEYS = "count_path_keys";
  private static final String COUNT_PATH_KEY = "count_path_key";
  private static final String COUNT_ELEMENTS = "count_elements";
  private static final String COUNT_PAIRS = "count_pairs";
  private static final String COUNT_LABELLED = "count_labelled";
  private static final String COUNT_KEY = "count_key";
  private static final String COUNT_VALUE = "count_value";
  private static final String COUNT_VALUES = "count_values";
  private static final String COUNT_LABEL = "count_label";

  private static final Logger logger = LoggerFactory.getLogger(SqlDistinctCount.class);

  // every value list is one array, so one SQL text: a prepared plan would be reused for any length
  private static final ExecuteListener NEVER_PREPARED_ON_SERVER =
      ExecuteListener.onPrepareEnd(SqlDistinctCount::keepUnprepared);

  private final SqlQuery query;
  private final SqlSchemaMetadata schema;

  SqlDistinctCount(SqlQuery query, SqlSchemaMetadata schema) {
    this.query = requireNonNull(query);
    this.schema = requireNonNull(schema);
  }

  int countDistinct(AggregateLevel atMost) {
    SqlTableMetadata table = queriedTable();
    Field<Integer> count = SqlQuery.getCountField(lowestLevel(atMost, List.of(table)));
    List<SelectFieldOrAsterisk> keys = List.copyOf(table.getPrimaryKeyFields());
    try {
      return plannedForItsValues(table)
          .fetchValue(select(count).from(filteredRows(table, keys).asTable(COUNT_ROWS)));
    } catch (DataAccessException e) {
      throw new SqlMolgenisException(SqlQuery.QUERY_FAILED, e);
    }
  }

  Map<String, Integer> countDistinctPer(CountGroup group, AggregateLevel atMost) {
    Select<Record2<String, Integer>> counts = countPerQuery(group, atMost);
    if (logger.isInfoEnabled()) {
      logger.info("{}", counts.getSQL(ParamType.INLINED));
    }
    Map<String, Integer> result = new LinkedHashMap<>();
    try {
      plannedForItsValues(queriedTable())
          .fetch(counts)
          .forEach(found -> result.put(found.value1(), found.value2()));
    } catch (DataAccessException e) {
      throw new SqlMolgenisException(SqlQuery.QUERY_FAILED, e);
    }
    return result;
  }

  private static DSLContext plannedForItsValues(SqlTableMetadata table) {
    return table.getJooq().configuration().deriveAppending(NEVER_PREPARED_ON_SERVER).dsl();
  }

  private static void keepUnprepared(ExecuteContext context) {
    try {
      context.statement().unwrap(PGStatement.class).setPrepareThreshold(0);
    } catch (SQLException e) {
      throw new MolgenisException(SqlQuery.QUERY_FAILED + "cannot configure the statement", e);
    }
  }

  Select<Record2<String, Integer>> countPerQuery(CountGroup group, AggregateLevel atMost) {
    SqlTableMetadata table = queriedTable();
    AggregateLevel ofQueried = lowestLevel(atMost, List.of(table));
    SqlQuery.requireRange(ofQueried);
    List<String> path = group.path();
    if (path.isEmpty()) {
      throw new MolgenisException(SqlQuery.QUERY_FAILED + "path to group by is empty");
    }
    List<TableMetadata> tables = new ArrayList<>(List.of(table));
    Table<?> joined = table(name(COUNT_ROWS));
    TableMetadata current = table;
    String currentAlias = COUNT_ROWS;
    for (int step = 0; step < path.size() - 1; step++) {
      Column column = pathColumn(current, path.get(step));
      tables.add(column.getTable());
      if (!column.isReference()) {
        throw new MolgenisException(
            SqlQuery.QUERY_FAILED + "path cannot continue after column " + column.getName());
      }
      current = column.getRefTable();
      tables.add(current);
      String nextAlias = COUNT_PATH + step;
      joined = joinStep(joined, column, currentAlias, step);
      currentAlias = nextAlias;
    }
    Column column = pathColumn(current, path.get(path.size() - 1));
    tables.add(column.getTable());
    Field<Object> value = field(name(currentAlias, valueColumnName(column)));
    if (column.isArray()) {
      joined =
          joined
              .leftJoin(
                  table(
                      "lateral unnest({0}) as {1}({2})",
                      value, name(COUNT_ELEMENTS), name(COUNT_VALUE)))
              .on(trueCondition());
      value = field(name(COUNT_ELEMENTS, COUNT_VALUE));
    }
    AggregateLevel level = lowestLevel(ofQueried, tables);
    Field<String> text = valueText(value, column, group.yearsPerGroup());
    return countPerLabel(
        table, joined, text, group.labels(), SqlQuery.getCountField(level), enoughRows(level));
  }

  private static Condition enoughRows(AggregateLevel level) {
    if (level.isAtLeast(AggregateLevel.COUNT)) {
      return noCondition();
    }
    return exists(
        selectOne().from(table(name(COUNT_ROWS))).offset(SqlQuery.AGGREGATE_COUNT_THRESHOLD - 1));
  }

  private Table<?> joinStep(Table<?> joined, Column column, String fromAlias, int step) {
    String toAlias = COUNT_PATH + step;
    Table<?> target = SqlQuery.tableWithInheritanceJoin(column.getRefTable());
    // "= ANY(array)" cannot be hashed or merged, so the arrays are unnested and joined on equality
    if (column.isRefback() && column.getRefBackColumn().isRefArray()) {
      List<Reference> references = column.getRefBackColumn().getReferences();
      String rowsAlias = COUNT_PATH_ROWS + step;
      List<SelectFieldOrAsterisk> fields = new ArrayList<>(List.of(asterisk()));
      fields.addAll(unnestedKeys(references, rowsAlias));
      return joined
          .leftJoin(select(fields).from(target.as(rowsAlias)).asTable(toAlias))
          .on(keysMatch(references, toAlias, fromAlias));
    }
    if (column.isRefArray() && column.getReferences().size() > 1) {
      List<Reference> references = column.getReferences();
      String keysAlias = COUNT_PATH_KEYS + step;
      return joined
          .leftJoin(lateral(select(unnestedKeys(references, fromAlias)).asTable(keysAlias)))
          .on(trueCondition())
          .leftJoin(target.as(toAlias))
          .on(keysMatch(references, keysAlias, toAlias));
    }
    return joined
        .leftJoin(target.as(toAlias))
        .on(query.refJoinCondition(column, fromAlias, toAlias));
  }

  private static List<Field<Object>> unnestedKeys(List<Reference> references, String sourceAlias) {
    List<Field<Object>> keys = new ArrayList<>();
    for (Reference reference : references) {
      Name column = name(sourceAlias, reference.getColumnName());
      Field<Object> part =
          reference.isOverlappingRef() ? field(column) : field(SqlQuery.UNNEST_0, column);
      keys.add(part.as(COUNT_PATH_KEY + keys.size()));
    }
    return keys;
  }

  private static Condition keysMatch(
      List<Reference> references, String keysAlias, String rowAlias) {
    List<Condition> parts = new ArrayList<>();
    for (Reference reference : references) {
      parts.add(
          field(name(keysAlias, COUNT_PATH_KEY + parts.size()))
              .eq(field(name(rowAlias, reference.getReferencedColumnName()))));
    }
    return and(parts);
  }

  private Select<Record2<String, Integer>> countPerLabel(
      SqlTableMetadata table,
      Table<?> joined,
      Field<String> text,
      Map<String, String> labels,
      Field<Integer> count,
      Condition enough) {
    List<Field<?>> rowKeys = new ArrayList<>();
    List<Field<?>> keys = new ArrayList<>();
    List<Field<?>> pairKeys = new ArrayList<>();
    for (Field<?> key : table.getPrimaryKeyFields()) {
      String keyAlias = COUNT_KEY + keys.size();
      rowKeys.add(field(name(COUNT_ROWS, key.getName())));
      keys.add(field(name(COUNT_ROWS, key.getName())).as(keyAlias));
      pairKeys.add(field(name(COUNT_PAIRS, keyAlias)));
    }
    List<Field<?>> pairs = new ArrayList<>(keys);
    pairs.add(text.as(COUNT_VALUE));
    pairs.add(count(text).over(partitionBy(rowKeys)).as(COUNT_VALUES));
    Field<String> pairValue = field(name(COUNT_PAIRS, COUNT_VALUE), String.class);
    List<Field<?>> labelled = new ArrayList<>(pairKeys);
    labelled.add(labelField(pairValue, labels).as(COUNT_LABEL));
    Field<String> label = field(name(COUNT_LABELLED, COUNT_LABEL), String.class);
    // a row with one empty value beside filled ones is not a row without a value
    Condition counted =
        pairValue.isNotNull().or(field(name(COUNT_PAIRS, COUNT_VALUES), Integer.class).eq(0));

    // the check for enough rows reads the filtered rows again: a second reference makes it one scan
    return table
        .getJooq()
        .with(COUNT_ROWS)
        .as(filteredRows(table, List.of(asterisk())))
        .select(label, count)
        .from(
            selectDistinct(labelled)
                .from(select(pairs).from(joined).asTable(COUNT_PAIRS))
                .where(counted)
                .asTable(COUNT_LABELLED))
        .where(label.isNotNull().and(enough))
        .groupBy(label)
        .orderBy(label);
  }

  private static Field<String> labelField(Field<String> value, Map<String, String> labels) {
    Map<String, String> ofValues = new HashMap<>(labels);
    boolean countsEmpty = ofValues.containsKey(null);
    String ofEmpty = ofValues.remove(null);
    Field<String> ofValue =
        ofValues.isEmpty() ? value : choose(value).mapValues(ofValues).otherwise(value);
    if (!countsEmpty) {
      return ofValue;
    }
    return when(value.isNull(), val(ofEmpty, String.class)).otherwise(ofValue);
  }

  private static Field<String> valueText(
      Field<Object> value, Column column, Integer yearsPerGroup) {
    ColumnType type = column.getColumnType().getBaseType();
    boolean isPeriod = ColumnType.PERIOD.equals(type) || ColumnType.PERIOD_ARRAY.equals(type);
    if (yearsPerGroup == null) {
      return isPeriod
          ? function("\"MOLGENIS\".interval_to_iso8601", String.class, value)
          : value.cast(SQLDataType.VARCHAR);
    }
    boolean isDate = ColumnType.DATE.equals(type) || ColumnType.DATE_ARRAY.equals(type);
    if (yearsPerGroup < 1 || !(isPeriod || isDate)) {
      throw new MolgenisException(
          SqlQuery.QUERY_FAILED
              + "cannot count column "
              + column.getName()
              + " in groups of years");
    }
    Field<Integer> years =
        isPeriod
            ? SqlQuery.completedYears(value)
            : field("extract(year from age(current_date, {0}))::int", Integer.class, value);
    return years.div(inline(yearsPerGroup)).mul(inline(yearsPerGroup)).cast(SQLDataType.VARCHAR);
  }

  private SqlTableMetadata queriedTable() {
    SqlTableMetadata table = schema.getTableMetadata(query.getSelect().getColumn());
    if (table == null) {
      throw new MolgenisException(
          SqlQuery.QUERY_FAILED
              + "table "
              + query.getSelect().getColumn()
              + " unknown in schema "
              + schema.getName());
    }
    return table;
  }

  private Select<Record> filteredRows(SqlTableMetadata table, List<SelectFieldOrAsterisk> fields) {
    return query
        .countingConditions()
        .jsonFilterQuery(
            table, fields, null, COUNT_ROWS, COUNT_ROWS, query.getFilter(), query.getSearchTerms());
  }

  private static Column pathColumn(TableMetadata table, String columnName) {
    Column column = table.getColumnByNameIncludingSubclasses(columnName);
    if (column == null) {
      throw new MolgenisException(
          SqlQuery.QUERY_FAILED
              + "column "
              + columnName
              + " is unknown in table "
              + table.getTableName());
    }
    return column;
  }

  private static String valueColumnName(Column column) {
    boolean isKeyOfOtherTable = column.isReference() && !column.isOntology();
    if (column.isRefback()
        || column.isFile()
        || column.isHeading()
        || isKeyOfOtherTable && column.getReferences().size() > 1) {
      throw new MolgenisException(
          SqlQuery.QUERY_FAILED
              + "cannot group by column "
              + column.getName()
              + ", it has no single value");
    }
    // an ontology column stores the term name; asking its references needs access to the ontology
    return isKeyOfOtherTable ? column.getReferences().get(0).getColumnName() : column.getName();
  }

  private AggregateLevel lowestLevel(AggregateLevel atMost, List<TableMetadata> tables) {
    requireNonNull(atMost);
    return tables.stream()
        .map(
            table ->
                PermissionEvaluator.getAggregateLevel(
                    schema.getDatabase().getSchema(table.getSchemaName()), table))
        .reduce(atMost, BinaryOperator.minBy(Comparator.naturalOrder()));
  }
}
