package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.JoinType.JOIN;
import static org.jooq.JoinType.LEFT_OUTER_JOIN;
import static org.jooq.impl.DSL.and;
import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.lateral;
import static org.jooq.impl.DSL.list;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.selectDistinct;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.trueCondition;
import static org.molgenis.emx2.sql.SqlQuery.AGGREGATE_RANGE_STEPSIZE;
import static org.molgenis.emx2.sql.SqlQuery.UNNEST_0;
import static org.molgenis.emx2.sql.SqlQuery.refJoinCondition;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;
import static org.molgenis.emx2.sql.cube.CubeColumn.fieldsFrom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Record1;
import org.jooq.Select;
import org.jooq.SelectQuery;
import org.jooq.SortField;
import org.jooq.Table;
import org.jooq.WithStep;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedAggregate;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedDimension;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedLabel;

class CubeSqlBuilder {

  private final CubeSelection selection;
  private final SelectedTable base;
  private final FilteredRows filteredRows;
  private final Name groups;
  private final Name countedRows;
  private final Name elements;
  private final List<PartialAggregate> partialAggregates = new ArrayList<>();
  private final Map<SelectedTable, Name> aggregatedTables = new LinkedHashMap<>();
  private final Map<ListTableCte, Name> listTableAliases = new LinkedHashMap<>();

  @Nullable private SetsOfLinks sets;

  private record ListTableCte(SelectedTable list, @Nullable SelectedTable aggregated) {}

  /** What a part of the statement reads: the groups, one set of links, or an aggregated table. */
  private record Part(@Nullable SelectedTable aggregated, boolean isOneSet) {
    private static final Part GROUPS = new Part(null, false);
    private static final Part ONE_SET = new Part(null, true);
  }

  CubeSqlBuilder(CubeSelection selection, SqlQuery filters) {
    this.selection = requireNonNull(selection);
    this.base = selection.base();
    this.filteredRows = new FilteredRows(selection, filters);
    this.groups = selection.uniqueTableAlias("groups");
    this.countedRows = selection.uniqueTableAlias("counted_rows");
    this.elements = selection.uniqueTableAlias("elements");
    for (SelectedTable table : base.withLinkedTables()) {
      if (table == base || table.aggregates().isEmpty()) {
        continue;
      }
      if (table.hasOneBaseRow()) {
        table.aggregates().forEach(aggregate -> addPartialAggregate(table, aggregate));
      } else {
        aggregatedTables.put(table, selection.uniqueTableAlias(table.name() + "_aggregates"));
      }
    }
    this.sets = setsOfLinks();
  }

  @Nullable
  private SetsOfLinks setsOfLinks() {
    SelectedTable list = SetsOfLinks.firstListBehindARef(base);
    if (list == null || !aggregatedTables.isEmpty()) {
      return null;
    }
    return new SetsOfLinks(
        list,
        selection.uniqueTableAlias(list.name() + "_sets"),
        selection.uniqueColumnAlias("set_number"),
        selection.uniqueTableAlias("sets"),
        selection.uniqueTableAlias("links"));
  }

  private void addPartialAggregate(SelectedTable table, SelectedAggregate aggregate) {
    Name valueCount = selection.uniqueColumnAlias(aggregate.alias().last() + "_values");
    partialAggregates.add(new PartialAggregate(table, aggregate, valueCount));
  }

  private List<PartialAggregate> partialAggregatesFrom(SelectedTable table) {
    return partialAggregates.stream().filter(partial -> table.isOnPathTo(partial.table())).toList();
  }

  /** Tells whether the lookup per set saves work, or is null when this cube has no such lookup. */
  @Nullable
  Select<Record1<Boolean>> valuesShareSetsSelect(DSLContext jooq) {
    return sets == null
        ? null
        : with(jooq, listTableCtes()).select(sets.areShared()).from(sets.linksPerValue());
  }

  Select<Record> cubeSelectWithoutSets(DSLContext jooq) {
    sets = null;
    return cubeSelect(jooq);
  }

  Select<Record> cubeSelect(DSLContext jooq) {
    List<CommonTableExpression<?>> ctes = listTableCtes();
    aggregatedTables
        .keySet()
        .forEach(aggregated -> ctes.addAll(listTableCtes(base, new Part(aggregated, false))));
    if (sets == null) {
      ctes.add(groups.as(groupsSelect(Part.GROUPS, noCondition())));
    } else {
      Condition isInNoSet = fieldSeenFrom(base, sets.listTable().hasRowsColumn()).isNull();
      ctes.add(sets.setsCte());
      ctes.add(groups.as(countPerSetSelect().unionAll(groupsSelect(Part.GROUPS, isInNoSet))));
    }
    aggregatedTables.forEach(
        (aggregated, alias) -> ctes.add(alias.as(aggregatesSelect(aggregated))));
    SelectQuery<Record> cube =
        with(jooq, ctes)
            .select(resultFields())
            .from(labelJoins(aggregateJoins(table(groups))))
            .orderBy(orderFields())
            .getQuery();
    int oneTooMany = CubeLimits.MAX_GROUPS + 1;
    cube.addLimit(selection.limit() > 0 ? Math.min(selection.limit(), oneTooMany) : oneTooMany);
    if (selection.offset() > 0) {
      cube.addOffset(selection.offset());
    }
    return cube;
  }

  private WithStep with(DSLContext jooq, List<CommonTableExpression<?>> ctes) {
    return ancestorsCtes().isEmpty() ? jooq.with(ctes) : jooq.withRecursive(ctes);
  }

  private List<CommonTableExpression<?>> listTableCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>(ancestorsCtes());
    result.addAll(filteredRows.keyCtes());
    result.addAll(listTableCtes(base, Part.GROUPS));
    return result;
  }

  private List<CommonTableExpression<?>> ancestorsCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (SelectedTable table : base.withLinkedTables()) {
      if (table.level() != null) {
        result.add(table.level().ancestorsCte());
      }
    }
    return result;
  }

  private Select<Record> countPerSetSelect() {
    // offset 0 keeps the lookup apart, or PostgreSQL may run it once per variable
    Table<?> counts =
        select(asterisk())
            .from(sets.distinctSets())
            .crossJoin(lateral(groupsSelect(Part.ONE_SET, noCondition()).asTable(countedRows)))
            .offset(inline(0))
            .asTable(countedRows);
    List<Field<?>> fields = new ArrayList<>();
    for (CubeColumn column : base.groupingColumns()) {
      Name source = sets.hasColumn(column) ? sets.alias() : countedRows;
      fields.add(column.fieldFrom(source).as(column.alias()));
    }
    base.aggregates()
        .forEach(aggregate -> fields.add(field(countedRows.append(aggregate.alias()))));
    partialAggregates.forEach(
        partial -> fields.add(field(countedRows.append(partial.aggregate().alias()))));
    return select(fields).from(counts).join(table(sets.alias())).on(sets.sameSet(countedRows));
  }

  private Select<Record> groupsSelect(Part part, Condition condition) {
    List<Field<?>> grouping = new ArrayList<>();
    List<Field<?>> fields = new ArrayList<>();
    for (CubeColumn column : base.groupingColumns()) {
      if (sets != null && sets.hasColumn(column)) {
        fields.add(field("null").as(column.alias()));
      } else {
        grouping.add(fieldSeenFrom(base, column));
        fields.add(fieldSeenFrom(base, column).as(column.alias()));
      }
    }
    for (SelectedAggregate aggregate : base.aggregates()) {
      Field<?> column = aggregate.isRowCount() ? null : aggregate.column().sourceField();
      fields.add(aggregateField(aggregate, column));
    }
    for (PartialAggregate partial : partialAggregates) {
      fields.add(partial.totalFrom(base.firstListTableOnPathTo(partial.table()).alias()));
    }
    if (fields.isEmpty()) {
      fields.add(count());
    }
    return select(fields).from(joinedRows(base, part)).where(condition).groupBy(grouping);
  }

  private Select<Record> aggregatesSelect(SelectedTable aggregated) {
    List<CubeColumn> columns = new ArrayList<>(base.groupingColumns());
    columns.addAll(aggregated.aggregateColumns());
    List<Field<?>> distinct = aliasedFields(base, columns);
    Table<?> rows =
        select(distinct)
            .from(joinedRows(base, new Part(aggregated, false)))
            .where(fieldSeenFrom(base, aggregated.rowKey().getFirst()).isNotNull())
            .groupBy(positionsOf(distinct))
            .asTable(countedRows);

    List<Field<?>> grouping = fieldsFrom(countedRows, base.groupingColumns());
    List<Field<?>> fields = new ArrayList<>(grouping);
    for (SelectedAggregate aggregate : aggregated.aggregates()) {
      Field<?> column = aggregate.isRowCount() ? null : aggregate.column().fieldFrom(countedRows);
      fields.add(aggregateField(aggregate, column));
    }
    return select(fields).from(rows).groupBy(grouping);
  }

  private static Field<?> aggregateField(SelectedAggregate aggregate, @Nullable Field<?> column) {
    Field<?> result =
        switch (aggregate.function()) {
          case COUNT, EXISTS, RANGE -> count();
          case SUM -> field("sum({0})", column);
          case AVG -> field("avg({0})", column);
        };
    return result.as(aggregate.alias());
  }

  private Table<?> joinedRows(SelectedTable table, Part part) {
    Table<?> rows =
        table.isBase() && part.isOneSet() ? baseRowsOfOneSet() : filteredRows.rowsOf(table);
    if (table.level() != null) {
      OntologyLevel level = table.level();
      Field<Object> term = table.rowKey().getFirst().sourceField();
      rows = rows.leftJoin(table(level.ancestorsAlias())).on(level.sameTerm(term));
    }
    for (SelectedTable linked : table.linkedTables()) {
      if (!linked.hasDimensions() && !isReadForAggregates(linked, part)) {
        continue;
      }
      Table<?> linkedRows = linked.isList() ? listTable(linked, part) : joinedRows(linked, part);
      Condition isLinked = linked.isList() ? sameParent(linked) : refCondition(linked);
      boolean isOnPathToSets = part.isOneSet() && linked.isOnPathTo(sets.listTable());
      boolean isInnerJoin = isOnPathToSets || (!linked.isList() && linked.needsInnerJoin());
      rows = rows.join(linkedRows, isInnerJoin ? JOIN : LEFT_OUTER_JOIN).on(isLinked);
    }
    for (Map.Entry<Name, Field<Object>> array : table.unnestedArrays().entrySet()) {
      Table<?> elementRows = selectDistinct(array.getValue()).asTable(array.getKey());
      rows = rows.leftJoin(lateral(elementRows)).on(trueCondition());
    }
    return rows;
  }

  private boolean isReadForAggregates(SelectedTable linked, Part part) {
    return part.aggregated() == null
        ? !partialAggregatesFrom(linked).isEmpty()
        : linked.isOnPathTo(part.aggregated());
  }

  private Table<?> baseRowsOfOneSet() {
    if (base.firstListTableOnPathTo(sets.listTable()) == sets.listTable()) {
      return filteredRows.rowsOf(base);
    }
    // offset 0 stops PostgreSQL from looking up base rows one by one when it expects too few
    return select(asterisk())
        .from(filteredRows.rowsOf(base))
        .offset(inline(0))
        .asTable(base.alias());
  }

  private List<CommonTableExpression<?>> listTableCtes(SelectedTable table, Part part) {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (SelectedTable linked : table.linkedTables()) {
      boolean isRead = isReadForAggregates(linked, part);
      if (isRead || (part.aggregated() == null && linked.hasDimensions())) {
        result.addAll(listTableCtes(linked, part));
        if (linked.isList()) {
          result.add(listTableAlias(linked, part.aggregated()).as(listTableSelect(linked, part)));
        }
      }
    }
    return result;
  }

  private Table<?> listTable(SelectedTable list, Part part) {
    if (sets != null && list == sets.listTable()) {
      return part.isOneSet() ? sets.linksOfOneSet() : sets.linksOfAnySet();
    }
    if (part.isOneSet() && list.isOnPathTo(sets.listTable())) {
      return listTableSelect(list, part).asTable(list.alias());
    }
    Name alias = listTableAlias(list, part.aggregated());
    return alias.equals(list.alias()) ? table(alias) : table(alias).as(list.alias());
  }

  private Name listTableAlias(SelectedTable list, @Nullable SelectedTable aggregated) {
    ListTableCte cte = new ListTableCte(list, list.isOnPathTo(aggregated) ? aggregated : null);
    if (!listTableAliases.containsKey(cte)) {
      boolean isFirst = !listTableAliases.containsValue(list.alias());
      listTableAliases.put(cte, isFirst ? list.alias() : selection.uniqueTableAlias(list.name()));
    }
    return listTableAliases.get(cte);
  }

  private Select<Record> listTableSelect(SelectedTable list, Part part) {
    List<CubeColumn> columns = new ArrayList<>(list.groupingColumns());
    if (sets != null && list != sets.listTable() && list.isOnPathTo(sets.listTable())) {
      columns.removeIf(sets::hasColumn);
    }
    if (part.aggregated() != null) {
      columns.addAll(part.aggregated().aggregateColumns());
    }
    Table<?> rows = joinedRows(list, part);
    if (list.parentLinkColumn().isRefArray()) {
      rows = arrayElements(list).join(rows).on(elementCondition(list));
    }
    List<Field<?>> fields = new ArrayList<>(parentKeyFields(list));
    fields.addAll(aliasedFields(list, columns));
    List<PartialAggregate> partials =
        part.aggregated() == null ? partialAggregatesFrom(list) : List.of();
    Condition isBelowFilteredRows = filteredRows.isBelowFilteredRows(list);
    List<Field<?>> positions = positionsOf(fields);
    for (PartialAggregate partial : partials) {
      SelectedTable listBelow = list.firstListTableOnPathTo(partial.table());
      fields.addAll(listBelow == null ? partial.ofRows() : partial.addedUpFrom(listBelow.alias()));
    }
    return select(fields).from(rows).where(isBelowFilteredRows).groupBy(positions);
  }

  /** For "group by", because "select distinct" can be very slow with parallel workers. */
  private static List<Field<?>> positionsOf(List<Field<?>> fields) {
    List<Field<?>> result = new ArrayList<>();
    fields.forEach(field -> result.add(inline(result.size() + 1)));
    return result;
  }

  private List<Field<?>> parentKeyFields(SelectedTable list) {
    if (list.parentLinkColumn().isRefArray()) {
      return fieldsFrom(elements, list.parent().rowKey());
    }
    Column refBack = list.parentLinkColumn().getRefBackColumn();
    List<Field<?>> result = new ArrayList<>();
    for (CubeColumn key : list.parent().rowKey()) {
      for (Reference reference : refBack.getReferences()) {
        if (reference.getReferencedColumnName().equals(key.sourceField().getName())) {
          Field<?> column = list.sourceField(reference.getColumnName());
          result.add(elementOf(reference, refBack, column).as(key.alias()));
        }
      }
    }
    return result;
  }

  private Table<?> arrayElements(SelectedTable list) {
    List<Field<?>> fields = new ArrayList<>();
    List<Field<?>> parentKey = new ArrayList<>();
    for (CubeColumn key : list.parent().rowKey()) {
      Field<?> column = field(name(key.sourceField().getName()));
      parentKey.add(column);
      fields.add(column.as(key.alias()));
    }
    for (Reference reference : list.parentLinkColumn().getReferences()) {
      Field<?> column = field(name(reference.getColumnName()));
      fields.add(
          elementOf(reference, list.parentLinkColumn(), column)
              .as(name(reference.getReferencedColumnName())));
    }
    return select(fields)
        .from(tableWithInheritanceJoin(list.parentLinkColumn().getTable()))
        .where(filteredRows.linksToFilteredRows(list, parentKey))
        .asTable(elements);
  }

  private static Field<?> elementOf(Reference reference, Column column, Field<?> field) {
    return column.isRefArray() && !reference.isOverlappingRef() ? field(UNNEST_0, field) : field;
  }

  private Condition elementCondition(SelectedTable list) {
    return and(
        list.parentLinkColumn().getReferences().stream()
            .map(Reference::getReferencedColumnName)
            .map(column -> list.sourceField(column).eq(field(elements.append(column))))
            .toList());
  }

  private static Condition sameParent(SelectedTable list) {
    return and(
        list.parent().rowKey().stream()
            .map(key -> key.fieldFrom(list.alias()).eq(key.sourceField()))
            .toList());
  }

  private static Condition refCondition(SelectedTable linked) {
    return refJoinCondition(
        linked.parentLinkColumn(), linked.parent().name(), linked.name(), UnaryOperator.identity());
  }

  private static List<Field<?>> aliasedFields(SelectedTable table, List<CubeColumn> columns) {
    List<Field<?>> result = new ArrayList<>();
    columns.forEach(column -> result.add(fieldSeenFrom(table, column).as(column.alias())));
    return result;
  }

  private static Field<?> fieldSeenFrom(SelectedTable table, CubeColumn column) {
    SelectedTable list = table.firstListTableOnPathTo(column.table());
    return list == null ? column.sourceField() : column.fieldFrom(list.alias());
  }

  private Table<?> aggregateJoins(Table<?> answer) {
    Table<?> result = answer;
    for (Name aggregates : aggregatedTables.values()) {
      result = result.leftJoin(table(aggregates)).on(sameGroup(aggregates));
    }
    return result;
  }

  private Condition sameGroup(Name aggregates) {
    if (!base.hasDimensions()) {
      return trueCondition();
    }
    // text compares nulls as equal and allows a hash join, which a record does not
    return condition(
        "cast(row({0}) as text) = cast(row({1}) as text)",
        list(fieldsFrom(groups, base.groupingColumns())),
        list(fieldsFrom(aggregates, base.groupingColumns())));
  }

  private Table<?> labelJoins(Table<?> answer) {
    Table<?> result = answer;
    for (SelectedTable labelled : base.withLinkedTables()) {
      if (!labelled.groupKey().isEmpty()) {
        List<Condition> sameKey = new ArrayList<>();
        for (int i = 0; i < labelled.groupKey().size(); i++) {
          Field<Object> key = labelled.rowKey().get(i).sourceField();
          sameKey.add(key.eq(labelled.groupKey().get(i).fieldFrom(groups)));
        }
        Table<?> labels = tableWithInheritanceJoin(labelled.metadata()).as(labelled.alias());
        result = result.leftJoin(labels).on(and(sameKey));
      }
    }
    return result;
  }

  private List<Field<?>> resultFields() {
    List<Field<?>> result = new ArrayList<>(fieldsFrom(groups, base.groupingColumns()));
    base.aggregates()
        .forEach(
            aggregate -> addAggregate(result, aggregate, field(groups.append(aggregate.alias()))));
    partialAggregates.forEach(
        partial ->
            addAggregate(
                result, partial.aggregate(), field(groups.append(partial.aggregate().alias()))));
    aggregatedTables.forEach(
        (aggregated, alias) ->
            aggregated
                .aggregates()
                .forEach(
                    aggregate ->
                        addAggregate(result, aggregate, linkedAggregate(alias, aggregate))));
    for (SelectedTable table : base.withLinkedTables()) {
      for (SelectedField selected : table.fields().values()) {
        if (selected instanceof SelectedLabel label) {
          result.add(
              field("to_jsonb({0})", label.column().sourceField()).as(label.column().alias()));
        }
      }
    }
    return result;
  }

  private static Field<?> linkedAggregate(Name aggregates, SelectedAggregate aggregate) {
    Field<?> value = field(aggregates.append(aggregate.alias()));
    return aggregate.isRowCount() ? coalesce(value, inline(0L)) : value;
  }

  private static void addAggregate(
      List<Field<?>> fields, SelectedAggregate aggregate, Field<?> value) {
    fields.add(value.as(aggregate.alias()));
    if (aggregate.isShownRounded()) {
      fields.add(
          field(
                  "ceil({0}::numeric / {1}) * {1}",
                  Long.class, value, inline(AGGREGATE_RANGE_STEPSIZE))
              .as(aggregate.shownAlias()));
    }
  }

  private List<SortField<?>> orderFields() {
    List<SortField<?>> result = new ArrayList<>();
    selection.orderBy().forEach((field, order) -> result.add(sorted(orderField(field), order)));
    for (CubeColumn column : base.groupingColumns()) {
      Order order = column.isHasRows() ? Order.DESC : Order.ASC;
      result.add(sorted(column.fieldFrom(groups), order));
    }
    return result;
  }

  private Field<?> orderField(SelectedField selected) {
    return switch (selected) {
      case SelectedDimension dimension -> dimension.column().fieldFrom(groups);
      case SelectedLabel label -> label.column().sourceField();
      case SelectedAggregate aggregate -> field(aggregate.shownAlias());
      default -> throw new MolgenisException("A cube cannot be ordered by " + selected);
    };
  }

  private static SortField<?> sorted(Field<?> field, Order order) {
    return (order == Order.DESC ? field.desc() : field.asc()).nullsLast();
  }
}
