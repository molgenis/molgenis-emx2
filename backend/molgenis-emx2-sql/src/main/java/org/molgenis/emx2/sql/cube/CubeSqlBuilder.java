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
import static org.jooq.impl.DSL.orderBy;
import static org.jooq.impl.DSL.rowNumber;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.selectDistinct;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.trueCondition;
import static org.molgenis.emx2.sql.SqlQuery.AGGREGATE_RANGE_STEPSIZE;
import static org.molgenis.emx2.sql.SqlQuery.UNNEST_0;
import static org.molgenis.emx2.sql.SqlQuery.refJoinCondition;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;
import static org.molgenis.emx2.sql.cube.CubeColumn.columnsToFields;
import static org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction.EXISTS;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
import org.jooq.SelectOrderByStep;
import org.jooq.SelectQuery;
import org.jooq.SelectSelectStep;
import org.jooq.SortField;
import org.jooq.Table;
import org.jooq.WithStep;
import org.jooq.impl.DSL;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedAggregate;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedDimension;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedLabel;

class CubeSqlBuilder {

  static final String SUBTOTAL_NUMBER = "_subtotal";
  private static final String POSITION = "_position";

  private final CubeSelection selection;
  private final CubeSelectedTable base;
  private final CubeSqlFilteredRows filteredRows;
  private final Name groups;
  private final Name countedRows;
  private final Name elements;
  private final List<CubeSqlPartialAggregate> partialAggregates = new ArrayList<>();
  private final Map<CubeSelectedTable, Name> aggregatedTables = new LinkedHashMap<>();
  private final Map<ListTableCte, Name> listTableAliases = new LinkedHashMap<>();

  /** Null when the cube has no lookup per set of links. */
  @Nullable private final CubeSqlLinkSets sets;

  private record ListTableCte(CubeSelectedTable list, @Nullable CubeSelectedTable aggregated) {}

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
    filteredRows.cteAliases().forEach(alias -> selection.makeUniqueTableAlias(alias.last()));
    this.groups = selection.makeUniqueTableAlias("groups");
    this.countedRows = selection.makeUniqueTableAlias("counted_rows");
    this.elements = selection.makeUniqueTableAlias("elements");
    for (CubeSelectedTable table : base.withLinkedTables()) {
      if (table == base || table.aggregates().isEmpty()) {
        continue;
      }
      if (table.hasOneBaseRow()) {
        table.aggregates().forEach(aggregate -> addPartialAggregate(table, aggregate));
      } else {
        aggregatedTables.put(table, selection.makeUniqueTableAlias(table.name() + "_aggregates"));
      }
    }
    addListTableAliases();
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
    this.listTableAliases.putAll(other.listTableAliases);
    this.sets = sets;
  }

  // REVIEW 0240: new.
  boolean hasLinkSets() {
    return sets != null;
  }

  /** The same cube without a lookup per set of links. */
  CubeSqlBuilder withoutLinkSets() {
    return new CubeSqlBuilder(this, null);
  }

  @Nullable
  private CubeSqlLinkSets linkSets() {
    CubeSelectedTable list = CubeSqlLinkSets.firstListBehindARef(base);
    if (list == null || !aggregatedTables.isEmpty()) {
      return null;
    }
    return new CubeSqlLinkSets(
        list,
        selection.makeUniqueTableAlias(list.name() + "_sets"),
        selection.makeUniqueColumnAlias("set_number"),
        selection.makeUniqueTableAlias("sets"),
        selection.makeUniqueTableAlias("links"));
  }

  /** An aggregated table has its own copy of each list table on its path, with its own alias. */
  private void addListTableAliases() {
    for (CubeSelectedTable list : base.withLinkedTables()) {
      if (!list.isList()) {
        continue;
      }
      boolean isAliasTaken = list.hasDimensions() || isNeededForAggregates(list, SelectPart.GROUPS);
      if (isAliasTaken) {
        listTableAliases.put(new ListTableCte(list, null), list.alias());
      }
      for (CubeSelectedTable aggregated : aggregatedTables.keySet()) {
        if (list.isOnPathTo(aggregated)) {
          listTableAliases.put(
              new ListTableCte(list, aggregated),
              isAliasTaken ? selection.makeUniqueTableAlias(list.name()) : list.alias());
          isAliasTaken = true;
        }
      }
    }
  }

  private void addPartialAggregate(CubeSelectedTable table, SelectedAggregate aggregate) {
    Name valueCount = selection.makeUniqueColumnAlias(aggregate.alias().last() + "_values");
    partialAggregates.add(new CubeSqlPartialAggregate(table, aggregate, valueCount));
  }

  private List<CubeSqlPartialAggregate> partialAggregatesFrom(CubeSelectedTable table) {
    return partialAggregates.stream().filter(partial -> table.isOnPathTo(partial.table())).toList();
  }

  /**
   * Null when this cube has no lookup per set, and otherwise the query that tells if it saves work.
   */
  @Nullable
  Select<Record1<Boolean>> toSelectWhetherSetsAreShared(DSLContext jooq) {
    return sets == null
        ? null
        : with(jooq, listTableCtes()).select(sets.areSharedField()).from(sets.linksPerCategory());
  }

  // REVIEW 0240: new.
  /**
   * One statement for the groups and their subtotals, so that PostgreSQL reads the rows once. The
   * column {@link #SUBTOTAL_NUMBER} is 0 for the groups.
   */
  Select<Record> toJooqSelect(DSLContext jooq, List<CubeSqlBuilder> subtotals) {
    if (subtotals.isEmpty()) {
      return toJooqSelect(jooq);
    }
    Set<String> columns = new LinkedHashSet<>(resultColumns());
    subtotals.forEach(subtotal -> columns.addAll(subtotal.resultColumns()));
    // the groups come first and give each column its type. They lack only columns "has_..."
    SelectOrderByStep<Record> result =
        with(jooq, ctes(listTableCtes()))
            .select(numberedFields(0, columns, field("cast(null as boolean)")))
            .from(orderedRows(select(orderedFields())));
    for (int i = 0; i < subtotals.size(); i++) {
      CubeSqlBuilder subtotal = subtotals.get(i);
      SelectSelectStep<Record> ownRows =
          DSL.with(subtotal.ctes(subtotal.listTableCtesFrom(this)))
              .select(subtotal.orderedFields());
      result =
          result.unionAll(
              select(subtotal.numberedFields(i + 1, columns, field("null")))
                  .from(subtotal.orderedRows(ownRows)));
    }
    return result.orderBy(field(name(SUBTOTAL_NUMBER)), field(name(POSITION)));
  }

  // REVIEW 0240: new.
  private Set<String> resultColumns() {
    return resultFields().stream()
        .map(Field::getName)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  // REVIEW 0240: new. The outer select: the number of the subtotal, and each column or an empty
  // one.
  private List<Field<?>> numberedFields(int number, Set<String> columns, Field<?> empty) {
    Set<String> own = resultColumns();
    List<Field<?>> result = new ArrayList<>();
    result.add(inline(number).as(SUBTOTAL_NUMBER));
    result.add(field(name(POSITION)));
    columns.forEach(
        column -> result.add(own.contains(column) ? field(name(column)) : empty.as(column)));
    return result;
  }

  // REVIEW 0240: new. The inner select: the result, with the position of each row.
  private List<Field<?>> orderedFields() {
    List<Field<?>> result = new ArrayList<>(resultFields());
    result.add(rowNumber().over(orderBy(orderFields())).as(POSITION));
    return result;
  }

  // REVIEW 0240: new.
  private Table<?> orderedRows(SelectSelectStep<Record> select) {
    return select.from(resultRows()).limit(oneTooMany()).asTable("ordered_rows");
  }

  private Select<Record> toJooqSelect(DSLContext jooq) {
    SelectQuery<Record> cube =
        with(jooq, ctes(listTableCtes()))
            .select(resultFields())
            .from(resultRows())
            .orderBy(orderFields())
            .getQuery();
    cube.addLimit(selection.limit() > 0 ? Math.min(selection.limit(), oneTooMany()) : oneTooMany());
    if (selection.offset() > 0) {
      cube.addOffset(selection.offset());
    }
    return cube;
  }

  // REVIEW 0240: new. One group more than allowed, to notice that there are too many.
  private static int oneTooMany() {
    return CubeSettings.MAX_GROUPS + 1;
  }

  // REVIEW 0240: new, split off from toJooqSelect.
  private Table<?> resultRows() {
    return labelJoins(aggregateJoins(table(groups)));
  }

  // REVIEW 0240: new, split off from toJooqSelect.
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

  // REVIEW 0240: new.
  /**
   * The list tables of a subtotal. It uses a list table of the groups as it is, or with fewer
   * columns. Partial aggregates do not add up over the rows that a dimension splits, so a list with
   * those gets its own CTE.
   */
  private List<CommonTableExpression<?>> listTableCtesFrom(CubeSqlBuilder groupsCube) {
    Map<Name, Set<Name>> columnsInGroups = new LinkedHashMap<>();
    groupsCube
        .listTablesToRead(groupsCube.base, SelectPart.GROUPS)
        .forEach(list -> columnsInGroups.put(list.alias(), groupsCube.dimensionAliases(list)));
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (CubeSelectedTable list : listTablesToRead(base, SelectPart.GROUPS)) {
      Set<Name> available = columnsInGroups.get(list.alias());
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

  // REVIEW 0240: new.
  /** Inside this CTE its own name still means the CTE of the groups. */
  private Select<Record> selectFromGroupsCte(CubeSelectedTable list) {
    List<Field<?>> fields = columnsToFields(list.alias(), list.parent().rowKey());
    fields.addAll(columnsToFields(list.alias(), dimensionsInCte(list)));
    return select(fields).from(table(list.alias())).groupBy(positionsOf(fields));
  }

  // REVIEW 0240: new.
  private Set<Name> dimensionAliases(CubeSelectedTable list) {
    return dimensionsInCte(list).stream().map(CubeColumn::alias).collect(Collectors.toSet());
  }

  // REVIEW 0240: new, split off from listTableSelect.
  private List<CubeColumn> dimensionsInCte(CubeSelectedTable list) {
    List<CubeColumn> result = new ArrayList<>(list.groupingColumns());
    if (sets != null && list != sets.listTable() && list.isOnPathTo(sets.listTable())) {
      result.removeIf(sets::hasColumn);
    }
    return result;
  }

  private List<CommonTableExpression<?>> ancestorsCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (CubeSelectedTable table : base.withLinkedTables()) {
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
      fields.add(column.fieldFromTable(source).as(column.alias()));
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
    for (CubeSqlPartialAggregate partial : partialAggregates) {
      fields.add(partial.totalFrom(base.firstListTableOnPathTo(partial.table()).alias()));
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

    List<Field<?>> grouping = columnsToFields(countedRows, base.groupingColumns());
    List<Field<?>> fields = new ArrayList<>(grouping);
    for (SelectedAggregate aggregate : aggregated.aggregates()) {
      Field<?> column =
          aggregate.isRowCount() ? null : aggregate.column().fieldFromTable(countedRows);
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
          case MIN -> field("min({0})", column);
          case MAX -> field("max({0})", column);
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
    for (CubeSelectedTable linked : table.linkedTables()) {
      if (!linked.hasDimensions() && !isNeededForAggregates(linked, selectPart)) {
        continue;
      }
      Table<?> linkedRows =
          linked.isList() ? listTableRows(linked, selectPart) : joinedRows(linked, selectPart);
      if (linked.isUnpackedInPlace()) {
        rows = rows.leftJoin(lateral(linked.numberedElements())).on(linked.isFirstPosition());
      }
      Condition isLinked = linked.isList() ? sameParent(linked) : refCondition(linked);
      boolean isOnPathToSets = selectPart.isOneSet() && linked.isOnPathTo(sets.listTable());
      boolean isInnerJoin = isOnPathToSets || (!linked.isList() && linked.isRequiredByItsParent());
      rows = rows.join(linkedRows, isInnerJoin ? JOIN : LEFT_OUTER_JOIN).on(isLinked);
    }
    for (Map.Entry<Name, Field<Object>> array : table.unnestedArrays().entrySet()) {
      Table<?> elementRows = selectDistinct(array.getValue()).asTable(array.getKey());
      rows = rows.leftJoin(lateral(elementRows)).on(trueCondition());
    }
    return rows;
  }

  private boolean isNeededForAggregates(CubeSelectedTable linked, SelectPart selectPart) {
    return selectPart.aggregated() == null
        ? !partialAggregatesFrom(linked).isEmpty()
        : linked.isOnPathTo(selectPart.aggregated());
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

  private List<CommonTableExpression<?>> listTableCtes(SelectPart selectPart) {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    for (CubeSelectedTable list : listTablesToRead(base, selectPart)) {
      result.add(
          listTableAlias(list, selectPart.aggregated()).as(listTableSelect(list, selectPart)));
    }
    return result;
  }

  // REVIEW 0240: new, split off from listTableCtes.
  /** The list tables below this table, with each list table after the ones that it reads. */
  private List<CubeSelectedTable> listTablesToRead(CubeSelectedTable table, SelectPart selectPart) {
    List<CubeSelectedTable> result = new ArrayList<>();
    for (CubeSelectedTable linked : table.linkedTables()) {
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

  // REVIEW 0240: was listTable.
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
    return listTableAliases.get(
        new ListTableCte(list, list.isOnPathTo(aggregated) ? aggregated : null));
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
      CubeSelectedTable listBelow = list.firstListTableOnPathTo(partial.table());
      fields.addAll(listBelow == null ? partial.ofRows() : partial.addedUpFrom(listBelow.alias()));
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
      return columnsToFields(elements, list.parent().rowKey());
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
    return select(fields).from(filteredRows.parentRowsOf(list)).asTable(elements);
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
            .map(key -> key.fieldFromTable(list.alias()).eq(key.sourceField()))
            .toList());
  }

  private static Condition refCondition(CubeSelectedTable linked) {
    if (linked.isUnpackedInPlace()) {
      return linked.isLinkedToElement();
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
    CubeSelectedTable list = table.firstListTableOnPathTo(column.table());
    return list == null ? column.sourceField() : column.fieldFromTable(list.alias());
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
        list(columnsToFields(groups, base.groupingColumns())),
        list(columnsToFields(aggregates, base.groupingColumns())));
  }

  private Table<?> labelJoins(Table<?> answer) {
    Table<?> result = answer;
    for (CubeSelectedTable labelled : base.withLinkedTables()) {
      if (!labelled.groupKey().isEmpty()) {
        List<Condition> sameKey = new ArrayList<>();
        for (int i = 0; i < labelled.groupKey().size(); i++) {
          Field<Object> key = labelled.rowKey().get(i).sourceField();
          sameKey.add(key.eq(labelled.groupKey().get(i).fieldFromTable(groups)));
        }
        Table<?> labels = tableWithInheritanceJoin(labelled.metadata()).as(labelled.alias());
        result = result.leftJoin(labels).on(and(sameKey));
      }
    }
    return result;
  }

  private List<Field<?>> resultFields() {
    List<Field<?>> result = new ArrayList<>(columnsToFields(groups, base.groupingColumns()));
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
    for (CubeSelectedTable table : base.withLinkedTables()) {
      for (CubeSelectedField selected : table.fields().values()) {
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
      result.add(sorted(column.fieldFromTable(groups), Order.ASC));
    }
    return result;
  }

  private Field<?> orderField(CubeSelectedField selected) {
    return switch (selected) {
      case SelectedDimension dimension -> dimension.column().fieldFromTable(groups);
      case SelectedLabel label -> label.column().sourceField();
      case SelectedAggregate aggregate when aggregate.function() == EXISTS ->
          field("{0} > 0", field(aggregate.alias()));
      case SelectedAggregate aggregate -> field(aggregate.shownAlias());
      default -> throw new MolgenisException("A cube cannot be ordered by " + selected);
    };
  }

  private static SortField<?> sorted(Field<?> field, Order order) {
    return (order == Order.DESC ? field.desc() : field.asc()).nullsLast();
  }
}
