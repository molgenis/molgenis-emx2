package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Record1;
import org.jooq.Select;
import org.jooq.conf.ParamType;
import org.jooq.exception.DataAccessException;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.SqlMolgenisException;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SqlCubeQuery extends QueryBean {

  private static final Logger logger = LoggerFactory.getLogger(SqlCubeQuery.class);

  private static final String CUBE = "_cube";

  private static final String QUERY_CANCELED = "57014";

  private final SqlTableMetadata table;
  @Nullable private Integer timeout;

  public SqlCubeQuery(SqlTableMetadata table) {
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
    CubeSelection groups = new CubeSelection(table, this);
    List<CubeSelection> selections = new ArrayList<>(List.of(groups));
    groups
        .subtotals()
        .forEach(totalOver -> selections.add(new CubeSelection(table, this, totalOver)));
    boolean isInTransaction = ((SqlSchemaMetadata) table.getSchema()).getDatabase().inTx();
    List<Function<Supplier<DSLContext>, List<Object>>> cubes = new ArrayList<>();
    for (CubeSelection selection : selections) {
      cubes.add(
          jooq ->
              CubeJson.groupsToJson(
                  selection.base(),
                  fetchGroups(jooq, statements(selection, jooq), isInTransaction)));
    }
    int timeoutSeconds = CubeSettings.checkTimeout(timeout, schema());
    List<List<Object>> answers =
        CubeRunner.runInTurn(
            timeoutSeconds,
            () -> runAll(cubes, new TimeoutAdvice(groups.base(), timeoutSeconds), isInTransaction));
    return CubeJson.toJson(
        table.getIdentifier() + CUBE, answers.stream().flatMap(List::stream).toList());
  }

  private List<List<Object>> runAll(
      List<Function<Supplier<DSLContext>, List<Object>>> cubes,
      TimeoutAdvice advice,
      boolean isInTransaction) {
    CubeRunner runner = new CubeRunner(table.getJooq(), advice.timeoutSeconds());
    try {
      return isInTransaction ? runner.runInOpenTransaction(cubes) : runner.run(cubes);
    } catch (DataAccessException e) {
      if (!QUERY_CANCELED.equals(e.sqlState())) {
        throw new SqlMolgenisException("Cube failed", e);
      }
      logger.warn(advice.logMessage());
      MolgenisException timedOut = new MolgenisException(advice.message());
      throw isInTransaction ? timedOut : new SqlMolgenisException("Transaction failed", timedOut);
    }
  }

  private Schema schema() {
    return ((SqlSchemaMetadata) table.getSchema()).getDatabase().getSchema(table.getSchemaName());
  }

  Select<Record> toJooqSelect() {
    return statements(new CubeSelection(table, this), table::getJooq).choose(table::getJooq);
  }

  private record CubeStatements(
      @Nullable Select<Record1<Boolean>> areSetsShared,
      Select<Record> withSets,
      Select<Record> withoutSets) {

    Select<Record> choose(Supplier<DSLContext> jooq) {
      boolean isPerSet = areSetsShared != null && jooq.get().fetchSingle(areSetsShared).value1();
      return isPerSet ? withSets : withoutSets;
    }
  }

  private CubeStatements statements(CubeSelection selection, Supplier<DSLContext> jooqForKeys) {
    SqlQuery filters =
        new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName(), jooqForKeys);
    CubeSqlBuilder builder = new CubeSqlBuilder(selection, filters);
    DSLContext jooq = table.getJooq();
    return new CubeStatements(
        builder.toSelectWhetherSetsAreShared(jooq),
        builder.toJooqSelect(jooq),
        builder.withoutLinkSets().toJooqSelect(jooq));
  }

  private static List<Record> fetchGroups(
      Supplier<DSLContext> jooq, CubeStatements statements, boolean isInTransaction) {
    long start = System.currentTimeMillis();
    Select<Record> cube = statements.choose(jooq);
    if (cube == statements.withoutSets() && !isInTransaction) {
      jooq.get().execute("set local enable_nestloop = off");
    }
    List<Record> groups = jooq.get().fetch(cube);
    CubeSettings.checkNumberOfGroups(groups.size());
    if (logger.isInfoEnabled()) {
      logger.info(
          "cube in {}ms: {}", System.currentTimeMillis() - start, cube.getSQL(ParamType.INLINED));
    }
    return groups;
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    throw new MolgenisException("A cube returns JSON, not rows");
  }
}
