package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.row;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.table;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.Table;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlTableMetadata;

/**
 * The rows that pass the filters. A table with a filter also limits the lists below it: a CTE holds
 * its rows, and each list table reads only the rows that link to those rows.
 */
class GroupBySqlFilteredRows {

  private final GroupBySelection selection;
  private final Map<Name, Table<?>> tablesWithOwnFilter = new LinkedHashMap<>();
  private final Map<Name, Name> cteAliases = new LinkedHashMap<>();
  private final List<CommonTableExpression<?>> ctes = new ArrayList<>();

  GroupBySqlFilteredRows(GroupBySelection selection, SqlQuery filters) {
    this.selection = requireNonNull(selection);
    for (GroupBySelectedTable table : selection.base().withAllReadTables()) {
      tablesWithOwnFilter.put(table.alias(), tableWithOwnFilter(table, filters));
      boolean isLimited = hasFilter(table) || isRefbackToFilteredParent(table);
      boolean isReadAgain =
          table.pathDimensions().stream().anyMatch(dimension -> dimension.pairs() != null)
              || table.directReadTables().stream()
                  .anyMatch(GroupBySqlFilteredRows::canUseFilteredParent);
      if (isLimited && isReadAgain) {
        Name alias = selection.aliases().makeTableAlias(table.name() + "_rows");
        cteAliases.put(table.alias(), alias);
        ctes.add(alias.as(createLimitedRowsSelect(table)));
      }
    }
  }

  private boolean hasFilter(GroupBySelectedTable table) {
    return table.hasFilter() || (table.isBase() && selection.searchTerms().length > 0);
  }

  private static boolean canUseFilteredParent(GroupBySelectedTable linked) {
    return linked.isRefbackOfSingleRef()
        || (linked.isList() && linked.parentLinkColumn().isRefArray());
  }

  private boolean isRefbackToFilteredParent(GroupBySelectedTable table) {
    return table.isRefbackOfSingleRef() && cteAliases.containsKey(table.parent().alias());
  }

  Table<?> tableToRead(GroupBySelectedTable table) {
    if (cteAliases.containsKey(table.alias())) {
      return table(cteAliases.get(table.alias())).as(table.alias());
    }
    return isRefbackToFilteredParent(table)
        ? createLimitedRowsSelect(table).asTable(table.alias())
        : tablesWithOwnFilter.get(table.alias());
  }

  /** The rows with the arrays that this list unnests. */
  Table<?> parentRowsToUnnest(GroupBySelectedTable list) {
    return cteAliases.containsKey(list.parent().alias())
        ? table(cteAliases.get(list.parent().alias()))
        : tableWithInheritanceJoin(list.parentLinkColumn().getTable());
  }

  List<CommonTableExpression<?>> ctes() {
    return ctes;
  }

  private Select<Record> createLimitedRowsSelect(GroupBySelectedTable table) {
    List<Field<?>> columns = new ArrayList<>();
    columnsToRead(table).forEach(column -> columns.add(table.sourceField(column)));
    return select(columns)
        .from(tablesWithOwnFilter.get(table.alias()))
        .where(isRefbackToFilteredParent(table) ? linksToParentRows(table) : noCondition());
  }

  /**
   * The columns that the groups and the aggregates need. Labels come later, from the full table.
   */
  private static Set<String> columnsToRead(GroupBySelectedTable table) {
    Set<String> result = new LinkedHashSet<>();
    table.aggregateColumns().forEach(column -> result.add(column.sourceField().getName()));
    if (table.isList() && table.parentLinkColumn().isRefback()) {
      addLinkColumns(result, table.parentLinkColumn().getRefBackColumn());
    }
    for (GroupBySelected field : table.fields().values()) {
      if (field instanceof GroupBySelectedDimension dimension) {
        result.add(dimension.sourceColumn());
      }
    }
    table.ownDimensionsOfPaths().forEach(dimension -> result.add(dimension.sourceColumn()));
    for (GroupBySelectedTable linked : table.directReadTables()) {
      if (!linked.parentLinkColumn().isRefback()) {
        addLinkColumns(result, linked.parentLinkColumn());
      }
    }
    return result;
  }

  private static void addLinkColumns(Set<String> columns, Column link) {
    link.getReferences().forEach(reference -> columns.add(reference.getColumnName()));
  }

  private Table<?> tableWithOwnFilter(GroupBySelectedTable table, SqlQuery filters) {
    if (!hasFilter(table)) {
      return tableWithInheritanceJoin(table.metadata()).as(table.alias());
    }
    String[] searchTerms = table.isBase() ? selection.searchTerms() : new String[0];
    return filters
        .filteredRows((SqlTableMetadata) table.metadata(), "rows", table.filter(), searchTerms)
        .asTable(table.alias());
  }

  /** The columns of this list that hold the key of the parent. */
  private static List<Field<?>> linkToParentFields(GroupBySelectedTable list) {
    List<Field<?>> result = new ArrayList<>();
    for (GroupByColumn key : list.parent().rowKey()) {
      for (Reference reference : list.parentLinkColumn().getRefBackColumn().getReferences()) {
        if (reference.getReferencedColumnName().equals(key.sourceField().getName())) {
          result.add(list.sourceField(reference.getColumnName()));
        }
      }
    }
    return result;
  }

  private Condition linksToParentRows(GroupBySelectedTable list) {
    List<Field<?>> parentKey = new ArrayList<>();
    list.parent().rowKey().forEach(key -> parentKey.add(field(name(key.sourceField().getName()))));
    return row(linkToParentFields(list))
        .in(select(parentKey).from(table(cteAliases.get(list.parent().alias()))));
  }
}
