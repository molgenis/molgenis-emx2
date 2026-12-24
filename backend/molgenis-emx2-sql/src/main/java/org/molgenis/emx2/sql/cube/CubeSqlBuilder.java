package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.castNull;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.orderBy;
import static org.jooq.impl.DSL.rowNumber;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.SQLDataType.BOOLEAN;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.SelectOrderByStep;
import org.jooq.SelectQuery;
import org.jooq.SelectSelectStep;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;

/**
 * One statement for the groups and their subtotals, so that PostgreSQL reads the rows once. The
 * column {@link #SELECTION_NUMBER} is 0 for the groups, and then counts the subtotals.
 */
class CubeSqlBuilder {

  static final String SELECTION_NUMBER = "_selection";
  private static final String POSITION = "_position";

  /** One group more than allowed, to notice that there are too many. */
  private static final int ONE_TOO_MANY = CubeSettings.MAX_GROUPS + 1;

  private final DSLContext jooq;
  private final CubeSqlSelectionBuilder groups;
  private final List<CubeSqlSelectionBuilder> subtotals;

  /** Runs small queries for the filters and the link sets, within the time limit of the cube. */
  CubeSqlBuilder(
      SqlTableMetadata table, List<CubeSelection> selections, Supplier<DSLContext> limitedJooq) {
    this.jooq = table.getJooq();
    List<CubeSqlSelectionBuilder> builders =
        createSqlSelectionBuilders(table, selections, limitedJooq);
    this.groups = builders.getFirst();
    this.subtotals = builders.subList(1, builders.size());
  }

  private static List<CubeSqlSelectionBuilder> createSqlSelectionBuilders(
      SqlTableMetadata table, List<CubeSelection> selections, Supplier<DSLContext> limitedJooq) {
    SqlQuery filters =
        new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName(), limitedJooq);
    CubeSqlFilteredRows filteredRows = new CubeSqlFilteredRows(selections.getFirst(), filters);
    List<CubeSqlSelectionBuilder> result = new ArrayList<>();
    for (CubeSelection selection : selections) {
      CubeSqlPlan plan = new CubeSqlPlan(selection, filteredRows.cteAliases());
      CubeSqlSelectionBuilder builder = new CubeSqlSelectionBuilder(plan, filteredRows);
      if (plan.linkSets() != null && !areLinkSetsShared(builder, table, limitedJooq)) {
        builder = new CubeSqlSelectionBuilder(plan.withoutLinkSets(), filteredRows);
      }
      result.add(builder);
    }
    return result;
  }

  private static boolean areLinkSetsShared(
      CubeSqlSelectionBuilder builder, SqlTableMetadata table, Supplier<DSLContext> limitedJooq) {
    return limitedJooq
        .get()
        .fetchSingle(builder.toSelectWhetherSetsAreShared(table.getJooq()))
        .value1();
  }

  /** The lookup per link set is a nested loop, so PostgreSQL must be free to use one. */
  boolean hasLinkSets() {
    return groups.plan().linkSets() != null
        || subtotals.stream().anyMatch(subtotal -> subtotal.plan().linkSets() != null);
  }

  Select<Record> toJooqSelect() {
    return subtotals.isEmpty() ? selectGroups() : selectGroupsAndSubtotals();
  }

  private Select<Record> selectGroups() {
    SelectQuery<Record> result =
        groups
            .withCtes(jooq)
            .select(groups.resultFields())
            .select(inline(0).as(SELECTION_NUMBER))
            .from(groups.resultRows())
            .orderBy(groups.orderFields())
            .getQuery();
    int limit = groups.plan().selection().limit();
    result.addLimit(limit > 0 ? Math.min(limit, ONE_TOO_MANY) : ONE_TOO_MANY);
    if (groups.plan().selection().offset() > 0) {
      result.addOffset(groups.plan().selection().offset());
    }
    return result;
  }

  private Select<Record> selectGroupsAndSubtotals() {
    Set<String> columns = new LinkedHashSet<>(columnNames(groups));
    subtotals.forEach(subtotal -> columns.addAll(columnNames(subtotal)));
    // the groups come first and give each column its type. They lack only columns "has_..."
    SelectOrderByStep<Record> result =
        groups
            .withCtes(jooq)
            .select(numberedFields(groups, 0, columns, castNull(BOOLEAN)))
            .from(rowsWithPosition(groups, select(fieldsWithPosition(groups))));
    Map<Name, Set<Name>> dimensionsInGroups = groups.plan().dimensionsPerListTable();
    for (int i = 0; i < subtotals.size(); i++) {
      CubeSqlSelectionBuilder subtotal = subtotals.get(i);
      SelectSelectStep<Record> ownRows =
          DSL.with(subtotal.ctesOfSubtotal(dimensionsInGroups))
              .select(fieldsWithPosition(subtotal));
      result =
          result.unionAll(
              select(numberedFields(subtotal, i + 1, columns, inline((Object) null)))
                  .from(rowsWithPosition(subtotal, ownRows)));
    }
    return result.orderBy(field(name(SELECTION_NUMBER)), field(name(POSITION))).limit(ONE_TOO_MANY);
  }

  private static List<String> columnNames(CubeSqlSelectionBuilder builder) {
    return builder.resultFields().stream().map(Field::getName).toList();
  }

  /** Each part of a union needs the same columns, so a column that this part lacks is empty. */
  private static List<Field<?>> numberedFields(
      CubeSqlSelectionBuilder builder, int selectionNumber, Set<String> columns, Field<?> empty) {
    Set<String> own = Set.copyOf(columnNames(builder));
    List<Field<?>> result = new ArrayList<>();
    result.add(inline(selectionNumber).as(SELECTION_NUMBER));
    result.add(field(name(POSITION)));
    columns.forEach(
        column -> result.add(own.contains(column) ? field(name(column)) : empty.as(column)));
    return result;
  }

  private static List<Field<?>> fieldsWithPosition(CubeSqlSelectionBuilder builder) {
    List<Field<?>> result = new ArrayList<>(builder.resultFields());
    result.add(rowNumber().over(orderBy(builder.orderFields())).as(POSITION));
    return result;
  }

  private static Table<?> rowsWithPosition(
      CubeSqlSelectionBuilder builder, SelectSelectStep<Record> select) {
    return select.from(builder.resultRows()).asTable("ordered_rows");
  }
}
