package org.molgenis.emx2.sql.groupby;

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

public class GroupBy extends QueryBean {

  private static final Logger logger = LoggerFactory.getLogger(GroupBy.class);

  private static final String GROUP_BY = "_groupBy";

  private final SqlTableMetadata table;
  @Nullable private Integer timeout;

  public GroupBy(SqlTableMetadata table) {
    super(requireNonNull(table).getTableName() + GROUP_BY);
    this.table = table;
  }

  @Override
  public Query timeout(int seconds) {
    this.timeout = seconds;
    return this;
  }

  @Override
  public String retrieveJSON() {
    GroupBySelection selection = new GroupBySelection(table, this);
    int timeoutSeconds = GroupBySettings.checkTimeout(timeout, schema());
    GroupByTimeoutAdvice advice = new GroupByTimeoutAdvice(selection.base(), timeoutSeconds);
    GroupByRunner runner = new GroupByRunner(table.getJooq(), isInOpenTransaction(), advice);
    List<Map<String, Object>> jsonRows =
        runner.run(limitedJooq -> fetchJsonRows(selection, limitedJooq));
    return GroupByJson.toJsonString(table.getIdentifier() + GROUP_BY, jsonRows);
  }

  private List<Map<String, Object>> fetchJsonRows(
      GroupBySelection selection, Supplier<DSLContext> limitedJooq) {
    long start = System.currentTimeMillis();
    GroupBySqlBuilder builder = GroupBySqlBuilder.create(table, selection, limitedJooq);
    if (!isInOpenTransaction() && !builder.hasLinkSets()) {
      limitedJooq.get().execute("set local enable_nestloop = off");
    }
    Select<Record> statement = builder.toJooqSelect();
    List<Record> rows = limitedJooq.get().fetch(statement);
    GroupBySettings.checkNotTooManyGroups(rows.size());
    List<Map<String, Object>> result = new ArrayList<>();
    for (Record row : rows) {
      result.add(GroupByJson.fieldsToJson(selection.base().fields(), row));
    }
    if (logger.isInfoEnabled()) {
      logger.info(
          "grouped count in {}ms: {}",
          System.currentTimeMillis() - start,
          statement.getSQL(ParamType.INLINED));
    }
    return result;
  }

  Select<Record> toJooqSelect() {
    return GroupBySqlBuilder.create(table, new GroupBySelection(table, this), table::getJooq)
        .toJooqSelect();
  }

  private boolean isInOpenTransaction() {
    return ((SqlSchemaMetadata) table.getSchema()).getDatabase().inTx();
  }

  private Schema schema() {
    return ((SqlSchemaMetadata) table.getSchema()).getDatabase().getSchema(table.getSchemaName());
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    throw new MolgenisException("A grouped count returns JSON, not rows");
  }
}
