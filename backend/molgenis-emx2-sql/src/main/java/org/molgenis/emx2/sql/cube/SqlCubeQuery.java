package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.using;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_MAX_CONCURRENT;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_MAX_TIMEOUT_SECONDS;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_WORK_MEM_MB;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Result;
import org.jooq.ResultQuery;
import org.jooq.Select;
import org.jooq.conf.ParamType;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.SqlMolgenisException;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.molgenis.emx2.utils.EnvironmentProperty;
import org.molgenis.emx2.utils.MolgenisObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Counts the rows of one table, the root, per group of values found in the root and in the tables
 * linked to it. Each root counts once per group. The selection names the dimensions as a nested
 * tree, with {@code _count}, {@code _sum} and {@code _avg} on any node. Each node aggregates its
 * own rows once per group, at its own key. The result of {@link #retrieveJSON()} is {@code
 * {"<table>_cube": [group, ...]}}.
 *
 * <p>Order by takes dotted paths of column names from the root, such as {@code samples.type.name}
 * or {@code samples._count}, and names something in the selection.
 */
public class SqlCubeQuery extends QueryBean {
  public static final String CUBE_SUFFIX = "_cube";
  public static final String COUNT_FIELD = "_count";
  public static final String SUM_FIELD = "_sum";
  public static final String AVG_FIELD = "_avg";
  public static final String EXISTS_FIELD = "_exists";
  public static final String RANGE_FIELD = "_range";
  private static final Logger logger = LoggerFactory.getLogger(SqlCubeQuery.class);
  private static final int DEFAULT_WORK_MEM_MB = 256;
  private static final int DEFAULT_MAX_TIMEOUT_SECONDS = 600;
  private static final int DEFAULT_MAX_CONCURRENT = 3;
  private static final int MAX_CONCURRENT =
      (Integer)
          EnvironmentProperty.getParameter(
              MOLGENIS_CUBE_MAX_CONCURRENT, DEFAULT_MAX_CONCURRENT, INT);
  static final Semaphore RUNNING = new Semaphore(MAX_CONCURRENT, true);
  private static final long NANOS_PER_SECOND = 1_000_000_000L;
  private static final String QUERY_FAILED = "Cube query failed";
  static final String SELECTED = "selected_roots";
  static final String PARENT = "parent";

  /**
   * COUNT, SUM, AVG, EXISTS and RANGE are never returned by {@link #kindOf(Column)}; they mark the
   * {@code _count}, {@code _sum}, {@code _avg}, {@code _exists} and {@code _range} selections.
   */
  public enum Kind {
    LINK,
    VALUE,
    BIN_DATE,
    BIN_DATETIME,
    BIN_NUMBER,
    LABEL,
    NONE,
    COUNT,
    SUM,
    AVG,
    EXISTS,
    RANGE;

    public boolean isBin() {
      return this == BIN_DATE || this == BIN_DATETIME || this == BIN_NUMBER;
    }
  }

  private final SqlSchemaMetadata schema;
  private final String tableName;
  private int timeoutSeconds = SqlDatabase.MAX_EXECUTION_TIME_IN_SECONDS;

  public SqlCubeQuery(SqlSchemaMetadata schema, String tableName) {
    super(tableName + CUBE_SUFFIX);
    this.schema = schema;
    this.tableName = tableName;
  }

  @Override
  public String retrieveJSON() {
    checkTimeout();
    waitForAPlace();
    try {
      return runCube();
    } finally {
      RUNNING.release();
    }
  }

  /** Anyone may lower the limit; raising it takes Manager or admin, and never past the maximum. */
  private void checkTimeout() {
    int maximum = maxTimeoutSeconds();
    if (timeoutSeconds < 1) {
      throw new MolgenisException("Cube timeout must be at least 1 second");
    }
    if (timeoutSeconds > maximum) {
      throw new MolgenisException(
          "Cube timeout of "
              + timeoutSeconds
              + " seconds is above the maximum of "
              + maximum
              + " seconds this server allows");
    }
    if (timeoutSeconds > SqlDatabase.MAX_EXECUTION_TIME_IN_SECONDS
        && !PermissionEvaluator.canManage(schema.getDatabase().getSchema(schema.getName()))) {
      throw new MolgenisException(
          "Cube timeout of "
              + timeoutSeconds
              + " seconds is above the default of "
              + SqlDatabase.MAX_EXECUTION_TIME_IN_SECONDS
              + " seconds and needs the role Manager of schema "
              + schema.getName()
              + " or admin");
    }
  }

  /** Waits in line for at most the time limit; once the cube runs, it gets its full limit. */
  private void waitForAPlace() {
    try {
      if (RUNNING.tryAcquire(timeoutSeconds, TimeUnit.SECONDS)) {
        return;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MolgenisException("Cube on " + tableName + " was stopped while it waited", e);
    }
    throw new MolgenisException(
        "Cube on "
            + tableName
            + " was refused: the server ran "
            + MAX_CONCURRENT
            + " cubes for the whole "
            + timeoutSeconds
            + " seconds this cube waited. Try again later.");
  }

  private String runCube() {
    SqlCubeQueryPlan plan = null;
    try {
      plan = new SqlCubeQueryPlan(schema, tableMetadata(), this);
      List<ResultQuery<Record>> statements = plan.statements();
      if (logger.isDebugEnabled()) {
        statements.forEach(statement -> logger.debug(statement.getSQL(ParamType.INLINED)));
      }
      List<Map<String, Object>> groups =
          new CubeResult(plan.model, getSelect().getOffset(), getSelect().getLimit())
              .groups(fetchInOneSnapshot(statements));
      return MolgenisObjectMapper.PUBLIC
          .getWriter()
          .writeValueAsString(Map.of(getSelect().getColumn(), groups));
    } catch (MolgenisException e) {
      throw isTimeout(e) ? timeoutError(plan) : e;
    } catch (JsonProcessingException | RuntimeException e) {
      if (isTimeout(e)) {
        throw timeoutError(plan);
      }
      throw new SqlMolgenisException(QUERY_FAILED, e);
    }
  }

  /**
   * Runs the statements one after the other in one read-only transaction, so they all see one
   * snapshot. Inside a caller's transaction it sets no work_mem, because that setting would stay
   * for the rest of that transaction.
   */
  private List<Result<Record>> fetchInOneSnapshot(List<ResultQuery<Record>> statements) {
    long deadline = System.nanoTime() + timeoutSeconds * NANOS_PER_SECOND;
    if (schema.getDatabase().inTx()) {
      return fetchBeforeDeadline(null, statements, deadline);
    }
    return schema
        .getJooq()
        .transactionResult(
            configuration -> {
              DSLContext ctx = using(configuration);
              ctx.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY");
              ctx.execute(workMemStatement());
              return fetchBeforeDeadline(ctx, statements, deadline);
            });
  }

  private static List<Result<Record>> fetchBeforeDeadline(
      DSLContext ctx, List<ResultQuery<Record>> statements, long deadline) {
    List<Result<Record>> results = new ArrayList<>();
    for (ResultQuery<Record> statement : statements) {
      long remaining = deadline - System.nanoTime();
      if (remaining <= 0) {
        throw new CubeTimeout();
      }
      int seconds = (int) Math.max(1, (remaining + NANOS_PER_SECOND - 1) / NANOS_PER_SECOND);
      statement.queryTimeout(seconds);
      results.add(ctx == null ? statement.fetch() : ctx.fetch(statement));
    }
    return results;
  }

  /** The database can cancel any statement of the cube, also one that reads the metadata. */
  private MolgenisException timeoutError(SqlCubeQueryPlan plan) {
    logTimeout();
    CubeTimeoutAdvice advice =
        new CubeTimeoutAdvice(tableName, timeoutSeconds, maxTimeoutSeconds());
    return plan == null ? advice.whilePlanning() : advice.afterPlanning(plan.model, plan.cells);
  }

  /** Logs column names and paths only: a filter value can be a person's data. */
  private void logTimeout() {
    List<String> dimensions = new ArrayList<>();
    List<String> filters = new ArrayList<>();
    collectFilterPaths(getSelect().getFilter(), "", filters);
    collectFilterPaths(getFilter(), "", filters);
    for (SelectColumn sub : getSelect().getSubselect()) {
      collectPaths(sub, "", dimensions, filters);
    }
    logger.warn(
        "Cube timed out: schema {}, table {}, limit {} seconds, dimensions {}, filters {}",
        schema.getName(),
        tableName,
        timeoutSeconds,
        dimensions,
        filters);
  }

  private static void collectPaths(
      SelectColumn select, String prefix, List<String> dimensions, List<String> filters) {
    collectFilterPaths(select.getFilter(), prefix, filters);
    if (select.getColumn().startsWith("_")) {
      return;
    }
    String path = prefix.isEmpty() ? select.getColumn() : prefix + "." + select.getColumn();
    if (select.getSubselect().isEmpty()) {
      dimensions.add(path);
    }
    for (SelectColumn sub : select.getSubselect()) {
      collectPaths(sub, path, dimensions, filters);
    }
  }

  private static void collectFilterPaths(Filter filter, String prefix, List<String> paths) {
    if (filter == null) {
      return;
    }
    String path = prefix;
    if (filter.getColumn() != null) {
      path = prefix.isEmpty() ? filter.getColumn() : prefix + "." + filter.getColumn();
    }
    if (filter.getValues() != null) {
      paths.add(path);
    }
    for (Filter sub : filter.getSubfilters()) {
      collectFilterPaths(sub, path, paths);
    }
  }

  private static String workMemStatement() {
    int megabytes =
        (Integer)
            EnvironmentProperty.getParameter(MOLGENIS_CUBE_WORK_MEM_MB, DEFAULT_WORK_MEM_MB, INT);
    return "SET LOCAL work_mem = '" + megabytes + "MB'";
  }

  private static boolean isTimeout(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof CubeTimeout
          || cause instanceof SQLException sqlException
              && SqlMolgenisException.QUERY_CANCELED.equals(sqlException.getSQLState())) {
        return true;
      }
    }
    return false;
  }

  /** The time limit of the whole cube ran out between two of its statements. */
  private static final class CubeTimeout extends RuntimeException {
    CubeTimeout() {
      super("Cube time limit reached", null, false, false);
    }
  }

  /** What a column is in a cube: a link to a node, a dimension, a label of a node, or nothing. */
  public static Kind kindOf(Column column) {
    if (column.isSystemColumn()) {
      return Kind.NONE;
    }
    if (column.isReference()) {
      return Kind.LINK;
    }
    return switch (column.getColumnType()) {
      case ENUM, ENUM_ARRAY, BOOL, BOOL_ARRAY -> Kind.VALUE;
      case DATE, DATE_ARRAY -> Kind.BIN_DATE;
      case DATETIME, DATETIME_ARRAY -> Kind.BIN_DATETIME;
      case INT, NON_NEGATIVE_INT, LONG, DECIMAL ->
          CubeBins.of(column) == null ? Kind.NONE : Kind.BIN_NUMBER;
      case STRING, TEXT, EMAIL, HYPERLINK, AUTO_ID -> Kind.LABEL;
      default -> Kind.NONE;
    };
  }

  @Override
  public Query timeout(int seconds) {
    timeoutSeconds = seconds;
    return this;
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    throw new MolgenisException("A cube can only be retrieved as JSON");
  }

  private static int maxTimeoutSeconds() {
    return (Integer)
        EnvironmentProperty.getParameter(
            MOLGENIS_CUBE_MAX_TIMEOUT_SECONDS, DEFAULT_MAX_TIMEOUT_SECONDS, INT);
  }

  private SqlTableMetadata tableMetadata() {
    SqlTableMetadata table = schema.getTableMetadata(tableName);
    if (table == null) {
      throw new MolgenisException(
          "Cube failed: table " + tableName + " unknown in schema " + schema.getName());
    }
    return table;
  }

  static String quoted(String... names) {
    return name(names).toString();
  }

  static Field<Object> qualified(String table, String column) {
    return field(name(table, column));
  }

  static Select<Record> selectedRootsQuery(DSLContext jooq, org.jooq.Table<Record> rootRows) {
    return jooq.select(asterisk()).from(rootRows);
  }
}
