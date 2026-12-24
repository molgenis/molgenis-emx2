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
import java.util.Collection;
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
 * its rows, and each list table reads only the rows that link to those rows. A subtotal reads the
 * same CTEs as the groups. It has its own {@code CubeSelectedTable} with the same alias.
 */
class CubeSqlFilteredRows {

  private final CubeSelection selection;
  private final Map<Name, Table<?>> filterRows = new LinkedHashMap<>();
  private final Map<Name, Name> cteAliases = new LinkedHashMap<>();
  private final List<CommonTableExpression<?>> ctes = new ArrayList<>();

  CubeSqlFilteredRows(CubeSelection selection, SqlQuery filters) {
    this.selection = requireNonNull(selection);
    for (CubeSelectedTable table : selection.base().withLinkedTables()) {
      filterRows.put(table.alias(), filterRowsOf(table, filters));
      boolean isLimited = hasFilter(table) || isBelowCte(table);
      if (isLimited && table.linkedTables().stream().anyMatch(CubeSqlFilteredRows::canBeLimited)) {
        Name alias = selection.aliases().makeTableAlias(table.name() + "_rows");
        cteAliases.put(table.alias(), alias);
        ctes.add(alias.as(limitedRows(table)));
      }
    }
  }

  private boolean hasFilter(CubeSelectedTable table) {
    return table.hasFilter() || (table.isBase() && selection.searchTerms().length > 0);
  }

  private static boolean canBeLimited(CubeSelectedTable linked) {
    return linked.isListOverRef() || (linked.isList() && linked.parentLinkColumn().isRefArray());
  }

  private boolean isBelowCte(CubeSelectedTable table) {
    return table.isListOverRef() && cteAliases.containsKey(table.parent().alias());
  }

  Table<?> rowsOf(CubeSelectedTable table) {
    if (cteAliases.containsKey(table.alias())) {
      return table(cteAliases.get(table.alias())).as(table.alias());
    }
    return isBelowCte(table)
        ? limitedRows(table).asTable(table.alias())
        : filterRows.get(table.alias());
  }

  /** The rows with the arrays that this list unpacks. */
  Table<?> parentRowsOf(CubeSelectedTable list) {
    return cteAliases.containsKey(list.parent().alias())
        ? table(cteAliases.get(list.parent().alias()))
        : tableWithInheritanceJoin(list.parentLinkColumn().getTable());
  }

  // REVIEW 0240: new.
  Collection<Name> cteAliases() {
    return cteAliases.values();
  }

  List<CommonTableExpression<?>> ctes() {
    return ctes;
  }

  private Select<Record> limitedRows(CubeSelectedTable table) {
    List<Field<?>> columns = new ArrayList<>();
    table.columnsToRead().forEach(column -> columns.add(table.sourceField(column)));
    return select(columns)
        .from(filterRows.get(table.alias()))
        .where(isBelowCte(table) ? linksToParentRows(table) : noCondition());
  }

  private Table<?> filterRowsOf(CubeSelectedTable table, SqlQuery filters) {
    if (!hasFilter(table)) {
      return tableWithInheritanceJoin(table.metadata()).as(table.alias());
    }
    String[] searchTerms = table.isBase() ? selection.searchTerms() : new String[0];
    return filters
        .filteredRows((SqlTableMetadata) table.metadata(), "rows", table.filter(), searchTerms)
        .asTable(table.alias());
  }

  private Condition linksToParentRows(CubeSelectedTable list) {
    List<Field<?>> parentKey = new ArrayList<>();
    list.parent().rowKey().forEach(key -> parentKey.add(field(name(key.sourceField().getName()))));
    return row(list.linkToParentFields())
        .in(select(parentKey).from(table(cteAliases.get(list.parent().alias()))));
  }
}
