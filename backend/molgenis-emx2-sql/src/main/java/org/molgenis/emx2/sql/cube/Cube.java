package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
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

public class Cube extends QueryBean {

  private static final Logger logger = LoggerFactory.getLogger(Cube.class);

  private static final String CUBE = "_cube";

  static final String QUERY_CANCELED = "57014";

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
    List<CubeSelection> selections = groupsAndSubtotals();
    int timeoutSeconds = CubeSettings.checkTimeout(timeout, schema());
    CubeTimeoutAdvice advice = new CubeTimeoutAdvice(selections.getFirst().base(), timeoutSeconds);
    List<Object> groups =
        CubeRunner.runInTurn(timeoutSeconds, () -> fetchGroups(selections, advice));
    return CubeJson.toJson(table.getIdentifier() + CUBE, groups);
  }

  // REVIEW 0240: new. The groups first, then each subtotal.
  private List<CubeSelection> groupsAndSubtotals() {
    CubeSelection groups = new CubeSelection(table, this);
    List<CubeSelection> result = new ArrayList<>(List.of(groups));
    groups.subtotals().forEach(totalOver -> result.add(new CubeSelection(table, this, totalOver)));
    return result;
  }

  // REVIEW 0240: was runAll. It runs the cube within its time limit and explains a time-out.
  private List<Object> fetchGroups(List<CubeSelection> selections, CubeTimeoutAdvice advice) {
    boolean isInTransaction = ((SqlSchemaMetadata) table.getSchema()).getDatabase().inTx();
    CubeRunner runner = new CubeRunner(table.getJooq(), advice.timeoutSeconds());
    try {
      return isInTransaction
          ? runner.runInOpenTransaction(jooq -> fetchGroups(jooq, selections, true))
          : runner.run(jooq -> fetchGroups(jooq, selections, false));
    } catch (DataAccessException e) {
      if (!QUERY_CANCELED.equals(e.sqlState())) {
        throw new SqlMolgenisException("Cube failed", e);
      }
      logger.warn(advice.logMessage());
      MolgenisException timedOut = new MolgenisException(advice.message());
      throw isInTransaction ? timedOut : new SqlMolgenisException("Transaction failed", timedOut);
    }
  }

  // REVIEW 0240: same name, now for the groups and all subtotals.
  private List<Object> fetchGroups(
      Supplier<DSLContext> jooq, List<CubeSelection> selections, boolean isInTransaction) {
    long start = System.currentTimeMillis();
    List<CubeSqlBuilder> cubes = sqlBuilders(selections, jooq);
    if (!isInTransaction && cubes.stream().noneMatch(CubeSqlBuilder::hasLinkSets)) {
      jooq.get().execute("set local enable_nestloop = off");
    }
    Select<Record> statement = toJooqSelect(cubes);
    List<Record> rows = jooq.get().fetch(statement);
    List<Object> result = new ArrayList<>();
    for (int i = 0; i < selections.size(); i++) {
      List<Record> groups = selections.size() == 1 ? rows : rowsOfSubtotal(rows, i);
      CubeSettings.checkNumberOfGroups(groups.size());
      result.addAll(CubeJson.groupsToJson(selections.get(i).base(), groups));
    }
    if (logger.isInfoEnabled()) {
      logger.info(
          "cube in {}ms: {}",
          System.currentTimeMillis() - start,
          statement.getSQL(ParamType.INLINED));
    }
    return result;
  }

  // REVIEW 0240: new. Number 0 gives the groups.
  private static List<Record> rowsOfSubtotal(List<Record> rows, int number) {
    return rows.stream()
        .filter(row -> row.get(CubeSqlBuilder.SUBTOTAL_NUMBER, Integer.class) == number)
        .toList();
  }

  // REVIEW 0240: was statements. One builder for the groups and one per subtotal.
  private List<CubeSqlBuilder> sqlBuilders(
      List<CubeSelection> selections, Supplier<DSLContext> jooq) {
    SqlQuery filters =
        new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName(), jooq);
    CubeSqlFilteredRows filteredRows = new CubeSqlFilteredRows(selections.getFirst(), filters);
    return selections.stream()
        .map(selection -> new CubeSqlBuilder(selection, filteredRows))
        .map(cube -> savesWorkWithLinkSets(cube, jooq) ? cube : cube.withoutLinkSets())
        .toList();
  }

  // REVIEW 0240: was CubeStatements.choose.
  private boolean savesWorkWithLinkSets(CubeSqlBuilder cube, Supplier<DSLContext> jooq) {
    Select<Record1<Boolean>> areSetsShared = cube.toSelectWhetherSetsAreShared(table.getJooq());
    return areSetsShared != null && jooq.get().fetchSingle(areSetsShared).value1();
  }

  private Select<Record> toJooqSelect(List<CubeSqlBuilder> cubes) {
    return cubes.getFirst().toJooqSelect(table.getJooq(), cubes.subList(1, cubes.size()));
  }

  Select<Record> toJooqSelect() {
    return toJooqSelect(sqlBuilders(groupsAndSubtotals(), table::getJooq));
  }

  private Schema schema() {
    return ((SqlSchemaMetadata) table.getSchema()).getDatabase().getSchema(table.getSchemaName());
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    throw new MolgenisException("A cube returns JSON, not rows");
  }
}
