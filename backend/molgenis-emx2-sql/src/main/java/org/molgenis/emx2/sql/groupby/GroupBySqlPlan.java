package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.jooq.Name;

/**
 * Decides how to count a selection: how to count each linked table, which CTEs the list tables
 * need, and if the query can count per link set. It writes no SQL.
 */
class GroupBySqlPlan {

  private final GroupBySelection selection;
  private final GroupBySelectedTable base;
  private final Name groups;
  private final Name countedRows;
  private final Name elements;
  private final List<GroupBySqlPartialAggregate> partialAggregates = new ArrayList<>();
  private final Map<GroupBySelectedTable, Name> aggregatedTables = new LinkedHashMap<>();
  private final List<ListTableCte> listTableCtes = new ArrayList<>();
  @Nullable private final GroupBySqlLinkSets linkSets;

  /**
   * A list table can have one CTE for the groups, and one more for each aggregated table below it.
   */
  private record ListTableCte(
      Name alias, GroupBySelectedTable list, @Nullable GroupBySelectedTable aggregated) {}

  GroupBySqlPlan(GroupBySelection selection) {
    this.selection = requireNonNull(selection);
    this.base = selection.base();
    this.groups = selection.aliases().makeTableAlias("groups");
    this.countedRows = selection.aliases().makeTableAlias("counted_rows");
    this.elements = selection.aliases().makeTableAlias("elements");
    planAggregates();
    planListTableCtes();
    this.linkSets = planLinkSets();
  }

  private GroupBySqlPlan(GroupBySqlPlan other, @Nullable GroupBySqlLinkSets linkSets) {
    this.selection = other.selection;
    this.base = other.base;
    this.groups = other.groups;
    this.countedRows = other.countedRows;
    this.elements = other.elements;
    this.partialAggregates.addAll(other.partialAggregates);
    this.aggregatedTables.putAll(other.aggregatedTables);
    this.listTableCtes.addAll(other.listTableCtes);
    this.linkSets = linkSets;
  }

  /** The same plan without a lookup per set of links. */
  GroupBySqlPlan withoutLinkSets() {
    return new GroupBySqlPlan(this, null);
  }

  private void planAggregates() {
    for (GroupBySelectedTable table : base.withAllLinkedTables()) {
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
  }

  private void addPartialAggregate(GroupBySelectedTable table, GroupBySelectedAggregate aggregate) {
    Name valueCount = selection.aliases().makeColumnAlias(aggregate.alias().last() + "_values");
    partialAggregates.add(new GroupBySqlPartialAggregate(table, aggregate, valueCount));
  }

  private void planListTableCtes() {
    for (GroupBySelectedTable table : base.withAllLinkedTables()) {
      for (GroupBySelectedPathDimension dimension : table.pathDimensions()) {
        for (GroupBySelectedPath path : dimension.paths()) {
          path.tables().stream()
              .filter(list -> list.isList() && list != path.firstTable())
              .forEach(list -> listTableCtes.add(new ListTableCte(list.alias(), list, null)));
        }
      }
    }
    for (GroupBySelectedTable list : base.withAllLinkedTables()) {
      if (!list.isList()) {
        continue;
      }
      boolean isAliasTaken =
          list.hasDimensions() || isNeededForAggregates(list, GroupBySqlSelectPart.GROUPS);
      if (isAliasTaken) {
        listTableCtes.add(new ListTableCte(list.alias(), list, null));
      }
      for (GroupBySelectedTable aggregated : aggregatedTables.keySet()) {
        if (list.isOnPathTo(aggregated)) {
          Name alias =
              isAliasTaken ? selection.aliases().makeTableAlias(list.name()) : list.alias();
          listTableCtes.add(new ListTableCte(alias, list, aggregated));
          isAliasTaken = true;
        }
      }
    }
  }

  @Nullable
  private GroupBySqlLinkSets planLinkSets() {
    GroupBySelectedTable list = GroupBySqlLinkSets.findFirstListBehindRef(base);
    boolean hasPathDimension =
        base.withAllLinkedTables().stream().anyMatch(table -> !table.pathDimensions().isEmpty());
    if (list == null || hasPathDimension || !aggregatedTables.isEmpty()) {
      return null;
    }
    return new GroupBySqlLinkSets(
        list,
        selection.aliases().makeTableAlias(list.name() + "_sets"),
        selection.aliases().makeColumnAlias("set_number"),
        selection.aliases().makeTableAlias("sets"),
        selection.aliases().makeTableAlias("links"));
  }

  /** True when the pairs of a row and a value of one array are all that the query counts. */
  boolean countsOnlyPairs() {
    List<GroupBySelectedPathDimension> dimensions = base.pathDimensions();
    return dimensions.size() == 1
        && dimensions.getFirst().paths().size() == 1
        && dimensions.getFirst().paths().getFirst().arrayOf(base) != null
        && base.fields().values().stream()
            .allMatch(
                field ->
                    field == dimensions.getFirst() || field instanceof GroupBySelectedAggregate);
  }

  GroupBySelection selection() {
    return selection;
  }

  Name groups() {
    return groups;
  }

  Name countedRows() {
    return countedRows;
  }

  Name elements() {
    return elements;
  }

  @Nullable
  GroupBySqlLinkSets linkSets() {
    return linkSets;
  }

  /** The aggregates of linked tables that add up, because each linked row has one base row. */
  List<GroupBySqlPartialAggregate> partialAggregates() {
    return partialAggregates;
  }

  List<GroupBySqlPartialAggregate> partialAggregatesFrom(GroupBySelectedTable table) {
    return partialAggregates.stream().filter(partial -> table.isOnPathTo(partial.table())).toList();
  }

  /** The other linked tables with aggregates, each with the alias of the CTE that counts it. */
  Map<GroupBySelectedTable, Name> aggregatedTables() {
    return aggregatedTables;
  }

  boolean isNeededForAggregates(GroupBySelectedTable linked, GroupBySqlSelectPart selectPart) {
    return selectPart.aggregated() == null
        ? !partialAggregatesFrom(linked).isEmpty()
        : linked.isOnPathTo(selectPart.aggregated());
  }

  /** Each list table comes after the ones that it reads. */
  List<GroupBySelectedTable> listTablesToRead(GroupBySqlSelectPart selectPart) {
    return listTablesBelow(base, selectPart);
  }

  private List<GroupBySelectedTable> listTablesBelow(
      GroupBySelectedTable table, GroupBySqlSelectPart selectPart) {
    List<GroupBySelectedTable> result = new ArrayList<>();
    for (GroupBySelectedTable linked : table.directLinkedTables()) {
      boolean isRead = isNeededForAggregates(linked, selectPart);
      if (isRead || (selectPart.aggregated() == null && linked.hasDimensions())) {
        result.addAll(listTablesBelow(linked, selectPart));
        if (linked.isList()) {
          result.add(linked);
        }
      }
    }
    return result;
  }

  Name listTableAlias(GroupBySelectedTable list, @Nullable GroupBySelectedTable aggregated) {
    GroupBySelectedTable readFor = list.isOnPathTo(aggregated) ? aggregated : null;
    return listTableCtes.stream()
        .filter(cte -> cte.list() == list && cte.aggregated() == readFor)
        .findFirst()
        .orElseThrow()
        .alias();
  }

  List<GroupByColumn> dimensionsInCte(GroupBySelectedTable list) {
    List<GroupByColumn> result = new ArrayList<>(list.groupingColumns());
    if (linkSets != null && list != linkSets.listTable() && list.isOnPathTo(linkSets.listTable())) {
      result.removeIf(linkSets::isCategoryColumn);
    }
    return result;
  }
}
