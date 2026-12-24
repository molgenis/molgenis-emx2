package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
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
    List<CubeSelection> selections = groupsAndSubtotals();
    int timeoutSeconds = CubeSettings.checkTimeout(timeout, schema());
    CubeTimeoutAdvice advice = new CubeTimeoutAdvice(selections.getFirst().base(), timeoutSeconds);
    CubeRunner runner = new CubeRunner(table.getJooq(), isInOpenTransaction(), advice);
    List<Object> groups = runner.run(jooq -> fetchGroups(selections, jooq));
    return CubeJson.toJson(table.getIdentifier() + CUBE, groups);
  }

  private List<CubeSelection> groupsAndSubtotals() {
    CubeSelection groups = new CubeSelection(table, this);
    List<CubeSelection> result = new ArrayList<>(List.of(groups));
    groups.subtotals().forEach(totalOver -> result.add(new CubeSelection(table, this, totalOver)));
    return result;
  }

  private List<Object> fetchGroups(List<CubeSelection> selections, Supplier<DSLContext> jooq) {
    long start = System.currentTimeMillis();
    List<CubeSqlBuilder> builders = sqlBuilders(selections, jooq);
    if (!isInOpenTransaction() && builders.stream().noneMatch(CubeSqlBuilder::hasLinkSets)) {
      jooq.get().execute("set local enable_nestloop = off");
    }
    Select<Record> statement = toJooqSelect(builders);
    List<Record> rows = jooq.get().fetch(statement);
    List<Object> result = new ArrayList<>();
    for (int i = 0; i < selections.size(); i++) {
      List<Record> groups = selections.size() == 1 ? rows : rowsOfSelection(rows, i);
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

  private static List<Record> rowsOfSelection(List<Record> rows, int selectionNumber) {
    return rows.stream()
        .filter(row -> row.get(CubeSqlBuilder.SUBTOTAL_NUMBER, Integer.class) == selectionNumber)
        .toList();
  }

  private List<CubeSqlBuilder> sqlBuilders(
      List<CubeSelection> selections, Supplier<DSLContext> jooq) {
    SqlQuery filters =
        new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName(), jooq);
    CubeSqlFilteredRows filteredRows = new CubeSqlFilteredRows(selections.getFirst(), filters);
    List<CubeSqlBuilder> builders = new ArrayList<>();
    for (CubeSelection selection : selections) {
      CubeSqlBuilder builder = new CubeSqlBuilder(selection, filteredRows);
      if (builder.hasLinkSets() && !areLinkSetsShared(builder, jooq)) {
        builder = builder.withoutLinkSets();
      }
      builders.add(builder);
    }
    return builders;
  }

  private boolean areLinkSetsShared(CubeSqlBuilder builder, Supplier<DSLContext> jooq) {
    return jooq.get().fetchSingle(builder.toSelectWhetherSetsAreShared(table.getJooq())).value1();
  }

  private Select<Record> toJooqSelect(List<CubeSqlBuilder> builders) {
    return builders.getFirst().toJooqSelect(table.getJooq(), builders.subList(1, builders.size()));
  }

  Select<Record> toJooqSelect() {
    return toJooqSelect(sqlBuilders(groupsAndSubtotals(), table::getJooq));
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
