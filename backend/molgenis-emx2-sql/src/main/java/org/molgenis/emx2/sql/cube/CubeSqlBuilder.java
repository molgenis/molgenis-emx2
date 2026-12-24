package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.JoinType.JOIN;
import static org.jooq.JoinType.LEFT_OUTER_JOIN;
import static org.jooq.impl.DSL.and;
import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.avg;
import static org.jooq.impl.DSL.ceil;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.lateral;
import static org.jooq.impl.DSL.list;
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
import static org.molgenis.emx2.sql.cube.CubeAggregateFunction.EXISTS;
import static org.molgenis.emx2.sql.cube.CubeColumn.fieldsIn;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Nullable;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Record1;
import org.jooq.Select;
import org.jooq.SortField;
import org.jooq.Table;
import org.jooq.WithStep;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Reference;

/** Writes the parts of the SQL for one selection: the groups, or one subtotal. */
class CubeSqlBuilder {

  private final CubeSelection selection;
  private final CubeSelectedTable base;
  private final CubeSqlFilteredRows filteredRows;
  private final Name groups;
  private final Name countedRows;
  private final Name elements;
  private final List<CubeSqlPartialAggregate> partialAggregates = new ArrayList<>();
  private final Map<CubeSelectedTable, Name> aggregatedTables = new LinkedHashMap<>();
  private final List<ListTableCte> namedListTableCtes = new ArrayList<>();

  /** Null when the cube has no lookup per set of links. */
  @Nullable private final CubeSqlLinkSets sets;

  /**
   * A list table can have one CTE for the groups, and one more for each aggregated table below it.
   */
  private record ListTableCte(
      Name alias, CubeSelectedTable list, @Nullable CubeSelectedTable aggregated) {}

  /** What a part of the statement reads: the groups, one set of links, or an aggregated table. */
  private record SelectPart(@Nullable CubeSelectedTable aggregated, boolean isOneSet) {
    private static final SelectPart GROUPS = new SelectPart(null, false);
    private static final SelectPart ONE_SET = new SelectPart(null, true);
  }

  CubeSqlBuilder(CubeSelection selection, CubeSqlFilteredRows filteredRows) {
    this.selection = requireNonNull(selection);
    this.base = selection.base();
    this.filteredRows = requireNonNull(filteredRows);
    // the groups made these aliases, so this subtotal must not use them for something else
    filteredRows.cteAliases().forEach(alias -> selection.aliases().makeTableAlias(alias.last()));
    this.groups = selection.aliases().makeTableAlias("groups");
    this.countedRows = selection.aliases().makeTableAlias("counted_rows");
    this.elements = selection.aliases().makeTableAlias("elements");
    for (CubeSelectedTable table : base.withAllLinkedTables()) {
      if (table == base || table.aggregates().isEmpty()) {
        continue;
      }
      if (table.belongsToOneBaseRow()) {
        table.aggregates().forEach(aggregate -> addPartialAggregate(table, aggregate));
      } else {
        aggregatedTables.put(
            table, selection.aliases().makeTableAlias(table.name() + "_aggregates"));
      }
    }
    addNamedListTableCtes();
    this.sets = linkSets();
  }

  private CubeSqlBuilder(CubeSqlBuilder other, @Nullable CubeSqlLinkSets sets) {
    this.selection = other.selection;
    this.base = other.base;
    this.filteredRows = other.filteredRows;
    this.groups = other.groups;
    this.countedRows = other.countedRows;
    this.elements = other.elements;
    this.partialAggregates.addAll(other.partialAggregates);
    this.aggregatedTables.putAll(other.aggregatedTables);
    this.namedListTableCtes.addAll(other.namedListTableCtes);
    this.sets = sets;
  }

  boolean hasLinkSets() {
    return sets != null;
  }

  /** The same cube without a lookup per set of links. */
  CubeSqlBuilder withoutLinkSets() {
    return new CubeSqlBuilder(this, null);
  }

  @Nullable
  private CubeSqlLinkSets linkSets() {
    CubeSelectedTable list = CubeSqlLinkSets.findFirstListBehindRef(base);
    if (list == null || !aggregatedTables.isEmpty()) {
      return null;
    }
    return new CubeSqlLinkSets(
        list,
        selection.aliases().makeTableAlias(list.name() + "_sets"),
        selection.aliases().makeColumnAlias("set_number"),
        selection.aliases().makeTableAlias("sets"),
        selection.aliases().makeTableAlias("links"));
  }

  private void addNamedListTableCtes() {
    for (CubeSelectedTable list : base.withAllLinkedTables()) {
      if (!list.isList()) {
        continue;
      }
      boolean isAliasTaken = list.hasDimensions() || isNeededForAggregates(list, SelectPart.GROUPS);
      if (isAliasTaken) {
        namedListTableCtes.add(new ListTableCte(list.alias(), list, null));
      }
      for (CubeSelectedTable aggregated : aggregatedTables.keySet()) {
        if (list.isOnPathTo(aggregated)) {
          Name alias =
              isAliasTaken ? selection.aliases().makeTableAlias(list.name()) : list.alias();
          namedListTableCtes.add(new ListTableCte(alias, list, aggregated));
          isAliasTaken = true;
        }
      }
    }
  }

  private void addPartialAggregate(CubeSelectedTable table, CubeSelectedAggregate aggregate) {
    Name valueCount = selection.aliases().makeColumnAlias(aggregate.alias().last() + "_values");
    partialAggregates.add(new CubeSqlPartialAggregate(table, aggregate, valueCount));
  }

  private List<CubeSqlPartialAggregate> partialAggregatesFrom(CubeSelectedTable table) {
    return partialAggregates.stream().filter(partial -> table.isOnPathTo(partial.table())).toList();
  }

  /** Only for a cube with link sets. The answer tells if a lookup per set saves work. */
  Select<Record1<Boolean>> toSelectWhetherSetsAreShared(DSLContext jooq) {
    return with(jooq, listTableCtes()).select(sets.areSharedField()).from(sets.linksPerCategory());
  }

  CubeSelection selection() {
    return selection;
  }

  WithStep withCtes(DSLContext jooq) {
    return with(jooq, ctes(listTableCtes()));
  }

  /** A subtotal reads the list tables of the groups where it can. */
  List<CommonTableExpression<?>> ctesOfSubtotal(Map<Name, Set<Name>> dimensionsInGroups) {
    return ctes(listTableCtesOfSubtotal(dimensionsInGroups));
  }

  /** The aliases of the dimensions in the CTE of each list table. */
  Map<Name, Set<Name>> dimensionsPerListTable() {
    Map<Name, Set<Name>> result = new LinkedHashMap<>();
    listTablesToRead(base, SelectPart.GROUPS)
        .forEach(list -> result.put(list.alias(), dimensionAliases(list)));
    return result;
  }

  Table<?> resultRows() {
    return labelJoins(aggregateJoins(table(groups)));
  }

  private List<CommonTableExpression<?>> ctes(List<CommonTableExpression<?>> listTables) {
    List<CommonTableExpression<?>> ctes = new ArrayList<>(listTables);
    aggregatedTables
        .keySet()
        .forEach(aggregated -> ctes.addAll(listTableCtes(new SelectPart(aggregated, false))));
    if (sets == null) {
      ctes.add(groups.as(groupsSelect(SelectPart.GROUPS, noCondition())));
    } else {
      Condition isInNoSet = fieldSeenFrom(base, sets.listTable().linkedRowExistsColumn()).isNull();
      ctes.add(sets.setsCte());
      ctes.add(groups.as(countPerSetSelect().unionAll(groupsSelect(SelectPart.GROUPS, isInNoSet))));
    }
    aggregatedTables.forEach(
        (aggregated, alias) -> ctes.add(alias.as(aggregatesSelect(aggregated))));
    return ctes;
  }

  private WithStep with(DSLContext jooq, List<CommonTableExpression<?>> ctes) {
    return ancestorsCtes().isEmpty() ? jooq.with(ctes) : jooq.withRecursive(ctes);
  }

  private List<CommonTableExpression<?>> listTableCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>(ancestorsCtes());
    result.addAll(filteredRows.ctes());
    result.addAll(listTableCtes(SelectPart.GROUPS));
    return result;
  }

  /**
   * The list tables of a subtotal. It uses a list table of the groups as it is, or with fewer
   * columns. Partial aggregates do not add up over the rows that a dimension splits, so a list with
   * those gets its own CTE.
   */
  private List<CommonTableExpression<?>> listTableCtesOfSubtotal(
      Map<Name, Set<Name>> dimensionsInGroups) {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (CubeSelectedTable list : listTablesToRead(base, SelectPart.GROUPS)) {
      Set<Name> available = dimensionsInGroups.get(list.alias());
      if (available.equals(dimensionAliases(list))) {
        continue;
      }
      boolean hasFewerColumns =
          available.containsAll(dimensionAliases(list)) && partialAggregatesFrom(list).isEmpty();
      result.add(
          list.alias()
              .as(
                  hasFewerColumns
                      ? selectFromGroupsCte(list)
                      : listTableSelect(list, SelectPart.GROUPS)));
    }
    return result;
  }

  /** Inside this CTE its own name still means the CTE of the groups. */
  private Select<Record> selectFromGroupsCte(CubeSelectedTable list) {
    List<Field<?>> fields = fieldsIn(list.alias(), list.parent().rowKey());
    fields.addAll(fieldsIn(list.alias(), dimensionsInCte(list)));
    return select(fields).from(table(list.alias())).groupBy(positionsOf(fields));
  }

  private Set<Name> dimensionAliases(CubeSelectedTable list) {
    return dimensionsInCte(list).stream().map(CubeColumn::alias).collect(Collectors.toSet());
  }

  private List<CubeColumn> dimensionsInCte(CubeSelectedTable list) {
    List<CubeColumn> result = new ArrayList<>(list.groupingColumns());
    if (sets != null && list != sets.listTable() && list.isOnPathTo(sets.listTable())) {
      result.removeIf(sets::hasColumn);
    }
    return result;
  }

  private List<CommonTableExpression<?>> ancestorsCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (CubeSelectedTable table : base.withAllLinkedTables()) {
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
            .crossJoin(
                lateral(groupsSelect(SelectPart.ONE_SET, noCondition()).asTable(countedRows)))
            .offset(inline(0))
            .asTable(countedRows);
    List<Field<?>> fields = new ArrayList<>();
    for (CubeColumn column : base.groupingColumns()) {
      Name source = sets.hasColumn(column) ? sets.setPerCategory() : countedRows;
      fields.add(column.fieldIn(source).as(column.alias()));
    }
    base.aggregates()
        .forEach(aggregate -> fields.add(field(countedRows.append(aggregate.alias()))));
    partialAggregates.forEach(
        partial -> fields.add(field(countedRows.append(partial.aggregate().alias()))));
    return select(fields)
        .from(counts)
        .join(table(sets.setPerCategory()))
        .on(sets.sameSet(countedRows));
  }

  private Select<Record> groupsSelect(SelectPart selectPart, Condition condition) {
    List<Field<?>> grouping = new ArrayList<>();
    List<Field<?>> fields = new ArrayList<>();
    for (CubeColumn column : base.groupingColumns()) {
      if (sets != null && sets.hasColumn(column)) {
        fields.add(inline((Object) null).as(column.alias()));
      } else {
        grouping.add(fieldSeenFrom(base, column));
        fields.add(fieldSeenFrom(base, column).as(column.alias()));
      }
    }
    for (CubeSelectedAggregate aggregate : base.aggregates()) {
      Field<?> column = aggregate.isRowCount() ? null : aggregate.column().sourceField();
      fields.add(aggregateField(aggregate, column));
    }
    for (CubeSqlPartialAggregate partial : partialAggregates) {
      fields.add(partial.totalFromList(base.findFirstListTableOnPathTo(partial.table()).alias()));
    }
    if (fields.isEmpty()) {
      fields.add(count());
    }
    return select(fields).from(joinedRows(base, selectPart)).where(condition).groupBy(grouping);
  }

  private Select<Record> aggregatesSelect(CubeSelectedTable aggregated) {
    List<CubeColumn> columns = new ArrayList<>(base.groupingColumns());
    columns.addAll(aggregated.aggregateColumns());
    List<Field<?>> distinct = aliasedFields(base, columns);
    Table<?> rows =
        select(distinct)
            .from(joinedRows(base, new SelectPart(aggregated, false)))
            .where(fieldSeenFrom(base, aggregated.rowKey().getFirst()).isNotNull())
            .groupBy(positionsOf(distinct))
            .asTable(countedRows);

    List<Field<?>> grouping = fieldsIn(countedRows, base.groupingColumns());
    List<Field<?>> fields = new ArrayList<>(grouping);
    for (CubeSelectedAggregate aggregate : aggregated.aggregates()) {
      Field<?> column = aggregate.isRowCount() ? null : aggregate.column().fieldIn(countedRows);
      fields.add(aggregateField(aggregate, column));
    }
    return select(fields).from(rows).groupBy(grouping);
  }

  private static Field<?> aggregateField(
      CubeSelectedAggregate aggregate, @Nullable Field<?> column) {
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

  private Table<?> joinedRows(CubeSelectedTable table, SelectPart selectPart) {
    Table<?> rows =
        table.isBase() && selectPart.isOneSet() ? baseRowsOfOneSet() : filteredRows.rowsOf(table);
    if (table.level() != null) {
      CubeOntologyLevel level = table.level();
      Field<Object> term = table.rowKey().getFirst().sourceField();
      rows = rows.leftJoin(table(level.ancestorsAlias())).on(level.sameTerm(term));
    }
    for (CubeSelectedTable linked : table.directLinkedTables()) {
      if (!linked.hasDimensions() && !isNeededForAggregates(linked, selectPart)) {
        continue;
      }
      Table<?> linkedRows =
          linked.isList() ? listTableRows(linked, selectPart) : joinedRows(linked, selectPart);
      CubeSqlUnnestedArray array = linked.unnestedArray();
      if (array != null) {
        rows = rows.leftJoin(lateral(array.numberedElements())).on(array.isFirstPosition());
      }
      Condition isLinked = linked.isList() ? sameParent(linked) : refCondition(linked);
      boolean isOnPathToSets = selectPart.isOneSet() && linked.isOnPathTo(sets.listTable());
      boolean isInnerJoin = isOnPathToSets || (!linked.isList() && linked.isRequiredByItsParent());
      rows = rows.join(linkedRows, isInnerJoin ? JOIN : LEFT_OUTER_JOIN).on(isLinked);
    }
    for (CubeSelected field : table.fields().values()) {
      if (field instanceof CubeSelectedDimension dimension && dimension.elements() != null) {
        rows = rows.leftJoin(lateral(dimension.elements())).on(trueCondition());
      }
    }
    return rows;
  }

  private boolean isNeededForAggregates(CubeSelectedTable linked, SelectPart selectPart) {
    return selectPart.aggregated() == null
        ? !partialAggregatesFrom(linked).isEmpty()
        : linked.isOnPathTo(selectPart.aggregated());
  }

  private Table<?> baseRowsOfOneSet() {
    if (base.findFirstListTableOnPathTo(sets.listTable()) == sets.listTable()) {
      return filteredRows.rowsOf(base);
    }
    // offset 0 stops PostgreSQL from looking up base rows one by one when it expects too few
    return select(asterisk())
        .from(filteredRows.rowsOf(base))
        .offset(inline(0))
        .asTable(base.alias());
  }

  private List<CommonTableExpression<?>> listTableCtes(SelectPart selectPart) {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (CubeSelectedTable list : listTablesToRead(base, selectPart)) {
      result.add(
          listTableAlias(list, selectPart.aggregated()).as(listTableSelect(list, selectPart)));
    }
    return result;
  }

  /** The list tables below this table, with each list table after the ones that it reads. */
  private List<CubeSelectedTable> listTablesToRead(CubeSelectedTable table, SelectPart selectPart) {
    List<CubeSelectedTable> result = new ArrayList<>();
    for (CubeSelectedTable linked : table.directLinkedTables()) {
      boolean isRead = isNeededForAggregates(linked, selectPart);
      if (isRead || (selectPart.aggregated() == null && linked.hasDimensions())) {
        result.addAll(listTablesToRead(linked, selectPart));
        if (linked.isList()) {
          result.add(linked);
        }
      }
    }
    return result;
  }

  private Table<?> listTableRows(CubeSelectedTable list, SelectPart selectPart) {
    if (sets != null && list == sets.listTable()) {
      return selectPart.isOneSet() ? sets.linksOfOneSet() : sets.linksOfAnySet();
    }
    if (selectPart.isOneSet() && list.isOnPathTo(sets.listTable())) {
      return listTableSelect(list, selectPart).asTable(list.alias());
    }
    Name alias = listTableAlias(list, selectPart.aggregated());
    return alias.equals(list.alias()) ? table(alias) : table(alias).as(list.alias());
  }

  private Name listTableAlias(CubeSelectedTable list, @Nullable CubeSelectedTable aggregated) {
    CubeSelectedTable readFor = list.isOnPathTo(aggregated) ? aggregated : null;
    return namedListTableCtes.stream()
        .filter(cte -> cte.list() == list && cte.aggregated() == readFor)
        .findFirst()
        .orElseThrow()
        .alias();
  }

  private Select<Record> listTableSelect(CubeSelectedTable list, SelectPart selectPart) {
    List<CubeColumn> columns = dimensionsInCte(list);
    if (selectPart.aggregated() != null) {
      columns.addAll(selectPart.aggregated().aggregateColumns());
    }
    Table<?> rows = joinedRows(list, selectPart);
    if (list.parentLinkColumn().isRefArray()) {
      rows = arrayElements(list).join(rows).on(elementCondition(list));
    }
    List<Field<?>> fields = new ArrayList<>(parentKeyFields(list));
    fields.addAll(aliasedFields(list, columns));
    List<CubeSqlPartialAggregate> partials =
        selectPart.aggregated() == null ? partialAggregatesFrom(list) : List.of();
    List<Field<?>> positions = positionsOf(fields);
    for (CubeSqlPartialAggregate partial : partials) {
      CubeSelectedTable listBelow = list.findFirstListTableOnPathTo(partial.table());
      fields.addAll(
          listBelow == null ? partial.fromRows() : partial.fromListBelow(listBelow.alias()));
    }
    return select(fields).from(rows).groupBy(positions);
  }

  /** For "group by", because "select distinct" can be very slow with parallel workers. */
  private static List<Field<?>> positionsOf(List<Field<?>> fields) {
    List<Field<?>> result = new ArrayList<>();
    fields.forEach(field -> result.add(inline(result.size() + 1)));
    return result;
  }

  private List<Field<?>> parentKeyFields(CubeSelectedTable list) {
    if (list.parentLinkColumn().isRefArray()) {
      return fieldsIn(elements, list.parent().rowKey());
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

  private Table<?> arrayElements(CubeSelectedTable list) {
    List<Field<?>> fields = new ArrayList<>();
    for (CubeColumn key : list.parent().rowKey()) {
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

  private Condition elementCondition(CubeSelectedTable list) {
    return and(
        list.parentLinkColumn().getReferences().stream()
            .map(Reference::getReferencedColumnName)
            .map(column -> list.sourceField(column).eq(field(elements.append(column))))
            .toList());
  }

  private static Condition sameParent(CubeSelectedTable list) {
    return and(
        list.parent().rowKey().stream()
            .map(key -> key.fieldIn(list.alias()).eq(key.sourceField()))
            .toList());
  }

  private static Condition refCondition(CubeSelectedTable linked) {
    if (linked.unnestedArray() != null) {
      return linked.unnestedArray().isLinkedTo(linked);
    }
    return refJoinCondition(
        linked.parentLinkColumn(), linked.parent().name(), linked.name(), UnaryOperator.identity());
  }

  private static List<Field<?>> aliasedFields(CubeSelectedTable table, List<CubeColumn> columns) {
    List<Field<?>> result = new ArrayList<>();
    columns.forEach(column -> result.add(fieldSeenFrom(table, column).as(column.alias())));
    return result;
  }

  private static Field<?> fieldSeenFrom(CubeSelectedTable table, CubeColumn column) {
    CubeSelectedTable list = table.findFirstListTableOnPathTo(column.table());
    return list == null ? column.sourceField() : column.fieldIn(list.alias());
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
    return field(row(fieldsIn(groups, base.groupingColumns())))
        .cast(CLOB)
        .eq(field(row(fieldsIn(aggregates, base.groupingColumns()))).cast(CLOB));
  }

  private Table<?> labelJoins(Table<?> answer) {
    Table<?> result = answer;
    for (CubeSelectedTable labelled : base.withAllLinkedTables()) {
      if (!labelled.labelKey().isEmpty()) {
        List<Condition> sameKey = new ArrayList<>();
        for (int i = 0; i < labelled.labelKey().size(); i++) {
          Field<Object> key = labelled.rowKey().get(i).sourceField();
          sameKey.add(key.eq(labelled.labelKey().get(i).fieldIn(groups)));
        }
        Table<?> labels = tableWithInheritanceJoin(labelled.metadata()).as(labelled.alias());
        result = result.leftJoin(labels).on(and(sameKey));
      }
    }
    return result;
  }

  List<Field<?>> resultFields() {
    List<Field<?>> result = new ArrayList<>(fieldsIn(groups, base.groupingColumns()));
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
    for (CubeSelectedTable table : base.withAllLinkedTables()) {
      for (CubeSelected selected : table.fields().values()) {
        if (selected instanceof CubeSelectedLabel label) {
          result.add(
              function("to_jsonb", JSONB, label.column().sourceField()).as(label.column().alias()));
        }
      }
    }
    return result;
  }

  private static Field<?> linkedAggregate(Name aggregates, CubeSelectedAggregate aggregate) {
    Field<?> value = field(aggregates.append(aggregate.alias()));
    return aggregate.isRowCount() ? coalesce(value, inline(0L)) : value;
  }

  private static void addAggregate(
      List<Field<?>> fields, CubeSelectedAggregate aggregate, Field<?> value) {
    fields.add(value.as(aggregate.alias()));
    if (aggregate.isShownRounded()) {
      fields.add(
          ceil(value.cast(NUMERIC).div(inline(AGGREGATE_RANGE_STEPSIZE)))
              .mul(inline(AGGREGATE_RANGE_STEPSIZE))
              .coerce(Long.class)
              .as(aggregate.shownAlias()));
    }
  }

  List<SortField<?>> orderFields() {
    List<SortField<?>> result = new ArrayList<>();
    selection.orderBy().forEach((field, order) -> result.add(sorted(orderField(field), order)));
    for (CubeColumn column : base.groupingColumns()) {
      result.add(sorted(column.fieldIn(groups), Order.ASC));
    }
    return result;
  }

  private Field<?> orderField(CubeSelected selected) {
    return switch (selected) {
      case CubeSelectedDimension dimension -> dimension.column().fieldIn(groups);
      case CubeSelectedLabel label -> label.column().sourceField();
      case CubeSelectedAggregate aggregate when aggregate.function() == EXISTS ->
          field(field(aggregate.alias(), Long.class).gt(inline(0L)));
      case CubeSelectedAggregate aggregate -> field(aggregate.shownAlias());
      default -> throw new MolgenisException("A cube cannot be ordered by " + selected);
    };
  }

  private static SortField<?> sorted(Field<?> field, Order order) {
    return (order == Order.DESC ? field.desc() : field.asc()).nullsLast();
  }
}
