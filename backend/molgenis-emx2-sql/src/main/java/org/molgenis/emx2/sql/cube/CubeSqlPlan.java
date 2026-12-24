package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Nullable;
import org.jooq.Name;

/**
 * Decides how to count a selection: how to count each linked table, which CTEs the list tables
 * need, and if the cube can count per link set. It writes no SQL.
 */
class CubeSqlPlan {

  private final CubeSelection selection;
  private final CubeSelectedTable base;
  private final Name groups;
  private final Name countedRows;
  private final Name elements;
  private final List<CubeSqlPartialAggregate> partialAggregates = new ArrayList<>();
  private final Map<CubeSelectedTable, Name> aggregatedTables = new LinkedHashMap<>();
  private final List<ListTableCte> listTableCtes = new ArrayList<>();
  @Nullable private final CubeSqlLinkSets linkSets;

  /**
   * A list table can have one CTE for the groups, and one more for each aggregated table below it.
   */
  private record ListTableCte(
      Name alias, CubeSelectedTable list, @Nullable CubeSelectedTable aggregated) {}

  /** The used aliases belong to CTEs of the groups, so a subtotal cannot use them again. */
  CubeSqlPlan(CubeSelection selection, Collection<Name> usedAliases) {
    this.selection = requireNonNull(selection);
    this.base = selection.base();
    usedAliases.forEach(alias -> selection.aliases().makeTableAlias(alias.last()));
    this.groups = selection.aliases().makeTableAlias("groups");
    this.countedRows = selection.aliases().makeTableAlias("counted_rows");
    this.elements = selection.aliases().makeTableAlias("elements");
    planAggregates();
    planListTableCtes();
    this.linkSets = planLinkSets();
  }

  private CubeSqlPlan(CubeSqlPlan other, @Nullable CubeSqlLinkSets linkSets) {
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
  CubeSqlPlan withoutLinkSets() {
    return new CubeSqlPlan(this, null);
  }

  private void planAggregates() {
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
  }

  private void addPartialAggregate(CubeSelectedTable table, CubeSelectedAggregate aggregate) {
    Name valueCount = selection.aliases().makeColumnAlias(aggregate.alias().last() + "_values");
    partialAggregates.add(new CubeSqlPartialAggregate(table, aggregate, valueCount));
  }

  private void planListTableCtes() {
    for (CubeSelectedTable list : base.withAllLinkedTables()) {
      if (!list.isList()) {
        continue;
      }
      boolean isAliasTaken =
          list.hasDimensions() || isNeededForAggregates(list, CubeSqlSelectPart.GROUPS);
      if (isAliasTaken) {
        listTableCtes.add(new ListTableCte(list.alias(), list, null));
      }
      for (CubeSelectedTable aggregated : aggregatedTables.keySet()) {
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
  private CubeSqlLinkSets planLinkSets() {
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

  CubeSelection selection() {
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
  CubeSqlLinkSets linkSets() {
    return linkSets;
  }

  /** The aggregates of linked tables that add up, because each linked row has one base row. */
  List<CubeSqlPartialAggregate> partialAggregates() {
    return partialAggregates;
  }

  List<CubeSqlPartialAggregate> partialAggregatesFrom(CubeSelectedTable table) {
    return partialAggregates.stream().filter(partial -> table.isOnPathTo(partial.table())).toList();
  }

  /** The other linked tables with aggregates, each with the alias of the CTE that counts it. */
  Map<CubeSelectedTable, Name> aggregatedTables() {
    return aggregatedTables;
  }

  boolean isNeededForAggregates(CubeSelectedTable linked, CubeSqlSelectPart selectPart) {
    return selectPart.aggregated() == null
        ? !partialAggregatesFrom(linked).isEmpty()
        : linked.isOnPathTo(selectPart.aggregated());
  }

  /** Each list table comes after the ones that it reads. */
  List<CubeSelectedTable> listTablesToRead(CubeSqlSelectPart selectPart) {
    return listTablesBelow(base, selectPart);
  }

  private List<CubeSelectedTable> listTablesBelow(
      CubeSelectedTable table, CubeSqlSelectPart selectPart) {
    List<CubeSelectedTable> result = new ArrayList<>();
    for (CubeSelectedTable linked : table.directLinkedTables()) {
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

  Name listTableAlias(CubeSelectedTable list, @Nullable CubeSelectedTable aggregated) {
    CubeSelectedTable readFor = list.isOnPathTo(aggregated) ? aggregated : null;
    return listTableCtes.stream()
        .filter(cte -> cte.list() == list && cte.aggregated() == readFor)
        .findFirst()
        .orElseThrow()
        .alias();
  }

  List<CubeColumn> dimensionsInCte(CubeSelectedTable list) {
    List<CubeColumn> result = new ArrayList<>(list.groupingColumns());
    if (linkSets != null && list != linkSets.listTable() && list.isOnPathTo(linkSets.listTable())) {
      result.removeIf(linkSets::isCategoryColumn);
    }
    return result;
  }

  Set<Name> dimensionAliases(CubeSelectedTable list) {
    return dimensionsInCte(list).stream().map(CubeColumn::alias).collect(Collectors.toSet());
  }

  /** The aliases of the dimensions in the CTE of each list table. */
  Map<Name, Set<Name>> dimensionsPerListTable() {
    Map<Name, Set<Name>> result = new LinkedHashMap<>();
    listTablesToRead(CubeSqlSelectPart.GROUPS)
        .forEach(list -> result.put(list.alias(), dimensionAliases(list)));
    return result;
  }
}
