package org.molgenis.emx2.sql.cube;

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
import java.util.List;
import java.util.Map;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.Table;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlTableMetadata;

/**
 * The rows that pass the filters. A table with a filter also limits the lists below it: a CTE holds
 * its rows, and each list table reads only the rows that link to those rows.
 */
class FilteredRows {

  private final CubeSelection selection;
  private final Map<SelectedTable, Table<?>> filterRows = new LinkedHashMap<>();
  private final Map<SelectedTable, Name> cteAliases = new LinkedHashMap<>();

  FilteredRows(CubeSelection selection, SqlQuery filters) {
    this.selection = requireNonNull(selection);
    for (SelectedTable table : selection.base().withLinkedTables()) {
      filterRows.put(table, filterRowsOf(table, filters));
      boolean isLimited = hasFilter(table) || isBelowCte(table);
      if (isLimited && table.linkedTables().stream().anyMatch(FilteredRows::canBeLimited)) {
        cteAliases.put(table, selection.makeUniqueTableAlias(table.name() + "_rows"));
      }
    }
  }

  private boolean hasFilter(SelectedTable table) {
    return table.hasFilter() || (table.isBase() && selection.searchTerms().length > 0);
  }

  private static boolean canBeLimited(SelectedTable linked) {
    return linked.isListOverRef() || (linked.isList() && linked.parentLinkColumn().isRefArray());
  }

  private boolean isBelowCte(SelectedTable table) {
    return table.isListOverRef() && cteAliases.containsKey(table.parent());
  }

  Table<?> rowsOf(SelectedTable table) {
    if (cteAliases.containsKey(table)) {
      return table(cteAliases.get(table)).as(table.alias());
    }
    return isBelowCte(table) ? limitedRows(table).asTable(table.alias()) : filterRows.get(table);
  }

  /** The rows with the arrays that this list unpacks. */
  Table<?> parentRowsOf(SelectedTable list) {
    return cteAliases.containsKey(list.parent())
        ? table(cteAliases.get(list.parent()))
        : tableWithInheritanceJoin(list.parentLinkColumn().getTable());
  }

  List<CommonTableExpression<?>> ctes() {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    cteAliases.forEach((table, alias) -> result.add(alias.as(limitedRows(table))));
    return result;
  }

  private Select<Record> limitedRows(SelectedTable table) {
    List<Field<?>> columns = new ArrayList<>();
    table.columnsToRead().forEach(column -> columns.add(table.sourceField(column)));
    return select(columns)
        .from(filterRows.get(table))
        .where(isBelowCte(table) ? linksToParentRows(table) : noCondition());
  }

  private Table<?> filterRowsOf(SelectedTable table, SqlQuery filters) {
    if (!hasFilter(table)) {
      return tableWithInheritanceJoin(table.metadata()).as(table.alias());
    }
    String[] searchTerms = table.isBase() ? selection.searchTerms() : new String[0];
    return filters
        .filteredRows((SqlTableMetadata) table.metadata(), "rows", table.filter(), searchTerms)
        .asTable(table.alias());
  }

  private Condition linksToParentRows(SelectedTable list) {
    List<Field<?>> parentKey = new ArrayList<>();
    list.parent().rowKey().forEach(key -> parentKey.add(field(name(key.sourceField().getName()))));
    return row(list.linkToParentFields())
        .in(select(parentKey).from(table(cteAliases.get(list.parent()))));
  }
}
