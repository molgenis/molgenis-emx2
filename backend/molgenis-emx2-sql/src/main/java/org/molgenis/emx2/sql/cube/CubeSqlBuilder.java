package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.function.Supplier;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.SelectQuery;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;

/** Makes the one statement of a cube. */
class CubeSqlBuilder {

  /** One group more than allowed, to notice that there are too many. */
  private static final int ONE_TOO_MANY = CubeSettings.MAX_GROUPS + 1;

  private final DSLContext jooq;
  private final CubeSelection selection;
  private final CubeSqlSelectionBuilder builder;

  /** Runs small queries for the filters and the link sets, within the time limit of the cube. */
  CubeSqlBuilder(
      SqlTableMetadata table, CubeSelection selection, Supplier<DSLContext> limitedJooq) {
    this.jooq = table.getJooq();
    this.selection = requireNonNull(selection);
    this.builder = createSqlSelectionBuilder(table, selection, limitedJooq);
  }

  private static CubeSqlSelectionBuilder createSqlSelectionBuilder(
      SqlTableMetadata table, CubeSelection selection, Supplier<DSLContext> limitedJooq) {
    SqlQuery filters =
        new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName(), limitedJooq);
    CubeSqlFilteredRows filteredRows = new CubeSqlFilteredRows(selection, filters);
    CubeSqlPlan plan = new CubeSqlPlan(selection);
    CubeSqlSelectionBuilder builder = new CubeSqlSelectionBuilder(plan, filteredRows);
    return builder.hasLinkSets() && !areLinkSetsShared(builder, table, limitedJooq)
        ? new CubeSqlSelectionBuilder(plan.withoutLinkSets(), filteredRows)
        : builder;
  }

  private static boolean areLinkSetsShared(
      CubeSqlSelectionBuilder builder, SqlTableMetadata table, Supplier<DSLContext> limitedJooq) {
    return limitedJooq
        .get()
        .fetchSingle(builder.createSelectWhetherSetsAreShared(table.getJooq()))
        .value1();
  }

  /** The lookup per link set is a nested loop, so PostgreSQL must be free to use one. */
  boolean hasLinkSets() {
    return builder.hasLinkSets();
  }

  Select<Record> toJooqSelect() {
    SelectQuery<Record> result =
        jooq.with(builder.createCtes())
            .select(builder.resultFields())
            .from(builder.groupsWithAggregatesAndLabels())
            .orderBy(builder.orderFields())
            .getQuery();
    int limit = selection.limit();
    result.addLimit(limit > 0 ? Math.min(limit, ONE_TOO_MANY) : ONE_TOO_MANY);
    if (selection.offset() > 0) {
      result.addOffset(selection.offset());
    }
    return result;
  }
}
