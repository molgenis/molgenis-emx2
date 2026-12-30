package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.conf.ParamType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Cube extends QueryBean {

  private static final Logger logger = LoggerFactory.getLogger(Cube.class);

  private static final String CUBE = "_cube";

  private final SqlTableMetadata table;
  private final String suffix;
  @Nullable private Integer timeout;

  public Cube(SqlTableMetadata table) {
    this(table, CUBE);
  }

  Cube(SqlTableMetadata table, String suffix) {
    super(requireNonNull(table).getTableName() + suffix);
    this.table = table;
    this.suffix = requireNonNull(suffix);
  }

  SqlTableMetadata table() {
    return table;
  }

  CubeSelection createSelection() {
    return new CubeSelection(table, this);
  }

  /** Null for a row that is not in the answer. */
  @Nullable
  Map<String, Object> rowToJson(CubeSelection selection, Record row) {
    return CubeJson.fieldsToJson(selection.base().fields(), row);
  }

  @Override
  public Query timeout(int seconds) {
    this.timeout = seconds;
    return this;
  }

  @Override
  public String retrieveJSON() {
    CubeSelection selection = createSelection();
    int timeoutSeconds = CubeSettings.checkTimeout(timeout, schema());
    CubeTimeoutAdvice advice = new CubeTimeoutAdvice(selection, timeoutSeconds);
    CubeRunner runner = new CubeRunner(table.getJooq(), isInOpenTransaction(), advice);
    List<Map<String, Object>> jsonRows =
        runner.run(limitedJooq -> fetchJsonRows(selection, limitedJooq));
    return CubeJson.toJsonString(table.getIdentifier() + suffix, jsonRows);
  }

  private List<Map<String, Object>> fetchJsonRows(
      CubeSelection selection, Supplier<DSLContext> limitedJooq) {
    long start = System.currentTimeMillis();
    CubeSqlBuilder builder = CubeSqlBuilder.create(table, selection, limitedJooq);
    if (!isInOpenTransaction() && !builder.hasLinkSets()) {
      limitedJooq.get().execute("set local enable_nestloop = off");
    }
    Select<Record> statement = builder.toJooqSelect();
    List<Record> rows = limitedJooq.get().fetch(statement);
    CubeSettings.checkNotTooManyGroups(rows.size());
    List<Map<String, Object>> result = new ArrayList<>();
    for (Record row : rows) {
      Map<String, Object> json = rowToJson(selection, row);
      if (json != null) {
        result.add(json);
      }
    }
    if (logger.isInfoEnabled()) {
      logger.info(
          "cube in {}ms: {}",
          System.currentTimeMillis() - start,
          statement.getSQL(ParamType.INLINED));
    }
    return result;
  }

  Select<Record> toJooqSelect() {
    return CubeSqlBuilder.create(table, createSelection(), table::getJooq).toJooqSelect();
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
