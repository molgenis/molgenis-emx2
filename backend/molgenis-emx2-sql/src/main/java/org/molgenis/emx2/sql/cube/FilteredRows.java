package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.asterisk;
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
import org.jooq.Table;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlTableMetadata;

/**
 * The rows that pass the filters. A table with a filter also limits the lists below it: a CTE holds
 * the keys of its rows, and each list table reads only the rows that link to those keys.
 */
class FilteredRows {

  private final CubeSelection selection;
  private final SqlQuery filters;
  private final Map<SelectedTable, Name> keyAliases = new LinkedHashMap<>();

  FilteredRows(CubeSelection selection, SqlQuery filters) {
    this.selection = requireNonNull(selection);
    this.filters = requireNonNull(filters);
    for (SelectedTable table : selection.base().withLinkedTables()) {
      boolean isLimited = hasFilter(table) || (table.isListOverRef() && hasKeysOfParent(table));
      if (isLimited && table.linkedTables().stream().anyMatch(FilteredRows::canBeLimited)) {
        keyAliases.put(table, selection.uniqueTableAlias(table.name() + "_keys"));
      }
    }
  }

  private boolean hasFilter(SelectedTable table) {
    return table.hasFilter() || (table.isBase() && selection.searchTerms().length > 0);
  }

  private static boolean canBeLimited(SelectedTable linked) {
    return linked.isListOverRef() || (linked.isList() && linked.parentLinkColumn().isRefArray());
  }

  private boolean hasKeysOfParent(SelectedTable table) {
    return keyAliases.containsKey(table.parent());
  }

  Table<?> rowsOf(SelectedTable table) {
    if (!keyAliases.containsKey(table)) {
      return filterRowsOf(table);
    }
    List<Field<?>> key = new ArrayList<>();
    table.rowKey().forEach(column -> key.add(field(name(column.sourceField().getName()))));
    return select(asterisk())
        .from(tableWithInheritanceJoin(table.metadata()))
        .where(hasKeyIn(table, key))
        .asTable(table.alias());
  }

  private Table<?> filterRowsOf(SelectedTable table) {
    if (!hasFilter(table)) {
      return tableWithInheritanceJoin(table.metadata()).as(table.alias());
    }
    String[] searchTerms = table.isBase() ? selection.searchTerms() : new String[0];
    return filters
        .filteredRows((SqlTableMetadata) table.metadata(), "rows", table.filter(), searchTerms)
        .asTable(table.alias());
  }

  List<CommonTableExpression<?>> keyCtes() {
    List<CommonTableExpression<?>> result = new ArrayList<>();
    keyAliases.forEach(
        (table, alias) -> {
          List<Field<?>> key = new ArrayList<>();
          table.rowKey().forEach(column -> key.add(column.sourceField()));
          result.add(
              alias.as(select(key).from(filterRowsOf(table)).where(isBelowFilteredRows(table))));
        });
    return result;
  }

  Condition isBelowFilteredRows(SelectedTable list) {
    return list.isListOverRef() ? linksToFilteredRows(list, list.parentKeyFields()) : noCondition();
  }

  Condition linksToFilteredRows(SelectedTable list, List<Field<?>> parentKey) {
    return hasKeysOfParent(list) ? hasKeyIn(list.parent(), parentKey) : noCondition();
  }

  private Condition hasKeyIn(SelectedTable table, List<Field<?>> key) {
    return row(key).in(select(asterisk()).from(table(keyAliases.get(table))));
  }
}
