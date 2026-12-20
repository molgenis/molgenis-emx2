package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.denseRank;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.rowNumber;
import static org.jooq.impl.DSL.using;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_MAX_CONCURRENT;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_MAX_TIMEOUT_SECONDS;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_WORK_MEM_MB;
import static org.molgenis.emx2.sql.CubeModel.isBelow;
import static org.molgenis.emx2.sql.CubeModel.isDeclaredAbove;
import static org.molgenis.emx2.sql.CubeModel.isRefbackByRef;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jooq.DataType;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.QueryPart;
import org.jooq.Record;
import org.jooq.Result;
import org.jooq.ResultQuery;
import org.jooq.Select;
import org.jooq.SelectJoinStep;
import org.jooq.SelectLimitStep;
import org.jooq.SelectSelectStep;
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.CubeModel.Access;
import org.molgenis.emx2.sql.CubeModel.Item;
import org.molgenis.emx2.sql.CubeModel.Key;
import org.molgenis.emx2.sql.CubeModel.KeyKind;
import org.molgenis.emx2.sql.CubeModel.Measure;
import org.molgenis.emx2.sql.CubeModel.Node;
import org.molgenis.emx2.sql.CubeModel.Ordering;
import org.molgenis.emx2.sql.CubeModel.Partial;
import org.molgenis.emx2.sql.CubeModel.PartialRole;
import org.molgenis.emx2.sql.SqlQuery.PathSets;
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
 *
 * <p>Every statement has one form. Each node of the tree gives a relation of distinct (key of its
 * parent, dimensions below it), built from the deepest node up with inner joins on equality. A node
 * that may have no member also gives the groups where it has none, as one more branch of a union
 * all. The root's relation is then grouped on the dimensions and counted. A filter's set of
 * referenced rows that itself has a path into a further table is computed once per statement as a
 * CTE and read wherever the filter applies; a set from one table stays inline.
 *
 * <p>One statement counts the root and every counted list that can ride along: the list's members
 * add their counts and measure values as partial sums at the member grain, and each level sums
 * them. A counted node that cannot ride, because a level, a ref_array body or a binned array could
 * put one root twice into a group, keeps a statement of its own, merged in Java by the group keys.
 */
public class SqlCubeQuery extends QueryBean {
  public static final String CUBE_SUFFIX = "_cube";
  public static final String COUNT_FIELD = "_count";
  public static final String SUM_FIELD = "_sum";
  public static final String AVG_FIELD = "_avg";
  public static final String EXISTS_FIELD = "_exists";
  public static final String RANGE_FIELD = "_range";
  private static final Logger logger = LoggerFactory.getLogger(SqlCubeQuery.class);
  private static final int MAX_SPLIT = 4;
  static final int MAX_BRANCHES = 300;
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
  private static final String UNNEST_VALUE = "v";
  static final String SELECTED = "selected_roots";
  static final String PARENT = "parent";
  private static final String ANCESTOR = "anc";
  private static final String ANCESTOR_ROWS = "t_rows";
  private static final String TERM = "name";
  private static final String UP = "up";
  private static final String COLUMN_SEPARATOR = ", ";
  private static final String NULL = "null";
  private static final String GROUP_BY = " group by ";
  private static final String UNION_ALL = " union all ";
  private static final String CROSS_LATERAL = " cross join lateral unnest(";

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
    Plan plan = null;
    try {
      plan = new Plan(tableMetadata());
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
  private MolgenisException timeoutError(Plan plan) {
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

  private final class Plan {
    final DSLContext jooq = schema.getJooq();
    final CubeModel model;
    final List<Node> nodes;
    final List<Key> keys;
    final SqlTableMetadata rootTable;
    final Node root;
    final Filter topFilter;
    final SqlCubeCells cells;
    final List<Node> counted;
    final List<Node> riders;
    final List<Node> implied;
    final Filter rootFilter;
    final Map<Node, List<String>> indexOrderedColumnsByNode = new HashMap<>();
    final List<Ordering> orderings;
    final boolean pagesInJava;

    Plan(SqlTableMetadata rootTable) {
      this.rootTable = rootTable;
      this.model = new CubeModel(schema, rootTable, SqlCubeQuery.this);
      this.topFilter = model.topFilter;
      this.root = model.root;
      this.nodes = model.nodes;
      this.keys = model.keys;
      this.orderings = model.orderings;
      this.pagesInJava = model.pagesInJava;
      nodes.forEach(node -> indexOrderedColumnsByNode.put(node, indexOrderedColumns(node)));
      this.cells =
          anyRowLevelRestricted()
              ? null
              : SqlCubeCells.of(
                  jooq,
                  nodes,
                  keys,
                  needsSelectedRoots(topFilter),
                  rootRows(topFilter, PathSets.NONE),
                  node -> memberRows(node, PathSets.NONE));
      this.implied = impliedLists();
      this.rootFilter = withoutImplied(topFilter, implied);
      this.counted = nodes.stream().filter(Node::isMeasured).toList();
      this.riders = counted.stream().filter(this::isRider).toList();
    }

    /**
     * The root's statement first. It counts the root and carries the counts and sums of every
     * rider. Every other counted node has a statement of its own.
     */
    List<ResultQuery<Record>> statements() {
      List<ResultQuery<Record>> statements = new ArrayList<>();
      if (cells != null) {
        return List.of(
            rootStatement(jooq.with(cells.ctes()).select(rootFields()).from(cells.measured())));
      }
      for (Node node : counted) {
        if (riders.contains(node)) {
          continue;
        }
        SqlCubeQueryStatement statement = new SqlCubeQueryStatement(node);
        statements.add(
            node == root
                ? rootStatement(
                    jooq.select(rootFields())
                        .from(statement.table(statement.sql()).as(root.measureAlias)))
                : statement.query(statement.sql()));
      }
      return statements;
    }

    private ResultQuery<Record> rootStatement(SelectJoinStep<Record> query) {
      for (Node node : nodes) {
        if (node.hasKind(Kind.LABEL)) {
          query =
              query
                  .leftJoin(tableWithInheritanceJoin(node.table).as(node.labelTableAlias))
                  .on(labelJoin(node));
        }
      }
      return pagesInJava ? query : paged(query.orderBy(orderFields()));
    }

    private Select<Record> paged(SelectLimitStep<Record> ordered) {
      int limit = getSelect().getLimit();
      int offset = getSelect().getOffset();
      if (limit > 0) {
        return ordered.limit(limit).offset(offset);
      }
      return ordered.offset(offset);
    }

    private List<Field<?>> rootFields() {
      List<Field<?>> fields = new ArrayList<>();
      for (Key key : keys) {
        fields.add(qualified(root.measureAlias, key.alias).as(key.alias));
      }
      for (Node counter : Stream.concat(Stream.of(root), riders.stream()).toList()) {
        fields.add(qualified(root.measureAlias, counter.countAlias).as(counter.countAlias));
        for (Measure measure : counter.measures.values()) {
          if (measure.sum) {
            fields.add(qualified(root.measureAlias, measure.sumAlias).as(measure.sumAlias));
          }
          if (measure.avg) {
            fields.add(qualified(root.measureAlias, measure.avgAlias).as(measure.avgAlias));
          }
          if (!counter.grant.isExact()) {
            fields.add(
                qualified(root.measureAlias, measure.valueCountAlias).as(measure.valueCountAlias));
          }
        }
      }
      for (Node node : nodes) {
        for (Item item : node.items) {
          if (item.kind == Kind.LABEL) {
            fields.add(qualified(node.labelTableAlias, item.column.getName()).as(item.labelAlias));
          }
        }
      }
      if (pagesInJava) {
        fields.addAll(rankFields());
      }
      return fields;
    }

    private List<OrderField<?>> orderFields() {
      List<OrderField<?>> order = new ArrayList<>();
      for (Ordering ordering : orderings) {
        order.add(nullsLast(orderField(ordering), ordering.order() == Order.DESC));
      }
      order.addAll(keyOrderFields());
      return order;
    }

    private List<OrderField<?>> keyOrderFields() {
      List<OrderField<?>> order = new ArrayList<>();
      for (Key key : keys) {
        order.add(nullsLast(qualified(root.measureAlias, key.alias), key.descending));
      }
      return order;
    }

    /**
     * The groups of an order that names a separate count can only be ordered after the merge. The
     * root's statement ranks every other entry, so no string is compared in Java.
     */
    private List<Field<?>> rankFields() {
      List<Field<?>> ranks = new ArrayList<>();
      int position = 0;
      for (Ordering ordering : orderings) {
        if (!ordering.separateCount()) {
          OrderField<?> order = nullsLast(orderField(ordering), ordering.order() == Order.DESC);
          ranks.add(denseRank().over(DSL.orderBy(order)).as(CubeResult.RANK_PREFIX + position));
        }
        position++;
      }
      List<OrderField<?>> keyOrder = keyOrderFields();
      if (!keyOrder.isEmpty()) {
        ranks.add(rowNumber().over(DSL.orderBy(keyOrder)).as(CubeResult.KEY_RANK));
      }
      return ranks;
    }

    private Field<?> orderField(Ordering ordering) {
      Node node = ordering.node();
      if (COUNT_FIELD.equals(ordering.leaf()) && node == root) {
        return qualified(root.measureAlias, root.countAlias);
      }
      for (Item item : node.items) {
        if (item.column != null && item.column.getName().equals(ordering.leaf())) {
          if (item.key != null) {
            return qualified(root.measureAlias, item.key.alias);
          }
          if (item.labelAlias != null) {
            return qualified(node.labelTableAlias, ordering.leaf());
          }
        }
      }
      throw CubeModel.orderError(ordering.path());
    }

    private static OrderField<?> nullsLast(Field<?> field, boolean descending) {
      return descending ? field.desc().nullsLast() : field.asc().nullsLast();
    }

    private org.jooq.Condition labelJoin(Node node) {
      List<org.jooq.Condition> same = new ArrayList<>();
      for (int i = 0; i < node.identity.size(); i++) {
        same.add(
            qualified(root.measureAlias, node.identity.get(i).alias)
                .eq(qualified(node.labelTableAlias, node.identityTargets.get(i))));
      }
      return DSL.and(same);
    }

    /**
     * A counted list whose members the root's statement counts as partial sums: it holds a
     * dimension, so it is an optional child anyway; each member has one parent chain of refbacks to
     * the root, no unnest repeats a row on that chain, and nothing in the cube can put one root
     * twice into a group. A list without a dimension would double the union branches, so it keeps
     * its own statement.
     */
    private boolean isRider(Node unit) {
      if (unit == root || !unit.splits || !isRefbackChain(unit)) {
        return false;
      }
      for (Node step = unit; step != root; step = step.parent) {
        if (unnestsRows(step)) {
          return false;
        }
      }
      return !repeatsRoots(unit);
    }

    /** Each row of the node has one parent row at every step up to the root. */
    private boolean isRefbackChain(Node unit) {
      for (Node step = unit; step != root; step = step.parent) {
        if (!isRefbackByRef(step)) {
          return false;
        }
      }
      return true;
    }

    private boolean unnestsRows(Node step) {
      return step.items.stream().anyMatch(item -> item.key != null && item.isArray())
          || step.items.stream()
              .map(item -> item.child)
              .filter(child -> child != null && child.splits)
              .anyMatch(
                  child ->
                      child.access == Access.ARRAY
                          || (child.access == Access.BODY && child.link.isRefArray()));
    }

    /**
     * A level or a body joined through an unnest, or a binned array, can put one root twice into a
     * group, and partial counts would add its members twice.
     */
    private boolean repeatsRoots(Node unit) {
      return nodes.stream().anyMatch(node -> node.level != null)
          || nodes.stream()
              .filter(node -> !isBelow(node, unit))
              .anyMatch(
                  node ->
                      (node.access == Access.BODY
                              && !isBelow(unit, node)
                              && node.link != null
                              && node.link.isRefArray())
                          || node.items.stream()
                              .anyMatch(
                                  item -> item.key != null && item.isArray() && item.isBin()));
    }

    /**
     * The lists of the root whose node filter is also a top filter on the same link. Their roots
     * are the roots with a member, so the top filter need not select them a second time.
     */
    private List<Node> impliedLists() {
      return root.items.stream()
          .map(item -> item.child)
          .filter(
              child ->
                  child != null
                      && child.isFiltered()
                      && isRefbackByRef(child)
                      && topFilter.getSubfilters().stream()
                          .anyMatch(top -> isTopFilterOf(top, child)))
          .toList();
    }

    private boolean isTopFilterOf(Filter top, Node list) {
      return list.link.getName().equals(top.getColumn())
          && top.getOperator() == null
          && sameFilters(top.getSubfilters(), list.filter.getSubfilters());
    }

    private Filter withoutImplied(Filter top, List<Node> lists) {
      List<Filter> kept =
          top.getSubfilters().stream()
              .filter(sub -> lists.stream().noneMatch(list -> isTopFilterOf(sub, list)))
              .toList();
      return kept.size() == top.getSubfilters().size()
          ? top
          : new FilterBean(Operator.AND, kept.toArray(Filter[]::new));
    }

    private boolean sameFilters(Collection<Filter> left, Collection<Filter> right) {
      if (left.size() != right.size()) {
        return false;
      }
      Iterator<Filter> other = right.iterator();
      return left.stream().allMatch(filter -> sameFilter(filter, other.next()));
    }

    private boolean sameFilter(Filter left, Filter right) {
      return Objects.equals(left.getColumn(), right.getColumn())
          && left.getOperator() == right.getOperator()
          && Arrays.deepEquals(left.getValues(), right.getValues())
          && sameFilters(left.getSubfilters(), right.getSubfilters());
    }

    private boolean needsSelectedRoots() {
      return needsSelectedRoots(rootFilter);
    }

    private boolean needsSelectedRoots(Filter filter) {
      return !filter.getSubfilters().isEmpty()
          || getSearchTerms().length > 0
          || rootTable.isSubclass()
          || root.grant.isRowLevelRestricted();
    }

    private boolean anyRowLevelRestricted() {
      return nodes.stream().anyMatch(node -> node.grant.isRowLevelRestricted());
    }

    private org.jooq.Table<Record> rootRows(Filter filter, PathSets pathSets) {
      return new SqlQuery(schema, tableName)
          .filteredRows(rootTable, root.alias, filter, getSearchTerms(), pathSets)
          .asTable(root.alias);
    }

    private org.jooq.Table<Record> memberRows(Node node, PathSets pathSets) {
      if (!node.isFiltered()) {
        return tableWithInheritanceJoin(node.table).as(node.alias);
      }
      return new SqlQuery(schema, tableName)
          .filteredRows(
              (SqlTableMetadata) node.table, node.alias, node.filter, new String[0], pathSets)
          .asTable(node.alias);
    }

    /**
     * Moves the columns a declared index serves to the front, in the order of that index. Postgres
     * before 17 does not reorder GROUP BY keys, so this order lets the index stream.
     */
    private List<String> indexOrderedColumns(Node node) {
      Set<String> keyColumns = new HashSet<>();
      keys.stream()
          .filter(key -> key.owner == node && key.column != null)
          .forEach(key -> keyColumns.add(key.column));
      if (keyColumns.isEmpty()) {
        return List.of();
      }
      for (List<String> entry : node.table.getCubeIndexEntries()) {
        List<String> dimensions =
            node.table.getCubeIndexDatabaseColumns(entry.subList(0, entry.size() - 1));
        if (keyColumns.equals(new HashSet<>(dimensions))) {
          return node.table.getCubeIndexDatabaseColumns(entry);
        }
      }
      return List.of();
    }

    private static boolean hasInheritance(TableMetadata table) {
      return table.isSubclass() || !table.getSubclassTables().isEmpty();
    }

    /**
     * The statement of one counted node. Its relation holds, for each group of dimension values,
     * the keys of that node once; the statement counts them. The root's statement also carries the
     * riders: each rider adds, per member, one count and its measure values, and every level sums
     * them. The path from the root to the node is present in every row; every other optional node
     * also gives its groups without a member.
     */
    private final class SqlCubeQueryStatement implements PathSets {
      final Node unit;
      final List<Node> rides;
      final Set<Node> path = new HashSet<>();
      final List<QueryPart> parts = new ArrayList<>();
      final Map<String, String> ctes = new LinkedHashMap<>();
      final Map<String, String> pathSetNames = new HashMap<>();
      final Set<Node> deferred = new HashSet<>();
      final Map<Node, String> rowTexts = new HashMap<>();
      final Map<String, PartialRole> partialRoles = new HashMap<>();

      /**
       * Branches multiply across tables, so the cap counts every select written in the statement.
       */
      private int branchTotal;

      SqlCubeQueryStatement(Node unit) {
        this.unit = unit;
        this.rides = unit == root ? riders : List.of();
        for (Node step = unit; step != null; step = step.parent) {
          path.add(step);
        }
        for (Node rider : rides) {
          rider.partials().forEach(partial -> partialRoles.put(partial.name(), partial.role()));
        }
      }

      /**
       * The columns a child's relation joins to its parent: the child's side and the parent's side.
       */
      private record Join(List<String> up, String upFrom, List<String> side, String sideFrom) {}

      /** The children of a node that its relation reads, and which of them may be absent. */
      private record Children(
          List<Node> bodies, List<Node> arrays, List<Node> inlines, List<Node> optional) {}

      /** The relation as text, and as its branches when a parent may join each branch itself. */
      private record Relation(String text, List<String> branches) {}

      /** One written select: its column names, and the names of its columns that are constants. */
      private record Branch(String sql, List<String> names, Set<String> constants) {}

      /** One column of a branch; a constant has the same value in every row. */
      private record Selected(String name, String expr, boolean constant) {
        String sql() {
          return expr + " as " + quoted(name);
        }
      }

      /** The statement: the root's relation grouped on every key, its unit keys counted. */
      String sql() {
        String relation = "(" + relation(root).text() + ") as " + quoted("d");
        List<Node> leveled = leveledNodes();
        if (!leveled.isEmpty()) {
          relation = "(" + toAncestorTerms(relation, leveled) + ") as " + quoted("d");
        }
        List<String> select = new ArrayList<>();
        List<String> keyNames = new ArrayList<>();
        for (Key key : keys) {
          select.add(quoted("d", key.alias) + " as " + quoted(key.alias));
          keyNames.add(key.alias);
        }
        select.add("count(*) as " + quoted(unit.countAlias));
        select.addAll(measureSelects(unit, false));
        for (Node rider : rides) {
          select.add(
              "cast(sum("
                  + quoted("d", rider.memberCountAlias)
                  + ") as bigint) as "
                  + quoted(rider.countAlias));
          select.addAll(measureSelects(rider, true));
        }
        String sql =
            "select "
                + String.join(COLUMN_SEPARATOR, select)
                + " from "
                + relation
                + (keyNames.isEmpty() ? "" : GROUP_BY + groupOrder(keyNames, Set.of()));
        return ctes.isEmpty()
            ? sql
            : "with " + String.join(COLUMN_SEPARATOR, ctes.values()) + " " + sql;
      }

      ResultQuery<Record> query(String sql) {
        return jooq.resultQuery(sql, parts.toArray(QueryPart[]::new));
      }

      org.jooq.Table<Record> table(String sql) {
        return DSL.table("(" + sql + ")", parts.toArray(QueryPart[]::new));
      }

      private Relation relation(Node node) {
        Children children = children(node);
        int combos = 1 << children.optional().size();
        Map<Node, List<String>> sources = new HashMap<>();
        for (Node child : children.bodies()) {
          sources.put(child, childFrom(child, combos, !children.optional().contains(child)));
        }
        List<Branch> written = new ArrayList<>();
        for (int mask = 0; mask < combos; mask++) {
          List<Node> absent = new ArrayList<>();
          for (int i = 0; i < children.optional().size(); i++) {
            if ((mask & (1 << i)) == 0) {
              absent.add(children.optional().get(i));
            }
          }
          for (Map<Node, String> chosen : branchCombinations(children, absent, sources)) {
            Branch branch = branch(node, children, absent, chosen);
            checkBranchCount(branch.sql());
            written.add(branch);
          }
        }
        List<String> branches = written.stream().map(Branch::sql).toList();
        List<String> names = written.get(written.size() - 1).names();
        String all = String.join(UNION_ALL, branches);
        if (holdsNoRepeats(node, children)) {
          return new Relation(all, branches);
        }
        if (rides.isEmpty() && isArrayStep(node)) {
          deferred.add(node);
          return new Relation(all, branches);
        }
        if (carriesPartials(node)) {
          return new Relation(summedPartials(all, names), List.of());
        }
        return new Relation(unionGrouped(written, names), List.of());
      }

      /**
       * The relation of a child as a FROM item: inline, or a CTE where several branches read it.
       */
      private List<String> childFrom(Node child, int combos, boolean forced) {
        Relation relation = relation(child);
        int reads = forced ? combos : combos / 2;
        if (reads <= 1) {
          return relation.branches().size() > 1 && relation.branches().size() <= MAX_SPLIT
              ? relation.branches().stream().map(text -> "(" + text + ")").toList()
              : List.of("(" + relation.text() + ")");
        }
        ctes.put(child.bodyCte, quoted(child.bodyCte) + " as (" + relation.text() + ")");
        return List.of(quoted(child.bodyCte));
      }

      /** Each way to read the present children: one branch of each, in turn. */
      private List<Map<Node, String>> branchCombinations(
          Children children, List<Node> absent, Map<Node, List<String>> sources) {
        List<Map<Node, String>> result = new ArrayList<>();
        result.add(new HashMap<>());
        for (Node child : children.bodies()) {
          if (absent.contains(child)) {
            continue;
          }
          List<String> items = sources.get(child);
          List<Map<Node, String>> next = new ArrayList<>();
          for (Map<Node, String> chosen : result) {
            for (String item : items) {
              Map<Node, String> copy = new HashMap<>(chosen);
              copy.put(child, item);
              next.add(copy);
            }
          }
          result = next;
        }
        return result;
      }

      private Branch branch(
          Node node, Children children, List<Node> absent, Map<Node, String> sources) {
        List<Node> present = new ArrayList<>();
        children.bodies().stream().filter(child -> !absent.contains(child)).forEach(present::add);
        boolean skip = canSkipRows(node, children, present);
        Node driver = skip ? present.get(0) : null;
        List<String> from = new ArrayList<>();
        List<String> where = new ArrayList<>();
        Function<String, String> self = column -> quoted(node.alias, column);
        Map<Node, Join> joins = new HashMap<>();
        Join own = node.parent == null ? null : join(node, "x");
        if (skip) {
          Map<String, String> known = new HashMap<>();
          List<String> referenced = referencedNames(driver);
          for (int i = 0; i < referenced.size(); i++) {
            known.put(referenced.get(i), quoted(driver.bodyAlias, UP + i));
          }
          self = known::get;
          from.add(sources.get(driver) + " as " + quoted(driver.bodyAlias));
          if (needsSelectedRoots()) {
            where.add(isSelectedRoot(root.pkColumns, self));
          }
        } else {
          from.add(nodeRows(node));
          if (own != null) {
            from.add(own.upFrom());
            if (node.link.isRefback()) {
              own.up().forEach(up -> where.add(up + " is not null"));
            }
          }
        }
        for (Node child : children.optional()) {
          if (absent.contains(child)) {
            where.add(noMemberCondition(child, self));
          }
        }
        for (Item item : node.items) {
          if (item.key != null && item.isArray()) {
            from.add(valueUnnest(node, item));
          }
        }
        for (Node child : children.arrays()) {
          String array = self.apply(child.references().get(0).getColumnName());
          if (path.contains(child)) {
            from.add(unnest(List.of(array), child.alias));
            where.add(quoted(child.alias, "e0") + " is not null");
          } else {
            from.add(
                isDedupedInRow(node)
                    ? dedupedUnnest(array, child.alias)
                    : safeUnnest(array, child.alias));
          }
        }
        for (Node child : present) {
          if (child == driver) {
            continue;
          }
          Join join = join(child, "ul" + child.index, self);
          from.add(join.sideFrom());
          joins.put(child, join);
        }
        for (Node child : present) {
          if (child != driver) {
            Join join = joins.get(child);
            from.add(
                " join "
                    + sources.get(child)
                    + " as "
                    + quoted(child.bodyAlias)
                    + " on "
                    + equalities(upColumns(child, join.up().size()), join.side()));
          }
        }
        for (Node child : children.inlines()) {
          if (path.contains(child)) {
            where.add(self.apply(child.pkColumns.get(0)) + " is not null");
          }
        }
        List<Selected> select = columns(node, absent, self, own == null ? List.of() : own.up());
        String sql =
            "select "
                + select.stream().map(Selected::sql).collect(Collectors.joining(COLUMN_SEPARATOR))
                + " from "
                + String.join("", from)
                + (where.isEmpty() ? "" : " where " + String.join(" and ", where));
        return new Branch(
            sql,
            select.stream().map(Selected::name).toList(),
            select.stream()
                .filter(Selected::constant)
                .map(Selected::name)
                .collect(Collectors.toSet()));
      }

      private void checkBranchCount(String written) {
        branchTotal += written.split(UNION_ALL, -1).length;
        if (branchTotal > MAX_BRANCHES) {
          throw new MolgenisException(
              "A cube can write at most "
                  + MAX_BRANCHES
                  + " union branches for the optional refs and lists it reads, found "
                  + branchTotal
                  + ". Select fewer optional refs or lists.");
        }
      }

      /**
       * Each branch groups on its own, so that the branches run in parallel; the union groups
       * again.
       */
      private String unionGrouped(List<Branch> written, List<String> names) {
        if (written.size() == 1) {
          Branch only = written.get(0);
          return only.sql() + GROUP_BY + groupOrder(names, only.constants());
        }
        List<String> parts = new ArrayList<>();
        for (Branch branch : written) {
          parts.add("(" + branch.sql() + GROUP_BY + groupOrder(names, branch.constants()) + ")");
        }
        return "select * from ("
            + String.join(UNION_ALL, parts)
            + ") as t"
            + GROUP_BY
            + groupOrder(names, Set.of());
      }

      /** Groups on the keys and adds the partial counts of the members in each group. */
      private String summedPartials(String all, List<String> names) {
        int plain = (int) names.stream().filter(name -> !partialRoles.containsKey(name)).count();
        List<String> select = new ArrayList<>();
        for (String name : names) {
          String column = quoted("t", name);
          PartialRole role = partialRoles.get(name);
          String value = role == null ? column : "sum(" + column + ")";
          boolean counts = role != null && role != PartialRole.SUM;
          select.add((counts ? "cast(" + value + " as bigint)" : value) + " as " + quoted(name));
        }
        List<String> ordinals =
            groupOrderColumns(names, Set.of()).stream()
                .filter(ordinal -> ordinal <= plain)
                .map(String::valueOf)
                .toList();
        return "select "
            + String.join(COLUMN_SEPARATOR, select)
            + " from ("
            + all
            + ") as t"
            + (ordinals.isEmpty() ? "" : GROUP_BY + String.join(COLUMN_SEPARATOR, ordinals));
      }

      private String groupOrder(List<String> names, Set<String> skip) {
        List<Integer> ordered = groupOrderColumns(names, skip);
        return ordered.isEmpty()
            ? "1"
            : String.join(COLUMN_SEPARATOR, ordered.stream().map(String::valueOf).toList());
      }

      private List<Integer> groupOrderColumns(List<String> names, Set<String> skip) {
        List<Integer> ordered = new ArrayList<>();
        for (Node served : nodes) {
          for (String indexColumn : indexOrderedColumnsByNode.get(served)) {
            for (int i = 0; i < names.size(); i++) {
              if (!ordered.contains(i + 1) && isIndexColumn(served, names.get(i), indexColumn)) {
                ordered.add(i + 1);
              }
            }
          }
        }
        for (int i = 1; i <= names.size(); i++) {
          if (!ordered.contains(i) && !skip.contains(names.get(i - 1))) {
            ordered.add(i);
          }
        }
        return ordered;
      }

      private boolean isIndexColumn(Node served, String name, String indexColumn) {
        Key key = keyNamed(name);
        if (key != null) {
          return key.owner == served && indexColumn.equals(key.column);
        }
        int position = unit.pkAliases.indexOf(name);
        return position >= 0 && served == unit && indexColumn.equals(unit.pkColumns.get(position));
      }

      private Key keyNamed(String alias) {
        return keys.stream().filter(key -> key.alias.equals(alias)).findFirst().orElse(null);
      }

      /** The root's own table is read only for its dimensions, selection and foreign keys. */
      private boolean canSkipRows(Node node, Children children, List<Node> present) {
        if (node != root || present.isEmpty() || !node.measures.isEmpty()) {
          return false;
        }
        boolean ownKeys = node.items.stream().anyMatch(item -> item.key != null);
        boolean refbacks = children.bodies().stream().allMatch(child -> child.link.isRefback());
        if (ownKeys || !refbacks || !children.arrays().isEmpty() || !children.inlines().isEmpty()) {
          return false;
        }
        Node driver = present.get(0);
        List<String> names = referencedNames(driver);
        return children.bodies().stream()
                .allMatch(child -> names.containsAll(referencedNames(child)))
            && (unit != root || names.containsAll(root.pkColumns));
      }

      private List<String> referencedNames(Node child) {
        return child.references().stream().map(Reference::getReferencedColumnName).toList();
      }

      /**
       * How the child joins its parent. The child side and the parent side are the same number of
       * expressions, to be equal one by one. An array of keys is unnested on the side that holds
       * it, so every join is on equality.
       */
      private Join join(Node child, String lateral, Function<String, String> parent) {
        Column link = child.link;
        String own = quoted(child.alias);
        List<String> up = new ArrayList<>();
        List<String> side = new ArrayList<>();
        String upFrom = "";
        String sideFrom = "";
        if (!link.isRefback()) {
          List<Reference> refs = child.references();
          List<String> arrays = new ArrayList<>();
          for (Reference ref : refs) {
            up.add(own + "." + quoted(ref.getReferencedColumnName()));
            boolean array = link.isRefArray() && isArrayReference(ref, refs);
            if (array) {
              side.add(quoted(lateral, "e" + arrays.size()));
              arrays.add(parent.apply(ref.getColumnName()));
            } else {
              side.add(parent.apply(ref.getColumnName()));
            }
          }
          if (!arrays.isEmpty()) {
            sideFrom = unnest(arrays, lateral);
          }
        } else {
          Column back = child.refBack();
          List<Reference> refs = child.references();
          List<String> arrays = new ArrayList<>();
          for (Reference ref : refs) {
            side.add(parent.apply(ref.getReferencedColumnName()));
            boolean array = back.isRefArray() && isArrayReference(ref, refs);
            if (array) {
              up.add(quoted("ul" + child.index, "e" + arrays.size()));
              arrays.add(own + "." + quoted(ref.getColumnName()));
            } else {
              up.add(own + "." + quoted(ref.getColumnName()));
            }
          }
          if (!arrays.isEmpty()) {
            upFrom = unnest(arrays, "ul" + child.index);
          }
        }
        return new Join(up, upFrom, side, sideFrom);
      }

      private Join join(Node child, String lateral) {
        return join(child, lateral, column -> quoted(child.parent.alias, column));
      }

      /** Whether the row of a node that may have no member holds that none exists. */
      private String noMemberCondition(Node child, Function<String, String> parent) {
        Join join = join(child, "x" + child.index, parent);
        return "not exists (select 1 from "
            + nodeRows(child)
            + join.upFrom()
            + join.sideFrom()
            + " where "
            + equalities(join.up(), join.side())
            + ")";
      }

      private String isSelectedRoot(List<String> columns, Function<String, String> self) {
        List<String> roots = columns.stream().map(column -> quoted(SELECTED, column)).toList();
        return "exists (select 1 from "
            + selectedRoots()
            + " where "
            + equalities(roots, columns.stream().map(self).toList())
            + ")";
      }

      private String valueUnnest(Node node, Item item) {
        return nullSafeUnnest(
            quoted(node.alias, item.column.getName()), quoted("u" + item.key.alias), UNNEST_VALUE);
      }

      /**
       * The select list of one branch: the parent key, every key below, the unit keys, measures.
       */
      private List<Selected> columns(
          Node node, List<Node> absent, Function<String, String> self, List<String> up) {
        List<Selected> select = new ArrayList<>();
        for (int i = 0; i < up.size(); i++) {
          select.add(new Selected(UP + i, up.get(i), false));
        }
        for (Key key : keys) {
          if (isBelow(key.origin, node)) {
            select.add(keyColumn(node, key, absent, self));
          }
        }
        if (isBelow(unit, node)) {
          List<String> carried = carriedNames();
          for (int i = 0; i < carried.size(); i++) {
            select.add(new Selected(carried.get(i), carriedValue(node, self, i), false));
          }
        }
        for (Node rider : rides) {
          if (isBelow(rider, node)) {
            for (Partial partial : rider.partials()) {
              select.add(
                  new Selected(partial.name(), partialValue(node, rider, absent, partial), false));
            }
          }
        }
        return select;
      }

      private Selected keyColumn(
          Node node, Key key, List<Node> absent, Function<String, String> self) {
        if (key.origin == node) {
          return new Selected(
              key.alias, ownKeyValue(node, key, self), key.kind == KeyKind.PRESENCE);
        }
        Node child = childToward(node, key.origin);
        boolean missing = absent.contains(child);
        return switch (child.access) {
          case BODY ->
              missing
                  ? absentKey(key)
                  : new Selected(key.alias, quoted(child.bodyAlias, key.alias), false);
          case ARRAY ->
              missing ? absentKey(key) : new Selected(key.alias, quoted(child.alias, "e0"), false);
          case INLINE ->
              new Selected(key.alias, self.apply(child.pkColumns.get(key.position)), false);
          case ROOT -> throw new IllegalStateException("The root is no child");
        };
      }

      private Selected absentKey(Key key) {
        return new Selected(key.alias, absentValue(key), true);
      }

      /** A union of branches needs the same type in each branch, also where the key is absent. */
      private String absentValue(Key key) {
        return switch (key.kind) {
          case PRESENCE -> "false";
          case BIN -> typedNull(SQLDataType.INTEGER);
          case IDENTITY ->
              typedNull(
                  key.origin.table.getPrimaryKeyFields().stream()
                      .filter(
                          field ->
                              field.getName().equals(key.origin.identityTargets.get(key.position)))
                      .map(Field::getDataType)
                      .findFirst()
                      .orElse(null));
          case VALUE -> {
            DataType<?> type = key.item.column.getJooqField().getDataType();
            yield typedNull(key.item.isArray() ? type.getArrayComponentDataType() : type);
          }
        };
      }

      private String ownKeyValue(Node node, Key key, Function<String, String> self) {
        return switch (key.kind) {
          case PRESENCE -> "true";
          case IDENTITY -> self.apply(node.pkColumns.get(key.position));
          case VALUE, BIN -> {
            Item item = key.item;
            String value =
                item.isArray()
                    ? quoted("u" + key.alias, UNNEST_VALUE)
                    : quoted(node.alias, item.column.getName());
            if (item.isBin()) {
              yield placeholder(item.bins.index(field(DSL.sql(value))));
            }
            yield value;
          }
        };
      }

      /** The unit's key or measure, read from its own row or from the relation below. */
      private String carriedValue(Node node, Function<String, String> self, int index) {
        int keyCount = unit.pkAliases.size();
        if (node == unit) {
          return index < keyCount
              ? self.apply(unit.pkColumns.get(index))
              : quoted(node.alias, measureColumn(unit, index - keyCount).getName());
        }
        if (unit.parent == node && unit.access != Access.BODY) {
          return unit.access == Access.ARRAY
              ? quoted(unit.alias, "e0")
              : self.apply(unit.pkColumns.get(index));
        }
        Node child = childToward(node, unit);
        return quoted(child.bodyAlias, carriedNames().get(index));
      }

      private Column measureColumn(Node owner, int position) {
        return new ArrayList<>(owner.measures.values()).get(position).column;
      }

      private Node childToward(Node node, Node below) {
        return node.items.stream()
            .map(item -> item.child)
            .filter(child -> child != null && isBelow(below, child))
            .findFirst()
            .orElseThrow();
      }

      /**
       * What a rider adds at a node: from its own row, itself, the value of each measure and
       * whether it has one; from the relation below, the sums that relation holds, or none where it
       * is absent.
       */
      private String partialValue(Node node, Node rider, List<Node> absent, Partial partial) {
        if (node == rider) {
          return ownPartialValue(node, partial);
        }
        Node child = childToward(node, rider);
        if (!absent.contains(child)) {
          return quoted(child.bodyAlias, partial.name());
        }
        return partial.role() == PartialRole.SUM
            ? "cast(null as "
                + partial
                    .measure()
                    .column
                    .getJooqField()
                    .getDataType()
                    .getCastTypeName(jooq.configuration())
                + ")"
            : "0";
      }

      private String ownPartialValue(Node node, Partial partial) {
        if (partial.role() == PartialRole.MEMBERS) {
          return "1";
        }
        String column = quoted(node.alias, partial.measure().column.getName());
        return partial.role() == PartialRole.SUM
            ? column
            : "case when " + column + " is null then 0 else 1 end";
      }

      private List<String> upColumns(Node child, int size) {
        List<String> up = new ArrayList<>();
        for (int i = 0; i < size; i++) {
          up.add(quoted(child.bodyAlias, UP + i));
        }
        return up;
      }

      /** The names of what the relation carries up for the unit: its keys and measure values. */
      List<String> carriedNames() {
        List<String> carried = new ArrayList<>(unit.pkAliases);
        unit.measures.values().forEach(measure -> carried.add(measure.flatAlias));
        return carried;
      }

      /** The selected roots, computed once per statement. */
      String selectedRoots() {
        if (!ctes.containsKey(SELECTED)) {
          String rows = placeholder(selectedRootsQuery(jooq, rootRows(rootFilter, this)));
          ctes.put(SELECTED, quoted(SELECTED) + " as materialized (" + rows + ")");
        }
        return quoted(SELECTED);
      }

      /**
       * Computes the subquery once as a CTE and reads that. It lands in ctes before its reader, as
       * Postgres requires, so a caller must not hold ctes open: computeIfAbsent throws on this add.
       */
      @Override
      public SelectSelectStep share(SelectSelectStep subQuery) {
        String cte =
            pathSetNames.computeIfAbsent(
                jooq.renderInlined(subQuery),
                sql -> {
                  String created = "path_set_" + pathSetNames.size();
                  ctes.put(
                      created,
                      quoted(created) + " as materialized (" + placeholder(subQuery) + ")");
                  return created;
                });
        return (SelectSelectStep) jooq.select(asterisk()).from(DSL.table(name(cte)));
      }

      /** The rows of a node, with the node's filter, as a FROM item. */
      String nodeRows(Node node) {
        if (node == root && needsSelectedRoots()) {
          return selectedRoots() + " as " + quoted(node.alias);
        }
        if (!node.isFiltered() && !hasInheritance(node.table)) {
          return quoted(node.table.getSchemaName(), node.table.getTableName())
              + " as "
              + quoted(node.alias);
        }
        return rowTexts.computeIfAbsent(
            node,
            ignored ->
                "("
                    + placeholder(jooq.select(asterisk()).from(memberRows(node, this)))
                    + ") as "
                    + quoted(node.alias));
      }

      String placeholder(QueryPart part) {
        parts.add(part);
        return "{" + (parts.size() - 1) + "}";
      }

      private List<Node> leveledNodes() {
        return nodes.stream()
            .filter(node -> node.level != null && !node.identity.isEmpty())
            .toList();
      }

      private List<String> measureSelects(Node owner, boolean partial) {
        List<String> select = new ArrayList<>();
        for (Measure measure : owner.measures.values()) {
          String value = quoted("d", measure.flatAlias);
          String sum = quoted("d", measure.partialSumAlias);
          String have = quoted("d", measure.partialValueAlias);
          if (!owner.grant.isExact()) {
            select.add(
                (partial ? "cast(sum(" + have + ") as bigint)" : "count(" + value + ")")
                    + " as "
                    + quoted(measure.valueCountAlias));
          }
          if (measure.sum) {
            select.add(
                (partial ? "sum(" + sum + ")" : "sum(" + value + ")")
                    + " as "
                    + quoted(measure.sumAlias));
          }
          if (measure.avg) {
            select.add(
                (partial
                        ? "sum("
                            + sum
                            + ")"
                            + (isIntegral(measure) ? "::numeric" : "")
                            + " / nullif(sum("
                            + have
                            + "), 0)"
                        : "avg(" + value + ")")
                    + " as "
                    + quoted(measure.avgAlias));
          }
        }
        return select;
      }

      /** Postgres averages integers as numeric, so the division of two sums must too. */
      private boolean isIntegral(Measure measure) {
        ColumnType type = measure.column.getColumnType();
        return type == INT || type == ColumnType.NON_NEGATIVE_INT || type == ColumnType.LONG;
      }

      /**
       * Replaces each term by its ancestor at the node's level, after the relation holds each term
       * once per root. A term above that level stays itself.
       */
      private String toAncestorTerms(String relation, List<Node> leveled) {
        List<String> select = new ArrayList<>();
        StringBuilder joins = new StringBuilder();
        for (Key key : keys) {
          Node node = key.origin;
          if (key.kind == KeyKind.IDENTITY && leveled.contains(node)) {
            String terms = quoted(node.ancestorTermsAlias);
            ctes.computeIfAbsent(
                node.ancestorTermsAlias,
                name ->
                    terms
                        + " as (select * from "
                        + placeholder(ancestorRows(node))
                        + " as "
                        + quoted(ANCESTOR_ROWS)
                        + ")");
            String join = "l" + key.alias;
            joins
                .append(" left join ")
                .append(terms)
                .append(" as ")
                .append(quoted(join))
                .append(" on ")
                .append(quoted(join, TERM))
                .append(" = ")
                .append(quoted("d", key.alias));
            select.add(
                "coalesce("
                    + quoted(join, ANCESTOR)
                    + ", "
                    + quoted("d", key.alias)
                    + ") as "
                    + quoted(key.alias));
          } else {
            select.add(quoted("d", key.alias) + " as " + quoted(key.alias));
          }
        }
        List<String> ordinals = new ArrayList<>();
        for (int i = 1; i <= select.size(); i++) {
          ordinals.add(String.valueOf(i));
        }
        for (String name : carriedNames()) {
          String column = quoted("d", name);
          select.add(column + " as " + quoted(name));
          ordinals.add(String.valueOf(select.size()));
        }
        return "select "
            + String.join(COLUMN_SEPARATOR, select)
            + " from "
            + relation
            + joins
            + GROUP_BY
            + String.join(COLUMN_SEPARATOR, ordinals);
      }

      /**
       * The terms of an ontology with the ancestor each has at the node's depth, top terms being 1.
       * Terms above that depth are their own ancestor.
       */
      private org.jooq.Table<Record> ancestorRows(Node node) {
        return DSL.table(
            "(with recursive t(term, depth, anc) as (select o.{1}, 1, o.{1} from {0} o"
                + " where o.{2} is null union all select c.{1}, t.depth + 1,"
                + " case when t.depth + 1 <= "
                + node.level
                + " then c.{1} else t.anc end from {0} c join t on c.{2} = t.term)"
                + " select term as "
                + TERM
                + ", anc as "
                + ANCESTOR
                + " from t)",
            node.table.getJooqTable(),
            name(node.identityTargets.get(0)),
            name(PARENT));
      }

      boolean mustBePresent(Node node) {
        return path.contains(node) || implied.contains(node) || !mayBeAbsent(node);
      }

      /** A required, unfiltered ref that the user sees in full always has a row. */
      boolean mayBeAbsent(Node node) {
        if (node.access == Access.ARRAY) {
          return true;
        }
        boolean always =
            node.link.isRef()
                && isDeclaredAbove(node)
                && !node.isFiltered()
                && !node.grant.isRowLevelRestricted();
        return !always;
      }

      boolean isRead(Node node) {
        return node.splits
            || path.contains(node)
            || implied.contains(node)
            || carriesPartials(node);
      }

      private boolean carriesPartials(Node node) {
        return rides.stream().anyMatch(rider -> isBelow(rider, node));
      }

      Children children(Node node) {
        List<Node> bodies = new ArrayList<>();
        List<Node> arrays = new ArrayList<>();
        List<Node> inlines = new ArrayList<>();
        List<Node> optional = new ArrayList<>();
        for (Item item : node.items) {
          Node child = item.child;
          if (child == null || !isRead(child)) {
            continue;
          }
          switch (child.access) {
            case BODY -> bodies.add(child);
            case ARRAY -> arrays.add(child);
            default -> inlines.add(child);
          }
          if (child.access == Access.BODY && !mustBePresent(child)) {
            optional.add(child);
          }
        }
        return new Children(bodies, arrays, inlines, optional);
      }

      /**
       * The rows of the node, with their children, hold no repeat of (parent key, dimensions, unit
       * keys): the node's primary key is among the columns the relation holds or an equality filter
       * pins, and no unnest multiplies a row.
       */
      private boolean holdsNoRepeats(Node node, Children children) {
        boolean unnested =
            (!children.arrays().isEmpty() && !isDedupedInRow(node))
                || children.bodies().stream().anyMatch(this::unnestsParentColumn)
                || node.items.stream().anyMatch(item -> item.key != null && item.isArray())
                || (node.parent != null && unnestsOwnColumn(node));
        if (unnested || children.bodies().stream().anyMatch(deferred::contains)) {
          return false;
        }
        if (node == root && unit != root) {
          return joinsOnlyPath(children) && isRefbackChain(unit);
        }
        Set<String> held = new HashSet<>(pinnedColumns(node));
        if (node.parent != null) {
          held.addAll(parentKeyColumns(node));
        }
        if (node == unit || unit.parent == node && unit.access == Access.INLINE) {
          held.addAll(unit.pkColumns);
        }
        for (Key key : keys) {
          if (key.owner == node && key.column != null) {
            held.add(key.column);
          }
        }
        List<String> primary =
            node.table.getPrimaryKeyFields().stream().map(Field::getName).toList();
        return held.containsAll(primary);
      }

      /** The root joins only the path to the unit, so no sibling repeats a unit row. */
      private boolean joinsOnlyPath(Children children) {
        return children.bodies().stream().allMatch(path::contains);
      }

      /** The columns of the node that its filter fixes to one value. */
      private Set<String> pinnedColumns(Node node) {
        Set<String> columns = new HashSet<>();
        if (!node.isFiltered() || node.filter.getOperator() == Operator.OR) {
          return columns;
        }
        for (Filter sub : node.filter.getSubfilters()) {
          Column column = node.table.getColumnByNameIncludingSubclasses(sub.getColumn());
          if (column == null) {
            continue;
          }
          if (!sub.getSubfilters().isEmpty()) {
            columns.addAll(compositeReferencePinnedByKey(column, sub));
          } else if (isOneValue(sub)) {
            if (column.isRef() && column.getReferences().size() == 1) {
              columns.add(column.getReferences().get(0).getColumnName());
            } else if (!column.isReference() && !column.isArray()) {
              columns.add(column.getName());
            }
          }
        }
        return columns;
      }

      private boolean isOneValue(Filter filter) {
        return filter.getSubfilters().isEmpty()
            && filter.getValues() != null
            && filter.getValues().length == 1
            && (filter.getOperator() == Operator.EQUALS
                || filter.getOperator() == Operator.MATCH_ANY);
      }

      /**
       * A composite reference whose only column that is not shared with the node's own key is named
       * by one value of the referenced key: that column is pinned.
       */
      private List<String> compositeReferencePinnedByKey(Column column, Filter nested) {
        if (!column.isRef() || nested.getSubfilters().size() != 1) {
          return List.of();
        }
        List<Reference> own =
            column.getReferences().stream().filter(ref -> !ref.isOverlappingRef()).toList();
        Filter key = nested.getSubfilters().iterator().next();
        boolean namesKey =
            own.size() == 1
                && isOneValue(key)
                && own.get(0).getReferencedColumnName().equals(key.getColumn());
        return namesKey ? List.of(own.get(0).getColumnName()) : List.of();
      }

      /** The columns of the node that its key to the parent holds as they are. */
      private List<String> parentKeyColumns(Node node) {
        if (!node.link.isRefback()) {
          return node.references().stream().map(Reference::getReferencedColumnName).toList();
        }
        return node.refBack().isRef()
            ? node.references().stream().map(Reference::getColumnName).toList()
            : List.of();
      }

      /**
       * A relation that is grouped after an unnest repeats its rows only once the parent has
       * grouped them: grouping first sorts or hashes rows that a join would have reduced.
       */
      private boolean isArrayStep(Node node) {
        return node.parent != null && (unnestsParentColumn(node) || unnestsOwnColumn(node));
      }

      /** The link is an array in the parent's rows, unnested there into one row per key. */
      private boolean unnestsParentColumn(Node child) {
        return child.link.isRefArray() && hasArrayReference(child.references());
      }

      /** The link is a refback of an array in the child's rows, unnested there. */
      private boolean unnestsOwnColumn(Node child) {
        return child.link.isRefback()
            && child.refBack().isRefArray()
            && hasArrayReference(child.references());
      }

      private boolean hasArrayReference(List<Reference> refs) {
        return refs.stream().anyMatch(ref -> isArrayReference(ref, refs));
      }

      private boolean isArrayReference(Reference ref, List<Reference> refs) {
        return refs.size() == 1 || !ref.isOverlappingRef();
      }

      /**
       * The root's array dimension holds each term once per row, so no group is needed after the
       * unnest. A join above the relation, for a level, would move under the per-root loop.
       */
      private boolean isDedupedInRow(Node node) {
        return node == root && unit == root && rides.isEmpty() && leveledNodes().isEmpty();
      }

      private String equalities(List<String> left, List<String> right) {
        List<String> same = new ArrayList<>();
        for (int i = 0; i < left.size(); i++) {
          same.add(left.get(i) + " = " + right.get(i));
        }
        return String.join(" and ", same);
      }

      private String unnest(List<String> arrays, String lateral) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < arrays.size(); i++) {
          names.add("e" + i);
        }
        return CROSS_LATERAL
            + String.join(COLUMN_SEPARATOR, arrays)
            + ") as "
            + quoted(lateral)
            + "("
            + String.join(COLUMN_SEPARATOR, names)
            + ")";
      }

      /**
       * An array that is only a dimension: every term once, and one empty term where it has none.
       */
      private String safeUnnest(String array, String lateral) {
        return nullSafeUnnest("array_remove(" + array + ", null)", quoted(lateral), "e0");
      }

      private String dedupedUnnest(String array, String lateral) {
        return " cross join lateral (select distinct e0 from unnest("
            + nonEmpty("array_remove(" + array + ", null)")
            + ") as u(e0)) as "
            + quoted(lateral);
      }

      private String nullSafeUnnest(String given, String lateral, String column) {
        return CROSS_LATERAL + nonEmpty(given) + ") as " + lateral + "(" + column + ")";
      }

      private String nonEmpty(String given) {
        String array =
            !rides.isEmpty()
                ? "(select coalesce(array_agg(distinct u), '{}') from unnest(" + given + ") as u)"
                : given;
        return "case when cardinality("
            + array
            + ") > 0 then "
            + array
            + " else array_append("
            + array
            + ", null) end";
      }

      private String typedNull(DataType<?> type) {
        return type == null ? NULL : NULL + "::" + type.getCastTypeName();
      }
    }
  }

  private static String quoted(String... names) {
    return name(names).toString();
  }

  static Field<Object> qualified(String table, String column) {
    return field(name(table, column));
  }

  static Select<Record> selectedRootsQuery(DSLContext jooq, org.jooq.Table<Record> rootRows) {
    return jooq.select(asterisk()).from(rootRows);
  }
}
