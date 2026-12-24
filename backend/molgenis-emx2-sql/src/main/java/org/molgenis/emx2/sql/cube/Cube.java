package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.conf.ParamType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Cube extends QueryBean {

  private static final Logger logger = LoggerFactory.getLogger(Cube.class);

  private static final String CUBE = "_cube";

  private final SqlTableMetadata table;
  @Nullable private Integer timeout;

  public Cube(SqlTableMetadata table) {
    super(requireNonNull(table).getTableName() + CUBE);
    this.table = table;
  }

  @Override
  public Query timeout(int seconds) {
    this.timeout = seconds;
    return this;
  }

  @Override
  public String retrieveJSON() {
    List<CubeSelection> selections = createGroupsAndSubtotalSelections();
    int timeoutSeconds = CubeSettings.checkTimeout(timeout, schema());
    CubeTimeoutAdvice advice = new CubeTimeoutAdvice(selections.getFirst().base(), timeoutSeconds);
    CubeRunner runner = new CubeRunner(table.getJooq(), isInOpenTransaction(), advice);
    List<Map<String, Object>> jsonRows = runner.run(jooq -> fetchJsonRows(selections, jooq));
    return CubeJson.toJson(table.getIdentifier() + CUBE, jsonRows);
  }

  /** The groups first, then each subtotal, with the overall total last. */
  private List<CubeSelection> createGroupsAndSubtotalSelections() {
    CubeSelection groupSelection = new CubeSelection(table, this, List.of());
    List<CubeSelection> result = new ArrayList<>(List.of(groupSelection));
    if (groupSelection.hasSubtotals()) {
      List<String> dimensions = groupSelection.base().dimensionPaths();
      for (List<String> totalOver : getCombinations(dimensions)) {
        result.add(new CubeSelection(table, this, totalOver));
      }
    }
    return result;
  }

  /** Every combination of one or more dimensions. The last one has them all. */
  private static List<List<String>> getCombinations(List<String> dimensions) {
    List<List<String>> result = new ArrayList<>(List.of(List.of()));
    for (String dimension : dimensions.reversed()) {
      for (List<String> combination : List.copyOf(result)) {
        List<String> withDimension = new ArrayList<>(combination);
        withDimension.addFirst(dimension);
        result.add(withDimension);
      }
    }
    return result.subList(1, result.size());
  }

  private List<Map<String, Object>> fetchJsonRows(
      List<CubeSelection> selections, Supplier<DSLContext> jooq) {
    long start = System.currentTimeMillis();
    List<CubeSqlBuilder> builders = createSqlBuilders(selections, jooq);
    if (!isInOpenTransaction()
        && builders.stream().allMatch(builder -> builder.plan().linkSets() == null)) {
      jooq.get().execute("set local enable_nestloop = off");
    }
    Select<Record> statement = new CubeSqlStatementBuilder(builders).toJooqSelect(table.getJooq());
    List<Record> rows = jooq.get().fetch(statement);
    CubeSettings.checkNumberOfGroups(rows.size());
    List<Map<String, Object>> result = new ArrayList<>();
    for (Record row : rows) {
      int selectionNumber = row.get(CubeSqlStatementBuilder.SELECTION_NUMBER, Integer.class);
      CubeSelection selection = selections.get(selectionNumber);
      result.add(CubeJson.groupToJson(selection.base(), row));
    }
    if (logger.isInfoEnabled()) {
      logger.info(
          "cube in {}ms: {}",
          System.currentTimeMillis() - start,
          statement.getSQL(ParamType.INLINED));
    }
    return result;
  }

  private List<CubeSqlBuilder> createSqlBuilders(
      List<CubeSelection> selections, Supplier<DSLContext> jooq) {
    SqlQuery filters =
        new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName(), jooq);
    CubeSqlFilteredRows filteredRows = new CubeSqlFilteredRows(selections.getFirst(), filters);
    List<CubeSqlBuilder> builders = new ArrayList<>();
    for (CubeSelection selection : selections) {
      CubeSqlPlan plan = new CubeSqlPlan(selection, filteredRows.cteAliases());
      CubeSqlBuilder builder = new CubeSqlBuilder(plan, filteredRows);
      if (plan.linkSets() != null && !areLinkSetsShared(builder, jooq)) {
        builder = new CubeSqlBuilder(plan.withoutLinkSets(), filteredRows);
      }
      builders.add(builder);
    }
    return builders;
  }

  private boolean areLinkSetsShared(CubeSqlBuilder builder, Supplier<DSLContext> jooq) {
    return jooq.get().fetchSingle(builder.toSelectWhetherSetsAreShared(table.getJooq())).value1();
  }

  Select<Record> toJooqSelect() {
    List<CubeSelection> selections = createGroupsAndSubtotalSelections();
    return new CubeSqlStatementBuilder(createSqlBuilders(selections, table::getJooq))
        .toJooqSelect(table.getJooq());
  }

  private boolean isInOpenTransaction() {
    return ((SqlSchemaMetadata) table.getSchema()).getDatabase().inTx();
  }

  private Schema schema() {
    return ((SqlSchemaMetadata) table.getSchema()).getDatabase().getSchema(table.getSchemaName());
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    throw new MolgenisException("A cube returns JSON, not rows");
  }
}
