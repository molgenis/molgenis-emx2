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
      CubeStatements statements = statements(selection);
      cubes.add(
          jooq ->
              CubeJson.values(selection.base(), fetchGroups(jooq, statements, isInTransaction)));
    }
    int timeoutSeconds = CubeLimits.checkTimeout(timeout, schema());
    List<List<Object>> answers =
        CubeLimits.runInTurn(
            timeoutSeconds,
            () ->
                readAll(cubes, new TimeoutAdvice(groups.base(), timeoutSeconds), isInTransaction));
    return CubeJson.toJson(
        table.getIdentifier() + CUBE, answers.stream().flatMap(List::stream).toList());
  }

  private List<List<Object>> readAll(
      List<Function<Supplier<DSLContext>, List<Object>>> cubes,
      TimeoutAdvice advice,
      boolean isInTransaction) {
    SnapshotReader reader = new SnapshotReader(table.getJooq(), advice.timeoutSeconds());
    try {
      return isInTransaction ? reader.readInOpenTransaction(cubes) : reader.read(cubes);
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

  Select<Record> cubeSelect() {
    return statements(new CubeSelection(table, this)).choose(table::getJooq);
  }

  private record CubeStatements(
      @Nullable Select<Record1<Boolean>> valuesShareSets,
      @Nullable Select<Record> withSets,
      Select<Record> withoutSets) {

    Select<Record> choose(Supplier<DSLContext> jooq) {
      boolean isPerSet =
          valuesShareSets != null && jooq.get().fetchSingle(valuesShareSets).value1();
      return isPerSet ? withSets : withoutSets;
    }
  }

  private CubeStatements statements(CubeSelection selection) {
    SqlQuery filters = new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName());
    CubeSqlBuilder builder = new CubeSqlBuilder(selection, filters);
    DSLContext jooq = table.getJooq();
    Select<Record1<Boolean>> valuesShareSets = builder.valuesShareSetsSelect(jooq);
    Select<Record> withSets = valuesShareSets == null ? null : builder.cubeSelect(jooq);
    return new CubeStatements(valuesShareSets, withSets, builder.cubeSelectWithoutSets(jooq));
  }

  private static List<Record> fetchGroups(
      Supplier<DSLContext> jooq, CubeStatements statements, boolean isInTransaction) {
    long start = System.currentTimeMillis();
    Select<Record> cube = statements.choose(jooq);
    if (cube == statements.withoutSets() && !isInTransaction) {
      jooq.get().execute("set local enable_nestloop = off");
    }
    List<Record> groups = jooq.get().fetch(cube);
    CubeLimits.checkNumberOfGroups(groups.size());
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
