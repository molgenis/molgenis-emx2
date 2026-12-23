package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;
import org.jooq.DSLContext;
import org.jooq.Record;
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
    List<Function<DSLContext, List<Object>>> cubes = new ArrayList<>();
    for (CubeSelection selection : selections) {
      Select<Record> cube = cubeSelect(selection);
      cubes.add(jooq -> CubeJson.values(selection.base(), fetchGroups(jooq, cube)));
    }
    int timeoutSeconds = CubeLimits.checkTimeout(timeout, schema());
    List<List<Object>> answers =
        CubeLimits.runInTurn(
            timeoutSeconds, () -> readAll(cubes, new TimeoutAdvice(groups.base(), timeoutSeconds)));
    return CubeJson.toJson(
        table.getIdentifier() + CUBE, answers.stream().flatMap(List::stream).toList());
  }

  private List<List<Object>> readAll(
      List<Function<DSLContext, List<Object>>> cubes, TimeoutAdvice advice) {
    boolean isInTransaction = ((SqlSchemaMetadata) table.getSchema()).getDatabase().inTx();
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
    return cubeSelect(new CubeSelection(table, this));
  }

  private Select<Record> cubeSelect(CubeSelection selection) {
    SqlQuery filters = new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName());
    return new CubeSqlBuilder(selection, filters).cubeSelect(table.getJooq());
  }

  private static List<Record> fetchGroups(DSLContext jooq, Select<Record> cube) {
    long start = System.currentTimeMillis();
    List<Record> groups = jooq.fetch(cube);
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
