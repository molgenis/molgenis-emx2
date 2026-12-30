package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;
import static org.jooq.JoinType.JOIN;
import static org.jooq.JoinType.LEFT_OUTER_JOIN;
import static org.jooq.impl.DSL.and;
import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.avg;
import static org.jooq.impl.DSL.ceil;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.lateral;
import static org.jooq.impl.DSL.max;
import static org.jooq.impl.DSL.min;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.row;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.sum;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.trueCondition;
import static org.jooq.impl.SQLDataType.CLOB;
import static org.jooq.impl.SQLDataType.JSONB;
import static org.jooq.impl.SQLDataType.NUMERIC;
import static org.molgenis.emx2.sql.SqlQuery.AGGREGATE_RANGE_STEPSIZE;
import static org.molgenis.emx2.sql.SqlQuery.UNNEST_0;
import static org.molgenis.emx2.sql.SqlQuery.refJoinCondition;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;
import static org.molgenis.emx2.sql.groupby.GroupByAggregateFunction.EXISTS;
import static org.molgenis.emx2.sql.groupby.GroupByColumn.qualifiedFields;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.SelectQuery;
import org.jooq.SortField;
import org.jooq.Table;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;

/** Makes the one statement of a grouped count, as its plan says. */
final class GroupBySqlBuilder {

  /** One group more than allowed, to notice that there are too many. */
  private static final int ONE_TOO_MANY = GroupBySettings.MAX_GROUPS + 1;

  private final DSLContext jooq;
  private final GroupBySqlPlan plan;
  private final GroupBySelectedTable base;
  private final GroupBySqlFilteredRows filteredRows;
  private final Name groups;
  private final Name countedRows;
  private final Name elements;

  /** Null when the grouped count has no lookup per set of links. */
  @Nullable private final GroupBySqlLinkSets linkSets;

  /**
   * Runs small queries for the filters and the link sets, within the time limit of the grouped
   * count.
   */
  static GroupBySqlBuilder create(
      SqlTableMetadata table, GroupBySelection selection, Supplier<DSLContext> limitedJooq) {
    SqlQuery filters =
        new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName(), limitedJooq);
    GroupBySqlFilteredRows filteredRows = new GroupBySqlFilteredRows(selection, filters);
    GroupBySqlPlan plan = new GroupBySqlPlan(selection);
    GroupBySqlBuilder builder = new GroupBySqlBuilder(table.getJooq(), plan, filteredRows);
    return builder.hasLinkSets() && !builder.areLinkSetsShared(limitedJooq.get())
        ? new GroupBySqlBuilder(table.getJooq(), plan.withoutLinkSets(), filteredRows)
        : builder;
  }

  private GroupBySqlBuilder(
      DSLContext jooq, GroupBySqlPlan plan, GroupBySqlFilteredRows filteredRows) {
    this.jooq = requireNonNull(jooq);
    this.plan = requireNonNull(plan);
    this.base = plan.selection().base();
    this.filteredRows = requireNonNull(filteredRows);
    this.groups = plan.groups();
    this.countedRows = plan.countedRows();
    this.elements = plan.elements();
    this.linkSets = plan.linkSets();
  }

  /** The lookup per link set is a nested loop, so PostgreSQL must be free to use one. */
  boolean hasLinkSets() {
    return linkSets != null;
  }

  /**
   * Only for a grouped count with link sets. A lookup per set saves work when categories share
   * sets.
   */
  private boolean areLinkSetsShared(DSLContext limitedJooq) {
    return limitedJooq
        .fetchSingle(
            jooq.with(createListTableCtes())
                .select(linkSets.areSharedField())
                .from(linkSets.linksPerCategory()))
        .value1();
  }

  Select<Record> toJooqSelect() {
    SelectQuery<Record> result =
        jooq.with(createCtes())
            .select(resultFields())
            .from(groupsWithAggregatesAndLabels())
            .orderBy(orderFields())
            .getQuery();
    int limit = plan.selection().limit();
    result.addLimit(limit > 0 ? Math.min(limit, ONE_TOO_MANY) : ONE_TOO_MANY);
    if (plan.selection().offset() > 0) {
      result.addOffset(plan.selection().offset());
    }
    return result;
  }

  /** The finished groups, joined to what we do not need for the grouping itself. */
  private Table<?> groupsWithAggregatesAndLabels() {
    Table<?> groupsWithAggregates = joinAggregates(table(groups));
    return joinLabels(groupsWithAggregates);
  }

  private List<CommonTableExpression<?>> createCtes() {
    List<CommonTableExpression<?>> ctes = createListTableCtes();
    plan.aggregatedTables()
        .keySet()
        .forEach(
            aggregated ->
                ctes.addAll(createListTableCtes(new GroupBySqlSelectPart(aggregated, false))));
    if (linkSets == null) {
      ctes.add(groups.as(createGroupingSelect(GroupBySqlSelectPart.GROUPS, noCondition())));
    } else {
      Condition isInNoSet =
          fieldSeenFrom(base, linkSets.listTable().linkedRowExistsColumn()).isNull();
      ctes.add(linkSets.createSetsCte());
      ctes.add(
          groups.as(
              createCountPerSetSelect()
                  .unionAll(createGroupingSelect(GroupBySqlSelectPart.GROUPS, isInNoSet))));
    }
    plan.aggregatedTables()
        .forEach((aggregated, alias) -> ctes.add(alias.as(createAggregatesSelect(aggregated))));
    return ctes;
  }

  private List<CommonTableExpression<?>> createListTableCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>(createAncestorsCtes());
    result.addAll(filteredRows.ctes());
    result.addAll(createPathDimensionCtes());
    result.addAll(createListTableCtes(GroupBySqlSelectPart.GROUPS));
    return result;
  }

  private List<CommonTableExpression<?>> createAncestorsCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (GroupBySelectedTable table : base.withAllReadTables()) {
      if (table.level() != null) {
        result.add(table.level().createLevelCte());
      }
      for (GroupBySelectedPathDimension dimension : table.pathDimensions()) {
        if (dimension.parents() != null) {
          result.add(dimension.parents().createParentsCte());
        }
      }
    }
    return result;
  }

  private Select<Record> createCountPerSetSelect() {
    // offset 0 keeps the lookup apart, or PostgreSQL may run it once per variable
    Table<?> counts =
        select(asterisk())
            .from(linkSets.distinctSets())
            .crossJoin(
                lateral(
                    createGroupingSelect(GroupBySqlSelectPart.ONE_SET, noCondition())
                        .asTable(countedRows)))
            .offset(inline(0))
            .asTable(countedRows);
    List<Field<?>> fields = new ArrayList<>();
    for (GroupByColumn column : base.groupingColumns()) {
      Name source = linkSets.isCategoryColumn(column) ? linkSets.setPerCategory() : countedRows;
      fields.add(field(name(source, column.alias())).as(column.alias()));
    }
    base.aggregates().forEach(aggregate -> fields.add(field(name(countedRows, aggregate.alias()))));
    plan.partialAggregates()
        .forEach(partial -> fields.add(field(name(countedRows, partial.aggregate().alias()))));
    return select(fields)
        .from(counts)
        .join(table(linkSets.setPerCategory()))
        .on(linkSets.sameSet(countedRows));
  }

  private Select<Record> createGroupingSelect(
      GroupBySqlSelectPart selectPart, Condition condition) {
    List<Field<?>> grouping = new ArrayList<>();
    List<Field<?>> fields = new ArrayList<>();
    for (GroupByColumn column : base.groupingColumns()) {
      if (linkSets != null && linkSets.isCategoryColumn(column)) {
        fields.add(inline((Object) null).as(column.alias()));
      } else {
        grouping.add(fieldSeenFrom(base, column));
        fields.add(fieldSeenFrom(base, column).as(column.alias()));
      }
    }
    for (GroupBySelectedAggregate aggregate : base.aggregates()) {
      Field<?> column = aggregate.isRowCount() ? null : aggregate.column().sourceField();
      fields.add(aggregateField(aggregate, column));
    }
    for (GroupBySqlPartialAggregate partial : plan.partialAggregates()) {
      fields.add(partial.totalFromList(base.findFirstListTableOnPathTo(partial.table()).alias()));
    }
    if (fields.isEmpty()) {
      fields.add(count());
    }
    return select(fields).from(joinedRows(base, selectPart)).where(condition).groupBy(grouping);
  }

  private Select<Record> createAggregatesSelect(GroupBySelectedTable aggregated) {
    List<GroupByColumn> columns = new ArrayList<>(base.groupingColumns());
    columns.addAll(aggregated.aggregateColumns());
    List<Field<?>> distinct = aliasedFields(base, columns);
    Table<?> rows =
        select(distinct)
            .from(joinedRows(base, new GroupBySqlSelectPart(aggregated, false)))
            .where(fieldSeenFrom(base, aggregated.rowKey().getFirst()).isNotNull())
            .groupBy(positionsOf(distinct))
            .asTable(countedRows);

    List<Field<?>> grouping = qualifiedFields(countedRows, base.groupingColumns());
    List<Field<?>> fields = new ArrayList<>(grouping);
    for (GroupBySelectedAggregate aggregate : aggregated.aggregates()) {
      Field<?> column =
          aggregate.isRowCount() ? null : field(name(countedRows, aggregate.column().alias()));
      fields.add(aggregateField(aggregate, column));
    }
    return select(fields).from(rows).groupBy(grouping);
  }

  private static Field<?> aggregateField(
      GroupBySelectedAggregate aggregate, @Nullable Field<?> column) {
    if (column == null) {
      return count().as(aggregate.alias());
    }
    Field<?> result =
        switch (aggregate.function()) {
          case COUNT, EXISTS, RANGE -> count();
          case SUM -> sum(column.coerce(BigDecimal.class));
          case AVG -> avg(column.coerce(BigDecimal.class));
          case MIN -> min(column);
          case MAX -> max(column);
        };
    return result.as(aggregate.alias());
  }

  private Table<?> joinedRows(GroupBySelectedTable table, GroupBySqlSelectPart selectPart) {
    Table<?> rows =
        table.isBase() && selectPart.isOneSet()
            ? baseRowsOfOneSet()
            : filteredRows.tableToRead(table);
    if (table.level() != null) {
      GroupByOntologyLevel level = table.level();
      Field<Object> term = table.rowKey().getFirst().sourceField();
      rows = rows.leftJoin(table(level.ancestorsAlias())).on(level.sameTerm(term));
    }
    for (GroupBySelectedTable linked : table.directLinkedTables()) {
      if (linked.hasDimensions() || plan.isNeededForAggregates(linked, selectPart)) {
        rows = joinLinkedTable(rows, linked, selectPart);
      }
    }
    for (GroupBySelected field : table.fields().values()) {
      if (field instanceof GroupBySelectedDimension dimension) {
        rows = joinElements(rows, dimension);
      } else if (field instanceof GroupBySelectedPathDimension dimension) {
        rows = joinPathDimension(rows, table, dimension, selectPart);
      }
    }
    return rows;
  }

  private Table<?> joinLinkedTable(
      Table<?> rows, GroupBySelectedTable linked, GroupBySqlSelectPart selectPart) {
    Table<?> linkedRows =
        linked.isList() ? listTableRows(linked, selectPart) : joinedRows(linked, selectPart);
    GroupBySqlUnnestedArray array = linked.unnestedArray();
    Table<?> parentRows =
        array == null
            ? rows
            : rows.leftJoin(lateral(array.numberedElements())).on(array.isFirstPosition());
    Condition isLinked =
        linked.isList() ? sameRow(linked.alias(), linked.parent().rowKey()) : refCondition(linked);
    boolean isOnPathToSets = selectPart.isOneSet() && linked.isOnPathTo(linkSets.listTable());
    boolean isInnerJoin = isOnPathToSets || (!linked.isList() && linked.isRequiredByItsParent());
    return parentRows.join(linkedRows, isInnerJoin ? JOIN : LEFT_OUTER_JOIN).on(isLinked);
  }

  private Table<?> joinPathDimension(
      Table<?> rows,
      GroupBySelectedTable table,
      GroupBySelectedPathDimension dimension,
      GroupBySqlSelectPart selectPart) {
    if (dimension.pairs() != null) {
      return rows.leftJoin(table(dimension.pairs())).on(sameRow(dimension.pairs(), table.rowKey()));
    }
    GroupBySelectedTable first = dimension.paths().getFirst().firstTable();
    return first == null ? rows : joinLinkedTable(rows, first, selectPart);
  }

  private static Table<?> joinElements(Table<?> rows, GroupBySelectedDimension dimension) {
    return dimension.elements() == null
        ? rows
        : rows.leftJoin(lateral(dimension.elements())).on(trueCondition());
  }

  private List<CommonTableExpression<?>> createPathDimensionCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (GroupBySelectedTable table : base.withAllLinkedTables()) {
      for (GroupBySelectedPathDimension dimension : table.pathDimensions()) {
        if (dimension.pairs() == null) {
          continue;
        }
        for (GroupBySelectedPath path : dimension.paths()) {
          // the last list first, because the one before it reads it
          for (GroupBySelectedTable list : path.tables().reversed()) {
            if (list.isList() && list != path.firstTable()) {
              result.add(list.alias().as(createListTableSelect(list, GroupBySqlSelectPart.GROUPS)));
            }
          }
        }
        result.add(dimension.pairs().as(createPairsSelect(table, dimension)));
      }
    }
    return result;
  }

  /** Each row of the table with each value that any path reaches, or that every path reaches. */
  private Select<Record> createPairsSelect(
      GroupBySelectedTable table, GroupBySelectedPathDimension dimension) {
    if (dimension.namedGroups() != null && dimension.namedGroups().collectsOtherValues()) {
      return createPairsWithOtherSelect(table, dimension);
    }
    if (dimension.paths().size() == 1) {
      SelectQuery<Record> pairs = createPathSelect(table, dimension, dimension.paths().getFirst());
      pairs.addGroupBy(positionsOf(List.of(pairs.fields())));
      return pairs;
    }
    return createMergedPathsSelect(table, dimension);
  }

  /** Collects the other values last, so that with every path a row still needs a shared value. */
  private Select<Record> createPairsWithOtherSelect(
      GroupBySelectedTable table, GroupBySelectedPathDimension dimension) {
    Table<?> values = createMergedPathsSelect(table, dimension).asTable(countedRows);
    List<Field<?>> fields = new ArrayList<>(qualifiedFields(countedRows, table.rowKey()));
    Name alias = dimension.columns().getFirst().alias();
    Field<Integer> number = field(name(countedRows, alias), Integer.class);
    fields.add(coalesce(number, dimension.namedGroups().numberOfOther()).as(alias));
    return select(fields).from(values).groupBy(positionsOf(fields));
  }

  private Select<Record> createMergedPathsSelect(
      GroupBySelectedTable table, GroupBySelectedPathDimension dimension) {
    Select<Record> result = null;
    for (GroupBySelectedPath path : dimension.paths()) {
      Select<Record> pairs = createPathSelect(table, dimension, path);
      if (result == null) {
        result = pairs;
      } else {
        result = dimension.needsEveryPath() ? result.intersect(pairs) : result.union(pairs);
      }
    }
    return result;
  }

  private SelectQuery<Record> createPathSelect(
      GroupBySelectedTable table,
      GroupBySelectedPathDimension dimension,
      GroupBySelectedPath path) {
    GroupBySelectedTable first = path.firstTable();
    boolean startsAtList = first != null && first.isList();
    List<Field<?>> fields = new ArrayList<>();
    Table<?> rows;
    if (startsAtList) {
      rows = rowsOfList(first, GroupBySqlSelectPart.GROUPS);
      fields.addAll(parentKeyFields(first));
    } else {
      rows =
          first == null
              ? joinElements(filteredRows.tableToRead(table), path.ownDimension())
              : joinLinkedTable(
                  filteredRows.tableToRead(table), first, GroupBySqlSelectPart.GROUPS);
      fields.addAll(aliasedFields(table, table.rowKey()));
    }
    List<Field<?>> values = new ArrayList<>();
    for (GroupByColumn value : path.values()) {
      values.add(fieldSeenFrom(startsAtList ? first : table, value));
    }
    GroupByOntologyLevel parents = dimension.parents();
    if (parents != null) {
      // a term has a key of one column, so there is one value
      Field<Object> term = values.getFirst().coerce(Object.class);
      rows = rows.join(table(parents.ancestorsAlias())).on(parents.sameTerm(term));
      values = List.of(parents.ancestor());
    }
    fields.addAll(createGroupFields(dimension, values));
    return select(fields).from(rows).where(values.getFirst().isNotNull()).getQuery();
  }

  private static List<Field<?>> createGroupFields(
      GroupBySelectedPathDimension dimension, List<Field<?>> value) {
    List<Field<?>> fields = new ArrayList<>();
    if (dimension.namedGroups() == null) {
      fields.addAll(value);
    } else {
      fields.add(dimension.namedGroups().numberOf(value));
      fields.addAll(dimension.namedGroups().partsOutsideGroups(value));
    }
    List<Field<?>> result = new ArrayList<>();
    for (int i = 0; i < fields.size(); i++) {
      List<GroupByColumn> columns = dimension.columns();
      // the values under other have no column in the pairs
      Name alias = i < columns.size() ? columns.get(i).alias() : name("value " + i);
      result.add(fields.get(i).as(alias));
    }
    return result;
  }

  private Table<?> baseRowsOfOneSet() {
    if (base.findFirstListTableOnPathTo(linkSets.listTable()) == linkSets.listTable()) {
      return filteredRows.tableToRead(base);
    }
    // offset 0 stops PostgreSQL from looking up base rows one by one when it expects too few
    return select(asterisk())
        .from(filteredRows.tableToRead(base))
        .offset(inline(0))
        .asTable(base.alias());
  }

  private List<CommonTableExpression<?>> createListTableCtes(GroupBySqlSelectPart selectPart) {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (GroupBySelectedTable list : plan.listTablesToRead(selectPart)) {
      result.add(
          plan.listTableAlias(list, selectPart.aggregated())
              .as(createListTableSelect(list, selectPart)));
    }
    return result;
  }

  private Table<?> listTableRows(GroupBySelectedTable list, GroupBySqlSelectPart selectPart) {
    if (linkSets != null && list == linkSets.listTable()) {
      return selectPart.isOneSet() ? linkSets.linksOfOneSet() : linkSets.linksOfAnySet();
    }
    if (selectPart.isOneSet() && list.isOnPathTo(linkSets.listTable())) {
      return createListTableSelect(list, selectPart).asTable(list.alias());
    }
    Name alias = plan.listTableAlias(list, selectPart.aggregated());
    return alias.equals(list.alias()) ? table(alias) : table(alias).as(list.alias());
  }

  private Select<Record> createListTableSelect(
      GroupBySelectedTable list, GroupBySqlSelectPart selectPart) {
    List<GroupByColumn> columns = plan.dimensionsInCte(list);
    if (selectPart.aggregated() != null) {
      columns.addAll(selectPart.aggregated().aggregateColumns());
    }
    List<Field<?>> fields = new ArrayList<>(parentKeyFields(list));
    fields.addAll(aliasedFields(list, columns));
    List<GroupBySqlPartialAggregate> partials =
        selectPart.aggregated() == null ? plan.partialAggregatesFrom(list) : List.of();
    List<Field<?>> positions = positionsOf(fields);
    for (GroupBySqlPartialAggregate partial : partials) {
      GroupBySelectedTable listBelow = list.findFirstListTableOnPathTo(partial.table());
      fields.addAll(
          listBelow == null ? partial.fromRows() : partial.fromListBelow(listBelow.alias()));
    }
    return select(fields).from(rowsOfList(list, selectPart)).groupBy(positions);
  }

  private Table<?> rowsOfList(GroupBySelectedTable list, GroupBySqlSelectPart selectPart) {
    Table<?> rows = joinedRows(list, selectPart);
    return list.parentLinkColumn().isRefArray()
        ? arrayElements(list).join(rows).on(elementCondition(list))
        : rows;
  }

  /** For "group by", because "select distinct" can be very slow with parallel workers. */
  private static List<Field<?>> positionsOf(List<Field<?>> fields) {
    List<Field<?>> result = new ArrayList<>();
    fields.forEach(field -> result.add(inline(result.size() + 1)));
    return result;
  }

  private List<Field<?>> parentKeyFields(GroupBySelectedTable list) {
    if (list.parentLinkColumn().isRefArray()) {
      return qualifiedFields(elements, list.parent().rowKey());
    }
    Column refBack = list.parentLinkColumn().getRefBackColumn();
    List<Field<?>> result = new ArrayList<>();
    for (GroupByColumn key : list.parent().rowKey()) {
      for (Reference reference : refBack.getReferences()) {
        if (reference.getReferencedColumnName().equals(key.sourceField().getName())) {
          Field<?> column = list.sourceField(reference.getColumnName());
          result.add(elementOf(reference, refBack, column).as(key.alias()));
        }
      }
    }
    return result;
  }

  private Table<?> arrayElements(GroupBySelectedTable list) {
    List<Field<?>> fields = new ArrayList<>();
    for (GroupByColumn key : list.parent().rowKey()) {
      fields.add(field(name(key.sourceField().getName())).as(key.alias()));
    }
    for (Reference reference : list.parentLinkColumn().getReferences()) {
      Field<?> column = field(name(reference.getColumnName()));
      fields.add(
          elementOf(reference, list.parentLinkColumn(), column)
              .as(name(reference.getReferencedColumnName())));
    }
    return select(fields).from(filteredRows.parentRowsToUnnest(list)).asTable(elements);
  }

  private static Field<?> elementOf(Reference reference, Column column, Field<?> field) {
    return column.isRefArray() && !reference.isOverlappingRef() ? field(UNNEST_0, field) : field;
  }

  private Condition elementCondition(GroupBySelectedTable list) {
    return and(
        list.parentLinkColumn().getReferences().stream()
            .map(Reference::getReferencedColumnName)
            .map(column -> list.sourceField(column).eq(field(elements.append(column))))
            .toList());
  }

  private static Condition sameRow(Name cte, List<GroupByColumn> rowKey) {
    return and(
        rowKey.stream().map(key -> field(name(cte, key.alias())).eq(key.sourceField())).toList());
  }

  private static Condition refCondition(GroupBySelectedTable linked) {
    if (linked.unnestedArray() != null) {
      return linked.unnestedArray().isLinkedTo(linked);
    }
    return refJoinCondition(linked.parentLinkColumn(), linked.parent().name(), linked.name());
  }

  private static List<Field<?>> aliasedFields(
      GroupBySelectedTable table, List<GroupByColumn> columns) {
    List<Field<?>> result = new ArrayList<>();
    columns.forEach(column -> result.add(fieldSeenFrom(table, column).as(column.alias())));
    return result;
  }

  private static Field<?> fieldSeenFrom(GroupBySelectedTable table, GroupByColumn column) {
    GroupBySelectedTable list = table.findFirstListTableOnPathTo(column.table());
    return list == null ? column.sourceField() : field(name(list.alias(), column.alias()));
  }

  private Table<?> joinAggregates(Table<?> groupRows) {
    Table<?> result = groupRows;
    for (Name aggregates : plan.aggregatedTables().values()) {
      result = result.leftJoin(table(aggregates)).on(sameGroup(aggregates));
    }
    return result;
  }

  private Condition sameGroup(Name aggregates) {
    if (!base.hasDimensions()) {
      return trueCondition();
    }
    // text compares nulls as equal and allows a hash join, which a record does not
    return field(row(qualifiedFields(groups, base.groupingColumns())))
        .cast(CLOB)
        .eq(field(row(qualifiedFields(aggregates, base.groupingColumns()))).cast(CLOB));
  }

  private Table<?> joinLabels(Table<?> groupRows) {
    Table<?> result = groupRows;
    for (GroupBySelectedTable labelled : base.withAllLinkedTables()) {
      if (!labelled.labelKey().isEmpty()) {
        result = joinLabels(result, labelled.metadata(), labelled.alias(), labelled.labelKey());
      }
      for (GroupBySelectedPathDimension dimension : labelled.pathDimensions()) {
        GroupBySelectedPathDimension.Label label = dimension.label();
        if (label != null) {
          result = joinLabels(result, label.metadata(), label.table(), dimension.valueColumns());
        }
      }
    }
    return result;
  }

  private Table<?> joinLabels(
      Table<?> groupRows, TableMetadata labelled, Name alias, List<GroupByColumn> keyOfGroup) {
    List<Field<?>> keys = labelled.getPrimaryKeyFields();
    List<Condition> sameKey = new ArrayList<>();
    for (int i = 0; i < keys.size(); i++) {
      Field<Object> key = field(alias.append(keys.get(i).getName()));
      sameKey.add(key.eq(field(name(groups, keyOfGroup.get(i).alias()))));
    }
    Table<?> labels = tableWithInheritanceJoin(labelled).as(alias);
    return groupRows.leftJoin(labels).on(and(sameKey));
  }

  private List<Field<?>> resultFields() {
    List<Field<?>> result = new ArrayList<>(qualifiedFields(groups, base.groupingColumns()));
    base.aggregates()
        .forEach(
            aggregate -> addAggregate(result, aggregate, field(name(groups, aggregate.alias()))));
    plan.partialAggregates()
        .forEach(
            partial ->
                addAggregate(
                    result, partial.aggregate(), field(name(groups, partial.aggregate().alias()))));
    plan.aggregatedTables()
        .forEach(
            (aggregated, alias) ->
                aggregated
                    .aggregates()
                    .forEach(
                        aggregate ->
                            addAggregate(result, aggregate, linkedAggregate(alias, aggregate))));
    for (GroupBySelectedTable table : base.withAllLinkedTables()) {
      for (GroupBySelected selected : table.fields().values()) {
        if (selected instanceof GroupBySelectedLabel label) {
          result.add(
              function("to_jsonb", JSONB, label.column().sourceField()).as(label.column().alias()));
        } else if (selected instanceof GroupBySelectedPathDimension dimension
            && dimension.label() != null) {
          GroupBySelectedPathDimension.Label label = dimension.label();
          result.add(field(label.table().append(label.column())).as(label.alias()));
          dimension
              .termFields()
              .forEach(
                  (column, alias) -> {
                    if (alias != null) {
                      result.add(field(label.table().append(column)).as(alias));
                    }
                  });
        }
      }
    }
    return result;
  }

  private static Field<?> linkedAggregate(Name aggregates, GroupBySelectedAggregate aggregate) {
    Field<?> value = field(name(aggregates, aggregate.alias()));
    return aggregate.isRowCount() ? coalesce(value, inline(0L)) : value;
  }

  private static void addAggregate(
      List<Field<?>> fields, GroupBySelectedAggregate aggregate, Field<?> value) {
    fields.add(value.as(aggregate.alias()));
    if (aggregate.isShownRounded()) {
      fields.add(
          ceil(value.cast(NUMERIC).div(inline(AGGREGATE_RANGE_STEPSIZE)))
              .mul(inline(AGGREGATE_RANGE_STEPSIZE))
              .coerce(Long.class)
              .as(aggregate.shownAlias()));
    }
  }

  private List<SortField<?>> orderFields() {
    List<SortField<?>> result = new ArrayList<>();
    plan.selection()
        .orderBy()
        .forEach((field, order) -> result.add(sorted(orderField(field), order)));
    Map<GroupByColumn, Field<?>> termOrder = termOrderFields();
    for (GroupByColumn column : base.groupingColumns()) {
      if (termOrder.containsKey(column)) {
        result.add(sorted(termOrder.get(column), Order.ASC));
      }
      result.add(sorted(field(name(groups, column.alias())), Order.ASC));
    }
    return result;
  }

  /** With the parents counted, the terms come in the order of the ontology. */
  private Map<GroupByColumn, Field<?>> termOrderFields() {
    Map<GroupByColumn, Field<?>> result = new HashMap<>();
    for (GroupBySelectedTable table : base.withAllLinkedTables()) {
      for (GroupBySelectedPathDimension dimension : table.pathDimensions()) {
        GroupBySelectedPathDimension.Label label = dimension.label();
        if (dimension.parents() != null && label != null) {
          result.put(
              dimension.valueColumns().getFirst(),
              field(label.table().append(GroupByOntologyLevel.ORDER)));
        }
      }
    }
    return result;
  }

  private Field<?> orderField(GroupBySelected selected) {
    return switch (selected) {
      case GroupBySelectedDimension dimension -> field(name(groups, dimension.column().alias()));
      case GroupBySelectedLabel label -> label.column().sourceField();
      case GroupBySelectedAggregate aggregate when aggregate.function() == EXISTS ->
          field(field(aggregate.alias(), Long.class).gt(inline(0L)));
      case GroupBySelectedAggregate aggregate -> field(aggregate.shownAlias());
      default -> throw new MolgenisException("A grouped count cannot be ordered by " + selected);
    };
  }

  private static SortField<?> sorted(Field<?> field, Order order) {
    return (order == Order.DESC ? field.desc() : field.asc()).nullsLast();
  }
}
