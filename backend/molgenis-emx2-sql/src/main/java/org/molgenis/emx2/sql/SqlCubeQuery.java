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
  private static final int MAX_ALIAS_LENGTH = 40;
  private static final int MAX_SPLIT = 4;
  static final int MAX_BRANCHES = 300;
  private static final int DEFAULT_WORK_MEM_MB = 256;
  private static final int DEFAULT_MAX_TIMEOUT_SECONDS = 600;
  private static final int DEFAULT_MAX_CONCURRENT = 3;
  private static final int MAX_CONCURRENT =
      intParameter(MOLGENIS_CUBE_MAX_CONCURRENT, DEFAULT_MAX_CONCURRENT);
  static final Semaphore RUNNING = new Semaphore(MAX_CONCURRENT, true);
  private static final long NANOS_PER_SECOND = 1_000_000_000L;
  private static final String RANK_PREFIX = "o_";
  private static final String KEY_RANK = "key_rank";
  private static final String WAYS_OUT =
      "Add a filter to the cube, or split it per group: run one cube per value of a dimension.";
  private static final String QUERY_FAILED = "Cube query failed";
  private static final String UNNEST_VALUE = "v";
  static final String SELECTED = "selected_roots";
  private static final String PARENT = "parent";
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
  public Query timeout(int seconds) {
    timeoutSeconds = seconds;
    return this;
  }

  private static int intParameter(String name, int fallback) {
    return (Integer) EnvironmentProperty.getParameter(name, fallback, INT);
  }

  private static int maxTimeoutSeconds() {
    return intParameter(MOLGENIS_CUBE_MAX_TIMEOUT_SECONDS, DEFAULT_MAX_TIMEOUT_SECONDS);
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

  /**
   * An SQL alias that stays unique through its counter prefix and tells what it stands for. The
   * name part is cut so the alias stays well under the 63 bytes Postgres keeps of an identifier.
   */
  private static String alias(String prefix, String... names) {
    String body =
        Arrays.stream(names)
            .filter(name -> !name.isEmpty())
            .reduce((a, b) -> a + "_" + b)
            .orElse("")
            .replaceAll("[^A-Za-z0-9_]", "_");
    int room = MAX_ALIAS_LENGTH - prefix.length() - 1;
    if (room <= 0 || body.isEmpty()) {
      return prefix;
    }
    return prefix + "_" + body.substring(0, Math.min(body.length(), room));
  }

  private static String q(String... names) {
    return name(names).toString();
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

  private SqlTableMetadata tableMetadata() {
    SqlTableMetadata table = schema.getTableMetadata(tableName);
    if (table == null) {
      throw new MolgenisException(
          "Cube failed: table " + tableName + " unknown in schema " + schema.getName());
    }
    return table;
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    throw new MolgenisException("A cube can only be retrieved as JSON");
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
      List<ResultQuery<Record>> units = plan.units();
      if (logger.isDebugEnabled()) {
        units.forEach(unit -> logger.debug(unit.getSQL(ParamType.INLINED)));
      }
      List<Map<String, Object>> groups = plan.groups(fetch(units));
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

  /** The database can cancel any statement of the cube, also one that reads the metadata. */
  private MolgenisException timeoutError(Plan plan) {
    logTimeout();
    if (plan != null) {
      return plan.timeoutError();
    }
    return new MolgenisException(
        "Cube on "
            + tableName
            + " did not finish within "
            + timeoutSeconds
            + " seconds while it was planned. "
            + WAYS_OUT
            + longerLimitAdvice());
  }

  private static String longerLimitAdvice() {
    return " A Manager of the schema or an admin can run the cube with a longer time limit, up to the"
        + " server maximum of "
        + maxTimeoutSeconds()
        + " seconds, with the timeout argument.";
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

  /** The time limit of the whole cube ran out between two of its statements. */
  private static final class CubeTimeout extends RuntimeException {
    CubeTimeout() {
      super("Cube time limit reached", null, false, false);
    }
  }

  /**
   * Runs the units one after the other in one read-only transaction, so they all see one snapshot.
   * Inside a caller's transaction it sets no work_mem, because that setting would stay for the rest
   * of that transaction.
   */
  private List<Result<Record>> fetch(List<ResultQuery<Record>> units) {
    long deadline = System.nanoTime() + timeoutSeconds * NANOS_PER_SECOND;
    if (schema.getDatabase().inTx()) {
      return fetchAll(null, units, deadline);
    }
    return schema
        .getJooq()
        .transactionResult(
            configuration -> {
              DSLContext ctx = using(configuration);
              ctx.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY");
              ctx.execute(workMemStatement());
              return fetchAll(ctx, units, deadline);
            });
  }

  private static List<Result<Record>> fetchAll(
      DSLContext ctx, List<ResultQuery<Record>> units, long deadline) {
    List<Result<Record>> results = new ArrayList<>();
    for (ResultQuery<Record> unit : units) {
      long remaining = deadline - System.nanoTime();
      if (remaining <= 0) {
        throw new CubeTimeout();
      }
      int seconds = (int) Math.max(1, (remaining + NANOS_PER_SECOND - 1) / NANOS_PER_SECOND);
      unit.queryTimeout(seconds);
      results.add(ctx == null ? unit.fetch() : ctx.fetch(unit));
    }
    return results;
  }

  private static String workMemStatement() {
    int megabytes = intParameter(MOLGENIS_CUBE_WORK_MEM_MB, DEFAULT_WORK_MEM_MB);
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

  /** What a key holds: a column value, a bin of one, the key of a node, or whether it has a row. */
  enum KeyKind {
    VALUE,
    BIN,
    IDENTITY,
    PRESENCE
  }

  static final class Key {
    final String alias;
    final KeyKind kind;
    final Node origin;
    final Item item;
    final int position;
    final boolean descending;
    Node owner;
    String column;
    String dimension;

    Key(String alias, KeyKind kind, Node origin, Item item, int position) {
      this.alias = alias;
      this.kind = kind;
      this.origin = origin;
      this.item = item;
      this.position = position;
      this.descending = kind == KeyKind.PRESENCE;
    }

    /** Marks the key as a plain database column of the owner's table, a possible index column. */
    Key from(Node owner, String column, String dimension) {
      this.owner = owner;
      this.column = column;
      this.dimension = dimension;
      return this;
    }
  }

  /** What a rider adds per member: the members, then of each measure its sum and its values. */
  private enum PartialRole {
    MEMBERS,
    SUM,
    VALUES
  }

  private record Partial(String name, PartialRole role, Measure measure) {}

  private static final class Measure {
    final Column column;
    final String flatAlias;
    final String sumAlias;
    final String avgAlias;
    final String valueCountAlias;
    final String partialSumAlias;
    final String partialValueAlias;
    final String identifier;
    boolean sum;
    boolean avg;

    Measure(Node node, Column column) {
      int position = node.measures.size();
      this.column = column;
      this.flatAlias = alias("v" + node.index + "_" + position, column.getName());
      this.sumAlias = alias("su" + node.index + "_" + position, column.getName());
      this.avgAlias = alias("av" + node.index + "_" + position, column.getName());
      this.valueCountAlias = alias("vc" + node.index + "_" + position, column.getName());
      this.partialSumAlias = "ps" + node.index + "_" + position;
      this.partialValueAlias = "pc" + node.index + "_" + position;
      this.identifier = column.getIdentifier();
    }
  }

  static final class Item {
    final Kind kind;
    final Column column;
    final Node child;
    final String alias;
    final String outName;
    Key key;
    CubeBins bins;
    String labelAlias;

    Item(Kind kind, Column column, Node child, String alias) {
      this.kind = kind;
      this.column = column;
      this.child = child;
      this.alias = alias;
      this.outName = outNameOf(kind, column, alias);
    }

    static Item of(Kind kind, Column column) {
      return new Item(kind, column, null, null);
    }

    boolean isBin() {
      return kind.isBin();
    }

    boolean isArray() {
      return column != null && column.isArray();
    }

    boolean needsCount() {
      return kind == Kind.COUNT || kind == Kind.EXISTS || kind == Kind.RANGE;
    }

    private static String outNameOf(Kind kind, Column column, String alias) {
      return switch (kind) {
        case COUNT -> COUNT_FIELD;
        case SUM -> SUM_FIELD;
        case AVG -> AVG_FIELD;
        case EXISTS -> EXISTS_FIELD;
        case RANGE -> RANGE_FIELD;
        default -> alias == null ? column.getIdentifier() : alias;
      };
    }
  }

  /** How the rows of a node reach the statement. */
  enum Access {
    ROOT,
    BODY,
    INLINE,
    ARRAY
  }

  static final class Node {
    final int index;
    final String alias;
    final TableMetadata table;
    final Column link;
    final Node parent;
    final Filter filter;
    final CubeGrant grant;
    final String countAlias;
    final String measureAlias;
    final String labelTableAlias;
    final String ancestorTermsAlias;
    final String bodyAlias;
    final String bodyCte;
    final String memberCountAlias;
    final List<Item> items = new ArrayList<>();
    final Map<String, Measure> measures = new LinkedHashMap<>();
    boolean count;
    boolean splits;
    Access access;
    Integer level;
    Key presence;
    final List<Key> identity = new ArrayList<>();
    final List<String> identityTargets = new ArrayList<>();
    final List<String> pkAliases = new ArrayList<>();
    final List<String> pkColumns = new ArrayList<>();
    Node pkOwner;
    private List<Reference> references;
    private Column refBack;

    Node(int index, TableMetadata table, Column link, Node parent, Filter filter, CubeGrant grant) {
      this.index = index;
      this.filter = filter;
      this.grant = grant;
      this.table = table;
      this.link = link;
      this.parent = parent;
      this.alias = parent == null ? alias("r", name()) : alias("n" + index, name());
      this.countAlias = alias("c" + index, name());
      this.measureAlias = alias("m" + index, name());
      this.labelTableAlias = alias("lb" + index, name());
      this.ancestorTermsAlias = alias("lt" + index, name());
      this.bodyAlias = alias("b" + index, name());
      this.bodyCte = alias("w" + index, name());
      this.memberCountAlias = "pn" + index;
    }

    String name() {
      return link == null ? table.getTableName() : link.getName();
    }

    List<Partial> partials() {
      List<Partial> partials = new ArrayList<>();
      partials.add(new Partial(memberCountAlias, PartialRole.MEMBERS, null));
      for (Measure measure : measures.values()) {
        partials.add(new Partial(measure.partialSumAlias, PartialRole.SUM, measure));
        partials.add(new Partial(measure.partialValueAlias, PartialRole.VALUES, measure));
      }
      return partials;
    }

    /** The references the node's link joins on: its own, or those of its refback column. */
    List<Reference> references() {
      if (references == null) {
        references = link.isRefback() ? refBack().getReferences() : link.getReferences();
      }
      return references;
    }

    Column refBack() {
      if (refBack == null) {
        refBack = link.getRefBackColumn();
      }
      return refBack;
    }

    boolean isFiltered() {
      return filter != null && !filter.getSubfilters().isEmpty();
    }

    boolean isList() {
      return link != null && !link.isRef();
    }

    boolean hasKind(Kind kind) {
      return items.stream().anyMatch(item -> item.kind == kind);
    }

    boolean isMeasured() {
      return parent == null || count || !measures.isEmpty();
    }

    boolean hasBin() {
      return items.stream().anyMatch(Item::isBin);
    }
  }

  /** Where an alias is read: the first statement that selects it, and its column there. */
  private record Slot(int statement, int column) {}

  /** A group with its order ranks read once: one per order entry, then the key rank. */
  private record Ranked(Merged row, long[] ranks) {}

  /** A group of the root's statement and the rows of the other statements at the same keys. */
  private static final class Merged {
    final Record root;
    final List<Record> others = new ArrayList<>();
    private final Map<String, Slot> slots;

    Merged(Record root, Map<String, Slot> slots) {
      this.root = root;
      this.slots = slots;
    }

    Object get(String alias) {
      Slot slot = slots.get(alias);
      if (slot == null) {
        return null;
      }
      Record record = slot.statement() == 0 ? root : others.get(slot.statement() - 1);
      return record == null ? null : record.get(slot.column());
    }

    long number(String alias) {
      Object value = get(alias);
      return value == null ? 0L : ((Number) value).longValue();
    }
  }

  /** A required link holds a value only for rows of the table that declares it, not a subclass. */
  static boolean isDeclaredAbove(Node node) {
    return (node.link.isRequired() || node.link.isPrimaryKey())
        && node.parent.table.getColumn(node.link.getName()) != null;
  }

  static Select<Record> selectedRootsQuery(DSLContext jooq, org.jooq.Table<Record> rootRows) {
    return jooq.select(asterisk()).from(rootRows);
  }

  static boolean isRefbackByRef(Node node) {
    return node.isList() && node.link.isRefback() && node.refBack().isRef();
  }

  static boolean isBelow(Node node, Node ancestor) {
    for (Node step = node; step != null; step = step.parent) {
      if (step == ancestor) {
        return true;
      }
    }
    return false;
  }

  static Field<Object> col(String table, String column) {
    return field(name(table, column));
  }

  /** The columns a child's relation joins to its parent: the child's side and the parent's side. */
  private record Join(List<String> up, String upFrom, List<String> side, String sideFrom) {}

  /** The children of a node that its relation reads, and which of them may be absent. */
  private record Kids(
      List<Node> bodies, List<Node> arrays, List<Node> inlines, List<Node> optional) {}

  private final class Plan {
    final DSLContext jooq = schema.getJooq();
    final SqlCubeFilter filters = new SqlCubeFilter(jooq);
    final List<Node> nodes;
    final List<Key> keys = new ArrayList<>();
    final SqlTableMetadata rootTable;
    final Node root;
    final Filter topFilter;
    final SqlCubeCells cells;
    final List<Node> counted;
    final List<Node> riders;
    final List<Node> implied;
    final Filter rootFilter;
    final Map<Node, List<String>> servingIndexes = new HashMap<>();
    final List<Ordering> orderings;
    final boolean pagesInJava;

    Plan(SqlTableMetadata rootTable) {
      this.rootTable = rootTable;
      CubeGrant.Touched touched = new CubeGrant.Touched();
      parseAt(CubeGrant.Level.VIEWER, touched);
      Parsed parsed = parseAt(touched.level(), touched);
      this.topFilter = parsed.topFilter();
      this.root = parsed.root();
      this.nodes = parsed.nodes();
      assign(root);
      nodes.forEach(node -> servingIndexes.put(node, servingIndex(node)));
      requireExactCountToOrder(touched);
      this.orderings =
          getOrderBy().entrySet().stream()
              .map(entry -> ordering(entry.getKey(), entry.getValue()))
              .toList();
      this.pagesInJava = orderings.stream().anyMatch(Ordering::separateCount) || dropsGroups();
      this.cells =
          anyRowLevelRestricted()
              ? null
              : SqlCubeCells.of(
                  jooq,
                  nodes,
                  keys,
                  rootsAreSelected(topFilter),
                  rootRows(topFilter, PathSets.NONE),
                  node -> memberRows(node, PathSets.NONE));
      this.implied = impliedLists();
      this.rootFilter = withoutImplied(topFilter, implied);
      this.counted = nodes.stream().filter(Node::isMeasured).toList();
      this.riders = counted.stream().filter(this::isRider).toList();
    }

    private record Parsed(Filter topFilter, Node root, List<Node> nodes) {}

    /**
     * An orderBy entry, read once; a separate count is that of a counted node other than the root.
     */
    private record Ordering(
        String path, Node node, String leaf, Order order, boolean separateCount) {}

    /**
     * Parses the select and the top filter with every grant no higher than cap. A pass at Viewer
     * finds the lowest level among the tables the query reads, and the lookups it closes; the
     * answering pass needs both before it reads any key.
     */
    private Parsed parseAt(CubeGrant.Level cap, CubeGrant.Touched touched) {
      try {
        CubeGrant rootGrant = rootGrant(cap, touched);
        Filter top = filters.resolve(getFilter(), rootGrant);
        List<Node> parsed = new ArrayList<>();
        Node parsedRoot = parse(parsed, rootTable, getSelect(), null, null, rootGrant);
        return new Parsed(top, parsedRoot, parsed);
      } catch (LevelRefusal e) {
        throw new MolgenisException(e.getMessage() + touched.because());
      }
    }

    private void requireExactCountToOrder(CubeGrant.Touched touched) {
      for (String path : getOrderBy().keySet()) {
        if (isCountPath(path) && !orderNode(path).grant.isExact()) {
          throw new MolgenisException(
              "Cube failed: orderby '"
                  + path
                  + "' needs Count permission, which this user lacks"
                  + touched.because());
        }
      }
    }

    private static boolean isCountPath(String path) {
      return COUNT_FIELD.equals(path) || path.endsWith("." + COUNT_FIELD);
    }

    private boolean anyRowLevelRestricted() {
      return nodes.stream().anyMatch(node -> node.grant.isRowLevelRestricted());
    }

    private static boolean hasInheritance(TableMetadata table) {
      return table.isSubclass() || !table.getSubclassTables().isEmpty();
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

    private CubeGrant rootGrant(CubeGrant.Level cap, CubeGrant.Touched touched) {
      CubeGrant grant = CubeGrant.root(schema.getDatabase(), rootTable, cap, touched);
      if (grant == null) {
        throw new LevelRefusal(
            "Cannot retrieve cube: requires EXISTS permission for table: "
                + rootTable.getTableName());
      }
      if (getSearchTerms().length > 0) {
        grant.readsSearch();
        if (!grant.isViewer()) {
          throw new LevelRefusal(
              "Cannot search a cube: requires VIEWER permission for table: "
                  + rootTable.getTableName());
        }
      }
      return grant;
    }

    Node parse(
        List<Node> parsed,
        TableMetadata table,
        SelectColumn select,
        Column link,
        Node parent,
        CubeGrant grant) {
      Node node =
          new Node(
              parsed.size(),
              table,
              link,
              parent,
              filters.resolve(select.getFilter(), grant),
              grant);
      node.level = checkedLevel(link, select.getLevel());
      parsed.add(node);
      for (SelectColumn sub : select.getSubselect()) {
        node.items.add(parseItem(parsed, node, sub));
      }
      node.count = node.items.stream().anyMatch(Item::needsCount);
      node.access = accessOf(node);
      node.splits =
          node.hasKind(Kind.VALUE)
              || node.hasBin()
              || node.hasKind(Kind.LABEL)
              || node.items.stream().anyMatch(item -> item.child != null && item.child.splits);
      return node;
    }

    private Access accessOf(Node node) {
      if (node.parent == null) {
        return Access.ROOT;
      }
      if (isArrayDimension(node)) {
        return Access.ARRAY;
      }
      return isJoined(node) ? Access.BODY : Access.INLINE;
    }

    private boolean isJoined(Node node) {
      return node.isList()
          || node.grant.isRowLevelRestricted()
          || node.isFiltered()
          || node.hasKind(Kind.VALUE)
          || node.hasBin()
          || node.hasKind(Kind.LINK)
          || !node.measures.isEmpty();
    }

    /**
     * The level of an ontology link, which needs an ontology table that names each term's parent.
     */
    private Integer checkedLevel(Column link, Integer level) {
      if (level == null) {
        return null;
      }
      if (link == null || !link.isOntology()) {
        throw new MolgenisException(
            "Cube failed: level can only be set on an ontology or ontology_array column");
      }
      if (level < 1) {
        throw new MolgenisException(
            "Cube failed: level of " + link.getName() + " must be 1 or more, found: " + level);
      }
      TableMetadata terms = link.getRefTable();
      if (terms.getColumn(PARENT) == null || terms.getPrimaryKeyColumns().size() != 1) {
        throw new MolgenisException(
            "Cube failed: level needs ontology table "
                + terms.getTableName()
                + " to have a parent column and one primary key");
      }
      return level;
    }

    private MolgenisException notOffered(Node node, String name) {
      return new LevelRefusal(notOfferedMessage(node, name));
    }

    private static String notOfferedMessage(Node node, String name) {
      return "Cube failed: "
          + name
          + " of table "
          + node.table.getTableName()
          + " is not available at your permission level";
    }

    private Item parseItem(List<Node> parsed, Node node, SelectColumn sub) {
      if (EXISTS_FIELD.equals(sub.getColumn())) {
        return Item.of(Kind.EXISTS, null);
      }
      if (RANGE_FIELD.equals(sub.getColumn())) {
        if (!node.grant.canRange()) {
          throw notOffered(node, RANGE_FIELD);
        }
        return Item.of(Kind.RANGE, null);
      }
      if (COUNT_FIELD.equals(sub.getColumn())) {
        if (!node.grant.canCount()) {
          throw notOffered(node, COUNT_FIELD);
        }
        return Item.of(Kind.COUNT, null);
      }
      if (SUM_FIELD.equals(sub.getColumn()) || AVG_FIELD.equals(sub.getColumn())) {
        if (!node.grant.canCount()) {
          throw notOffered(node, sub.getColumn());
        }
        return measureItem(node, sub);
      }
      Column column = node.grant.column(sub.getColumn());
      if (column == null) {
        throw new MolgenisException(
            "Cube failed: column "
                + sub.getColumn()
                + " unknown in table "
                + node.table.getTableName());
      }
      Kind kind = node.grant.kindAt(column);
      if (kind != Kind.LINK) {
        checkedLevel(null, sub.getLevel());
      }
      if (node.level != null && kind != Kind.LABEL) {
        throw new MolgenisException(
            "Cube failed: column "
                + column.getName()
                + " of "
                + node.link.getName()
                + "(level:"
                + node.level
                + ") is not available: at a level the node shows the ancestor term, so it offers"
                + " only the labels of that term");
      }
      return switch (kind) {
        case LINK -> linkItem(parsed, node, column, sub);
        case VALUE -> Item.of(Kind.VALUE, column);
        case BIN_DATE, BIN_DATETIME, BIN_NUMBER -> binItem(kind, column);
        case LABEL -> labelItem(node, column);
        case NONE, COUNT, SUM, AVG, EXISTS, RANGE ->
            throw new MolgenisException(
                "Cube failed: column "
                    + column.getName()
                    + " of type "
                    + column.getColumnType()
                    + " cannot be a dimension");
      };
    }

    private Item linkItem(List<Node> parsed, Node node, Column column, SelectColumn sub) {
      CubeGrant child = node.grant.child(column);
      if (child == null) {
        throw notOffered(node, column.getName() + " (leading to " + column.getRefTableName() + ")");
      }
      return new Item(
          Kind.LINK,
          column,
          parse(parsed, column.getRefTable(), sub, column, node, child),
          sub.getAlias());
    }

    private Item binItem(Kind kind, Column column) {
      Item item = Item.of(kind, column);
      item.bins = CubeBins.of(column);
      return item;
    }

    private Item measureItem(Node node, SelectColumn sub) {
      boolean isSum = SUM_FIELD.equals(sub.getColumn());
      for (SelectColumn selected : sub.getSubselect()) {
        Column column = node.grant.column(selected.getColumn());
        if (column == null || !column.getColumnType().isNumericType()) {
          throw new MolgenisException(
              "Cube failed: "
                  + sub.getColumn()
                  + " needs a numeric column of table "
                  + node.table.getTableName()
                  + ", found: "
                  + selected.getColumn());
        }
        if (!node.grant.offersMeasureOf(column)) {
          throw notOffered(node, sub.getColumn() + " of " + column.getName());
        }
        Measure measure =
            node.measures.computeIfAbsent(column.getName(), name -> new Measure(node, column));
        measure.sum |= isSum;
        measure.avg |= !isSum;
      }
      return Item.of(isSum ? Kind.SUM : Kind.AVG, null);
    }

    private Item labelItem(Node node, Column column) {
      if (!node.grant.isOpen(column)) {
        throw new LevelRefusal(notOfferedMessage(node, column.getName()) + node.grant.whyClosed());
      }
      if (node.parent == null) {
        throw new MolgenisException(
            "Cube failed: column "
                + column.getName()
                + " is a string, and strings are labels: they are only valid on a linked node, never at the root");
      }
      return Item.of(Kind.LABEL, column);
    }

    private Key newKey(Node origin, KeyKind kind, Item item, int position, String... names) {
      Key key = new Key(alias("k" + keys.size(), names), kind, origin, item, position);
      keys.add(key);
      return key;
    }

    void assign(Node node) {
      definePk(node);
      if (node.parent != null && node.splits) {
        if (node.hasKind(Kind.LABEL)) {
          for (int i = 0; i < node.pkColumns.size(); i++) {
            Key key =
                newKey(node, KeyKind.IDENTITY, null, i, node.name(), node.identityTargets.get(i));
            node.identity.add(
                node.level == null
                    ? key.from(node.pkOwner, node.pkColumns.get(i), node.link.getName())
                    : key);
          }
        } else {
          node.presence = newKey(node, KeyKind.PRESENCE, null, 0, node.name(), "present");
        }
      }
      for (Item item : node.items) {
        if (item.kind == Kind.VALUE || item.isBin()) {
          item.key =
              newKey(
                  node,
                  item.isBin() ? KeyKind.BIN : KeyKind.VALUE,
                  item,
                  0,
                  node.link == null ? "" : node.name(),
                  item.column.getName());
          if (item.kind == Kind.VALUE && !item.isArray()) {
            item.key.from(node, item.column.getName(), item.column.getName());
          }
        } else if (item.kind == Kind.LINK) {
          assign(item.child);
        } else if (item.kind == Kind.LABEL) {
          item.labelAlias =
              alias("l" + node.index + "_" + node.items.indexOf(item), item.column.getName());
        }
      }
    }

    /**
     * A ref_array or ontology_array that is only a dimension: the stored term is the group key, so
     * the array is unnested and the term table is read for labels after the grouping.
     */
    private boolean isArrayDimension(Node node) {
      if (node.parent == null || node.isFiltered()) {
        return false;
      }
      return node.link.isRefArray()
          && node.references().size() == 1
          && node.measures.isEmpty()
          && node.items.stream().allMatch(item -> item.kind == Kind.LABEL || item.needsCount())
          && !node.grant.isRowLevelRestricted();
    }

    private void definePk(Node node) {
      if (node.access == Access.ARRAY) {
        node.pkOwner = node;
        Reference ref = node.references().get(0);
        node.pkColumns.add(ref.getReferencedColumnName());
        node.identityTargets.add(ref.getReferencedColumnName());
      } else if (node.access != Access.INLINE) {
        node.pkOwner = node;
        for (Field<?> pkField : node.table.getPrimaryKeyFields()) {
          node.pkColumns.add(pkField.getName());
          node.identityTargets.add(pkField.getName());
        }
      } else {
        node.pkOwner = node.parent;
        for (Reference ref : node.references()) {
          node.pkColumns.add(ref.getColumnName());
          node.identityTargets.add(ref.getReferencedColumnName());
        }
      }
      if (node.pkColumns.isEmpty()) {
        throw new MolgenisException(
            "Cube failed: table " + node.table.getTableName() + " has no primary key");
      }
      for (int i = 0; i < node.pkColumns.size(); i++) {
        node.pkAliases.add(alias("p" + node.index + "_" + i, node.identityTargets.get(i)));
      }
    }

    /**
     * The root's statement first. It counts the root and carries the counts and sums of every
     * rider. Every other counted node has a statement of its own.
     */
    List<ResultQuery<Record>> units() {
      List<ResultQuery<Record>> units = new ArrayList<>();
      if (cells != null) {
        return List.of(
            rootUnit(jooq.with(cells.ctes()).select(rootFields()).from(cells.measured())));
      }
      for (Node node : counted) {
        if (riders.contains(node)) {
          continue;
        }
        Form form = new Form(node);
        units.add(
            node == root
                ? rootUnit(
                    jooq.select(rootFields())
                        .from(form.table(form.statement()).as(root.measureAlias)))
                : form.query(form.statement()));
      }
      return units;
    }

    private ResultQuery<Record> rootUnit(SelectJoinStep<Record> query) {
      for (Node node : nodes) {
        if (node.hasKind(Kind.LABEL)) {
          query =
              query
                  .leftJoin(tableWithInheritanceJoin(node.table).as(node.labelTableAlias))
                  .on(labelJoin(node));
        }
      }
      return pagesInJava ? query : limited(query.orderBy(orderFields()));
    }

    private Select<Record> limited(SelectLimitStep<Record> ordered) {
      int limit = getSelect().getLimit();
      int offset = getSelect().getOffset();
      if (limit > 0) {
        return ordered.limit(limit).offset(offset);
      }
      return ordered.offset(offset);
    }

    private org.jooq.Table<Record> rootRows(Filter filter, PathSets pathSets) {
      return new SqlQuery(schema, tableName)
          .filteredRows(rootTable, root.alias, filter, getSearchTerms(), pathSets)
          .asTable(root.alias);
    }

    private boolean rootsAreSelected() {
      return rootsAreSelected(rootFilter);
    }

    private boolean rootsAreSelected(Filter filter) {
      return !filter.getSubfilters().isEmpty()
          || getSearchTerms().length > 0
          || rootTable.isSubclass()
          || root.grant.isRowLevelRestricted();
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
     * The statement of one counted node. Its relation holds, for each group of dimension values,
     * the keys of that node once; the statement counts them. The root's statement also carries the
     * riders: each rider adds, per member, one count and its measure values, and every level sums
     * them. The path from the root to the node is present in every row; every other optional node
     * also gives its groups without a member.
     */
    private final class Form implements PathSets {
      final Node unit;
      final List<Node> rides;
      final Set<Node> path = new HashSet<>();
      final List<QueryPart> parts = new ArrayList<>();
      final Map<String, String> ctes = new LinkedHashMap<>();
      final Map<String, String> pathSetNames = new HashMap<>();
      final Set<Node> deferred = new HashSet<>();
      final Map<Node, String> rowTexts = new HashMap<>();
      final Map<String, PartialRole> partialRoles = new HashMap<>();

      Form(Node unit) {
        this.unit = unit;
        this.rides = unit == root ? riders : List.of();
        for (Node step = unit; step != null; step = step.parent) {
          path.add(step);
        }
        for (Node rider : rides) {
          rider.partials().forEach(partial -> partialRoles.put(partial.name(), partial.role()));
        }
      }

      private boolean carriesPartials(Node node) {
        return rides.stream().anyMatch(rider -> isBelow(rider, node));
      }

      /** The names of what the relation carries up for the unit: its keys and measure values. */
      List<String> carried() {
        List<String> carried = new ArrayList<>(unit.pkAliases);
        unit.measures.values().forEach(measure -> carried.add(measure.flatAlias));
        return carried;
      }

      String ph(QueryPart part) {
        parts.add(part);
        return "{" + (parts.size() - 1) + "}";
      }

      ResultQuery<Record> query(String sql) {
        return jooq.resultQuery(sql, parts.toArray(QueryPart[]::new));
      }

      org.jooq.Table<Record> table(String sql) {
        return DSL.table("(" + sql + ")", parts.toArray(QueryPart[]::new));
      }

      /** The statement: the root's relation grouped on every key, its unit keys counted. */
      String statement() {
        String relation = "(" + relation(root).text() + ") as " + q("d");
        List<Node> leveled = leveled();
        if (!leveled.isEmpty()) {
          relation = "(" + mapLevels(relation, leveled) + ") as " + q("d");
        }
        List<String> select = new ArrayList<>();
        List<String> keyNames = new ArrayList<>();
        for (Key key : keys) {
          select.add(q("d", key.alias) + " as " + q(key.alias));
          keyNames.add(key.alias);
        }
        select.add("count(*) as " + q(unit.countAlias));
        select.addAll(measureSelects(unit, false));
        for (Node rider : rides) {
          select.add(
              "cast(sum("
                  + q("d", rider.memberCountAlias)
                  + ") as bigint) as "
                  + q(rider.countAlias));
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

      private List<Node> leveled() {
        return nodes.stream()
            .filter(node -> node.level != null && !node.identity.isEmpty())
            .toList();
      }

      /**
       * The root's array dimension holds each term once per row, so no group is needed after the
       * unnest. A join above the relation, for a level, would move under the per-root loop.
       */
      private boolean isDedupedInRow(Node node) {
        return node == root && unit == root && rides.isEmpty() && leveled().isEmpty();
      }

      private List<String> measureSelects(Node owner, boolean partial) {
        List<String> select = new ArrayList<>();
        for (Measure measure : owner.measures.values()) {
          String value = q("d", measure.flatAlias);
          String sum = q("d", measure.partialSumAlias);
          String have = q("d", measure.partialValueAlias);
          if (!owner.grant.isExact()) {
            select.add(
                (partial ? "cast(sum(" + have + ") as bigint)" : "count(" + value + ")")
                    + " as "
                    + q(measure.valueCountAlias));
          }
          if (measure.sum) {
            select.add(
                (partial ? "sum(" + sum + ")" : "sum(" + value + ")")
                    + " as "
                    + q(measure.sumAlias));
          }
          if (measure.avg) {
            select.add(
                (partial
                        ? "sum("
                            + sum
                            + ")"
                            + (integral(measure) ? "::numeric" : "")
                            + " / nullif(sum("
                            + have
                            + "), 0)"
                        : "avg(" + value + ")")
                    + " as "
                    + q(measure.avgAlias));
          }
        }
        return select;
      }

      /** Postgres averages integers as numeric, so the division of two sums must too. */
      private boolean integral(Measure measure) {
        ColumnType type = measure.column.getColumnType();
        return type == INT || type == ColumnType.NON_NEGATIVE_INT || type == ColumnType.LONG;
      }

      /**
       * Replaces each term by its ancestor at the node's level, after the relation holds each term
       * once per root. A term above that level stays itself.
       */
      private String mapLevels(String relation, List<Node> leveled) {
        List<String> select = new ArrayList<>();
        StringBuilder joins = new StringBuilder();
        for (Key key : keys) {
          Node node = key.origin;
          if (key.kind == KeyKind.IDENTITY && leveled.contains(node)) {
            String terms = q(node.ancestorTermsAlias);
            ctes.computeIfAbsent(
                node.ancestorTermsAlias,
                name ->
                    terms
                        + " as (select * from "
                        + ph(ancestorRows(node))
                        + " as "
                        + q(ANCESTOR_ROWS)
                        + ")");
            String join = "l" + key.alias;
            joins
                .append(" left join ")
                .append(terms)
                .append(" as ")
                .append(q(join))
                .append(" on ")
                .append(q(join, TERM))
                .append(" = ")
                .append(q("d", key.alias));
            select.add(
                "coalesce("
                    + q(join, ANCESTOR)
                    + ", "
                    + q("d", key.alias)
                    + ") as "
                    + q(key.alias));
          } else {
            select.add(q("d", key.alias) + " as " + q(key.alias));
          }
        }
        List<String> ordinals = new ArrayList<>();
        for (int i = 1; i <= select.size(); i++) {
          ordinals.add(String.valueOf(i));
        }
        for (String name : carried()) {
          String column = q("d", name);
          select.add(column + " as " + q(name));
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

      /** The selected roots, computed once per statement. */
      String selectedRoots() {
        if (!ctes.containsKey(SELECTED)) {
          String rows = ph(selectedRootsQuery(jooq, rootRows(rootFilter, this)));
          ctes.put(SELECTED, q(SELECTED) + " as materialized (" + rows + ")");
        }
        return q(SELECTED);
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
                  ctes.put(created, q(created) + " as materialized (" + ph(subQuery) + ")");
                  return created;
                });
        return (SelectSelectStep) jooq.select(asterisk()).from(DSL.table(name(cte)));
      }

      /** The rows of a node, with the node's filter, as a FROM item. */
      String rows(Node node) {
        if (node == root && rootsAreSelected()) {
          return selectedRoots() + " as " + q(node.alias);
        }
        if (!node.isFiltered() && !hasInheritance(node.table)) {
          return q(node.table.getSchemaName(), node.table.getTableName()) + " as " + q(node.alias);
        }
        return rowTexts.computeIfAbsent(
            node,
            ignored ->
                "("
                    + ph(jooq.select(asterisk()).from(memberRows(node, this)))
                    + ") as "
                    + q(node.alias));
      }

      boolean isForced(Node node) {
        return path.contains(node) || implied.contains(node) || !canBeAbsent(node);
      }

      /** A required, unfiltered ref that the user sees in full always has a row. */
      boolean canBeAbsent(Node node) {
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

      boolean isRelevant(Node node) {
        return node.splits
            || path.contains(node)
            || implied.contains(node)
            || carriesPartials(node);
      }

      Kids kids(Node node) {
        List<Node> bodies = new ArrayList<>();
        List<Node> arrays = new ArrayList<>();
        List<Node> inlines = new ArrayList<>();
        List<Node> optional = new ArrayList<>();
        for (Item item : node.items) {
          Node child = item.child;
          if (child == null || !isRelevant(child)) {
            continue;
          }
          switch (child.access) {
            case BODY -> bodies.add(child);
            case ARRAY -> arrays.add(child);
            default -> inlines.add(child);
          }
          if (child.access == Access.BODY && !isForced(child)) {
            optional.add(child);
          }
        }
        return new Kids(bodies, arrays, inlines, optional);
      }

      /** The relation as text, and as its branches when a parent may join each branch itself. */
      private record Relation(String text, List<String> branches) {}

      /** One written select: its column names, and the names of its columns that are constants. */
      private record Branch(String sql, List<String> names, Set<String> constants) {}

      /** One column of a branch; a constant has the same value in every row. */
      private record Selected(String name, String expr, boolean constant) {
        String sql() {
          return expr + " as " + q(name);
        }
      }

      private Relation relation(Node node) {
        Kids kids = kids(node);
        int combos = 1 << kids.optional().size();
        Map<Node, List<String>> sources = new HashMap<>();
        for (Node child : kids.bodies()) {
          sources.put(child, source(child, combos, !kids.optional().contains(child)));
        }
        List<Branch> written = new ArrayList<>();
        for (int mask = 0; mask < combos; mask++) {
          List<Node> absent = new ArrayList<>();
          for (int i = 0; i < kids.optional().size(); i++) {
            if ((mask & (1 << i)) == 0) {
              absent.add(kids.optional().get(i));
            }
          }
          for (Map<Node, String> chosen : choices(kids, absent, sources)) {
            Branch branch = branch(node, kids, absent, chosen);
            checkBranchTotal(branch.sql());
            written.add(branch);
          }
        }
        List<String> branches = written.stream().map(Branch::sql).toList();
        List<String> names = written.get(written.size() - 1).names();
        String all = String.join(UNION_ALL, branches);
        if (isUnique(node, kids)) {
          return new Relation(all, branches);
        }
        if (rides.isEmpty() && isArrayStep(node)) {
          deferred.add(node);
          return new Relation(all, branches);
        }
        if (carriesPartials(node)) {
          return new Relation(summed(all, names), List.of());
        }
        return new Relation(grouped(written, names), List.of());
      }

      /**
       * Each branch groups on its own, so that the branches run in parallel; the union groups
       * again.
       */
      private String grouped(List<Branch> written, List<String> names) {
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

      /** Each way to read the present children: one branch of each, in turn. */
      private List<Map<Node, String>> choices(
          Kids kids, List<Node> absent, Map<Node, List<String>> sources) {
        List<Map<Node, String>> result = new ArrayList<>();
        result.add(new HashMap<>());
        for (Node child : kids.bodies()) {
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

      /** Groups on the keys and adds the partial counts of the members in each group. */
      private String summed(String all, List<String> names) {
        int plain = (int) names.stream().filter(name -> !partialRoles.containsKey(name)).count();
        List<String> select = new ArrayList<>();
        for (String name : names) {
          String column = q("t", name);
          PartialRole role = partialRoles.get(name);
          String value = role == null ? column : "sum(" + column + ")";
          boolean counts = role != null && role != PartialRole.SUM;
          select.add((counts ? "cast(" + value + " as bigint)" : value) + " as " + q(name));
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

      /**
       * The relation of a child as a FROM item: inline, or a CTE where several branches read it.
       */
      private List<String> source(Node child, int combos, boolean forced) {
        Relation relation = relation(child);
        int reads = forced ? combos : combos / 2;
        if (reads <= 1) {
          return relation.branches().size() > 1 && relation.branches().size() <= MAX_SPLIT
              ? relation.branches().stream().map(text -> "(" + text + ")").toList()
              : List.of("(" + relation.text() + ")");
        }
        ctes.put(child.bodyCte, q(child.bodyCte) + " as (" + relation.text() + ")");
        return List.of(q(child.bodyCte));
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
          for (String indexColumn : servingIndexes.get(served)) {
            for (int i = 0; i < names.size(); i++) {
              if (!ordered.contains(i + 1) && columnOf(served, names.get(i), indexColumn)) {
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

      private boolean columnOf(Node served, String name, String indexColumn) {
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

      /**
       * The rows of the node, with their children, hold no repeat of (parent key, dimensions, unit
       * keys): the node's primary key is among the columns the relation holds or an equality filter
       * pins, and no unnest multiplies a row.
       */
      private boolean isUnique(Node node, Kids kids) {
        boolean unnested =
            (!kids.arrays().isEmpty() && !isDedupedInRow(node))
                || kids.bodies().stream().anyMatch(this::unnestsParentColumn)
                || node.items.stream().anyMatch(item -> item.key != null && item.isArray())
                || (node.parent != null && unnestsOwnColumn(node));
        if (unnested || kids.bodies().stream().anyMatch(deferred::contains)) {
          return false;
        }
        if (node == root && unit != root) {
          return onlyPathKids(kids) && isRefbackChain(unit);
        }
        Set<String> held = new HashSet<>(pinned(node));
        if (node.parent != null) {
          held.addAll(plainUp(node));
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
      private boolean onlyPathKids(Kids kids) {
        return kids.bodies().stream().allMatch(path::contains);
      }

      /** The columns of the node that its filter fixes to one value. */
      private Set<String> pinned(Node node) {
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
      private List<String> plainUp(Node node) {
        if (!node.link.isRefback()) {
          return node.references().stream().map(Reference::getReferencedColumnName).toList();
        }
        return node.refBack().isRef()
            ? node.references().stream().map(Reference::getColumnName).toList()
            : List.of();
      }

      private boolean isArrayReference(Reference ref, List<Reference> refs) {
        return refs.size() == 1 || !ref.isOverlappingRef();
      }

      /**
       * How the child joins its parent. The child side and the parent side are the same number of
       * expressions, to be equal one by one. An array of keys is unnested on the side that holds
       * it, so every join is on equality.
       */
      private Join join(Node child, String lateral, Function<String, String> parent) {
        Column link = child.link;
        String own = q(child.alias);
        List<String> up = new ArrayList<>();
        List<String> side = new ArrayList<>();
        String upFrom = "";
        String sideFrom = "";
        if (!link.isRefback()) {
          List<Reference> refs = child.references();
          List<String> arrays = new ArrayList<>();
          for (Reference ref : refs) {
            up.add(own + "." + q(ref.getReferencedColumnName()));
            boolean array = link.isRefArray() && isArrayReference(ref, refs);
            if (array) {
              side.add(q(lateral, "e" + arrays.size()));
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
              up.add(q("ul" + child.index, "e" + arrays.size()));
              arrays.add(own + "." + q(ref.getColumnName()));
            } else {
              up.add(own + "." + q(ref.getColumnName()));
            }
          }
          if (!arrays.isEmpty()) {
            upFrom = unnest(arrays, "ul" + child.index);
          }
        }
        return new Join(up, upFrom, side, sideFrom);
      }

      private Join join(Node child, String lateral) {
        return join(child, lateral, column -> q(child.parent.alias, column));
      }

      private String unnest(List<String> arrays, String lateral) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < arrays.size(); i++) {
          names.add("e" + i);
        }
        return CROSS_LATERAL
            + String.join(COLUMN_SEPARATOR, arrays)
            + ") as "
            + q(lateral)
            + "("
            + String.join(COLUMN_SEPARATOR, names)
            + ")";
      }

      /** Whether the row of a node that may have no member holds that none exists. */
      private String absence(Node child, Function<String, String> parent) {
        Join join = join(child, "x" + child.index, parent);
        return "not exists (select 1 from "
            + rows(child)
            + join.upFrom()
            + join.sideFrom()
            + " where "
            + equalities(join.up(), join.side())
            + ")";
      }

      private String equalities(List<String> left, List<String> right) {
        List<String> same = new ArrayList<>();
        for (int i = 0; i < left.size(); i++) {
          same.add(left.get(i) + " = " + right.get(i));
        }
        return String.join(" and ", same);
      }

      /** The root's own table is read only for its dimensions, selection and foreign keys. */
      private boolean canSkipRows(Node node, Kids kids, List<Node> present) {
        if (node != root || present.isEmpty() || !node.measures.isEmpty()) {
          return false;
        }
        boolean ownKeys = node.items.stream().anyMatch(item -> item.key != null);
        boolean refbacks = kids.bodies().stream().allMatch(child -> child.link.isRefback());
        if (ownKeys || !refbacks || !kids.arrays().isEmpty() || !kids.inlines().isEmpty()) {
          return false;
        }
        Node driver = present.get(0);
        List<String> names = referencedNames(driver);
        return kids.bodies().stream().allMatch(child -> names.containsAll(referencedNames(child)))
            && (unit != root || names.containsAll(root.pkColumns));
      }

      private List<String> referencedNames(Node child) {
        return child.references().stream().map(Reference::getReferencedColumnName).toList();
      }

      /**
       * Branches multiply across tables, so the cap counts every select written in the statement.
       */
      private int branchTotal;

      private void checkBranchTotal(String written) {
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

      private Branch branch(Node node, Kids kids, List<Node> absent, Map<Node, String> sources) {
        List<Node> present = new ArrayList<>();
        kids.bodies().stream().filter(child -> !absent.contains(child)).forEach(present::add);
        boolean skip = canSkipRows(node, kids, present);
        Node driver = skip ? present.get(0) : null;
        List<String> from = new ArrayList<>();
        List<String> where = new ArrayList<>();
        Function<String, String> self = column -> q(node.alias, column);
        Map<Node, Join> joins = new HashMap<>();
        Join own = node.parent == null ? null : join(node, "x");
        if (skip) {
          Map<String, String> known = new HashMap<>();
          List<String> referenced = referencedNames(driver);
          for (int i = 0; i < referenced.size(); i++) {
            known.put(referenced.get(i), q(driver.bodyAlias, UP + i));
          }
          self = known::get;
          from.add(sources.get(driver) + " as " + q(driver.bodyAlias));
          if (rootsAreSelected()) {
            where.add(selected(root.pkColumns, self));
          }
        } else {
          from.add(rows(node));
          if (own != null) {
            from.add(own.upFrom());
            if (node.link.isRefback()) {
              own.up().forEach(up -> where.add(up + " is not null"));
            }
          }
        }
        for (Node child : kids.optional()) {
          if (absent.contains(child)) {
            where.add(absence(child, self));
          }
        }
        for (Item item : node.items) {
          if (item.key != null && item.isArray()) {
            from.add(valueUnnest(node, item));
          }
        }
        for (Node child : kids.arrays()) {
          String array = self.apply(child.references().get(0).getColumnName());
          if (path.contains(child)) {
            from.add(unnest(List.of(array), child.alias));
            where.add(q(child.alias, "e0") + " is not null");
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
                    + q(child.bodyAlias)
                    + " on "
                    + equalities(upOf(child, join.up().size()), join.side()));
          }
        }
        for (Node child : kids.inlines()) {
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

      private List<String> upOf(Node child, int size) {
        List<String> up = new ArrayList<>();
        for (int i = 0; i < size; i++) {
          up.add(q(child.bodyAlias, UP + i));
        }
        return up;
      }

      private String selected(List<String> columns, Function<String, String> self) {
        List<String> roots = columns.stream().map(column -> q(SELECTED, column)).toList();
        return "exists (select 1 from "
            + selectedRoots()
            + " where "
            + equalities(roots, columns.stream().map(self).toList())
            + ")";
      }

      private String valueUnnest(Node node, Item item) {
        return nullSafeUnnest(
            q(node.alias, item.column.getName()), q("u" + item.key.alias), UNNEST_VALUE);
      }

      /**
       * An array that is only a dimension: every term once, and one empty term where it has none.
       */
      private String safeUnnest(String array, String lateral) {
        return nullSafeUnnest("array_remove(" + array + ", null)", q(lateral), "e0");
      }

      private String dedupedUnnest(String array, String lateral) {
        return " cross join lateral (select distinct e0 from unnest("
            + nonEmpty("array_remove(" + array + ", null)")
            + ") as u(e0)) as "
            + q(lateral);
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
          List<String> carried = carried();
          for (int i = 0; i < carried.size(); i++) {
            select.add(new Selected(carried.get(i), carryExpr(node, self, i), false));
          }
        }
        for (Node rider : rides) {
          if (isBelow(rider, node)) {
            for (Partial partial : rider.partials()) {
              select.add(
                  new Selected(partial.name(), partialExpr(node, rider, absent, partial), false));
            }
          }
        }
        return select;
      }

      /** The unit's key or measure, read from its own row or from the relation below. */
      private String carryExpr(Node node, Function<String, String> self, int index) {
        int keyCount = unit.pkAliases.size();
        if (node == unit) {
          return index < keyCount
              ? self.apply(unit.pkColumns.get(index))
              : q(node.alias, measureColumn(unit, index - keyCount).getName());
        }
        if (unit.parent == node && unit.access != Access.BODY) {
          return unit.access == Access.ARRAY
              ? q(unit.alias, "e0")
              : self.apply(unit.pkColumns.get(index));
        }
        Node child = childToward(node, unit);
        return q(child.bodyAlias, carried().get(index));
      }

      /**
       * What a rider adds at a node: from its own row, itself, the value of each measure and
       * whether it has one; from the relation below, the sums that relation holds, or none where it
       * is absent.
       */
      private String partialExpr(Node node, Node rider, List<Node> absent, Partial partial) {
        if (node == rider) {
          return leafPartial(node, partial);
        }
        Node child = childToward(node, rider);
        if (!absent.contains(child)) {
          return q(child.bodyAlias, partial.name());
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

      private String leafPartial(Node node, Partial partial) {
        if (partial.role() == PartialRole.MEMBERS) {
          return "1";
        }
        String column = q(node.alias, partial.measure().column.getName());
        return partial.role() == PartialRole.SUM
            ? column
            : "case when " + column + " is null then 0 else 1 end";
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

      private Selected keyColumn(
          Node node, Key key, List<Node> absent, Function<String, String> self) {
        if (key.origin == node) {
          return new Selected(key.alias, ownKey(node, key, self), key.kind == KeyKind.PRESENCE);
        }
        Node child = childToward(node, key.origin);
        boolean missing = absent.contains(child);
        return switch (child.access) {
          case BODY ->
              missing
                  ? absentKey(key)
                  : new Selected(key.alias, q(child.bodyAlias, key.alias), false);
          case ARRAY ->
              missing ? absentKey(key) : new Selected(key.alias, q(child.alias, "e0"), false);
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

      private String typedNull(DataType<?> type) {
        return type == null ? NULL : NULL + "::" + type.getCastTypeName();
      }

      private String ownKey(Node node, Key key, Function<String, String> self) {
        return switch (key.kind) {
          case PRESENCE -> "true";
          case IDENTITY -> self.apply(node.pkColumns.get(key.position));
          case VALUE, BIN -> {
            Item item = key.item;
            String value =
                item.isArray()
                    ? q("u" + key.alias, UNNEST_VALUE)
                    : q(node.alias, item.column.getName());
            if (item.isBin()) {
              yield ph(item.bins.index(field(DSL.sql(value))));
            }
            yield value;
          }
        };
      }
    }

    private org.jooq.Condition labelJoin(Node node) {
      List<org.jooq.Condition> same = new ArrayList<>();
      for (int i = 0; i < node.identity.size(); i++) {
        same.add(
            col(root.measureAlias, node.identity.get(i).alias)
                .eq(col(node.labelTableAlias, node.identityTargets.get(i))));
      }
      return DSL.and(same);
    }

    private List<Field<?>> rootFields() {
      List<Field<?>> fields = new ArrayList<>();
      for (Key key : keys) {
        fields.add(col(root.measureAlias, key.alias).as(key.alias));
      }
      for (Node counter : Stream.concat(Stream.of(root), riders.stream()).toList()) {
        fields.add(col(root.measureAlias, counter.countAlias).as(counter.countAlias));
        for (Measure measure : counter.measures.values()) {
          if (measure.sum) {
            fields.add(col(root.measureAlias, measure.sumAlias).as(measure.sumAlias));
          }
          if (measure.avg) {
            fields.add(col(root.measureAlias, measure.avgAlias).as(measure.avgAlias));
          }
          if (!counter.grant.isExact()) {
            fields.add(col(root.measureAlias, measure.valueCountAlias).as(measure.valueCountAlias));
          }
        }
      }
      for (Node node : nodes) {
        for (Item item : node.items) {
          if (item.kind == Kind.LABEL) {
            fields.add(col(node.labelTableAlias, item.column.getName()).as(item.labelAlias));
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
        order.add(nullsLast(col(root.measureAlias, key.alias), key.descending));
      }
      return order;
    }

    private static OrderField<?> nullsLast(Field<?> field, boolean descending) {
      return descending ? field.desc().nullsLast() : field.asc().nullsLast();
    }

    private Node orderNode(String path) {
      String[] parts = path.split("\\.");
      Node node = root;
      for (int i = 0; i < parts.length - 1; i++) {
        node = childNamed(node, parts[i], path);
      }
      return node;
    }

    private Ordering ordering(String path, Order order) {
      Node node = orderNode(path);
      String leaf = path.substring(path.lastIndexOf('.') + 1);
      return new Ordering(path, node, leaf, order, isCountPath(path) && node != root && node.count);
    }

    private Field<?> orderField(Ordering ordering) {
      Node node = ordering.node();
      if (COUNT_FIELD.equals(ordering.leaf()) && node == root) {
        return col(root.measureAlias, root.countAlias);
      }
      for (Item item : node.items) {
        if (item.column != null && item.column.getName().equals(ordering.leaf())) {
          if (item.key != null) {
            return col(root.measureAlias, item.key.alias);
          }
          if (item.labelAlias != null) {
            return col(node.labelTableAlias, ordering.leaf());
          }
        }
      }
      throw orderError(ordering.path());
    }

    /** Below Count a group of fewer than 10 roots is left out, whatever is selected. */
    private boolean dropsGroups() {
      return !root.grant.isExact();
    }

    private static boolean isShown(long count, CubeGrant grant) {
      return grant.isExact() || count >= SqlQuery.AGGREGATE_COUNT_THRESHOLD;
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
          ranks.add(denseRank().over(DSL.orderBy(order)).as(RANK_PREFIX + position));
        }
        position++;
      }
      List<OrderField<?>> keyOrder = keyOrderFields();
      if (!keyOrder.isEmpty()) {
        ranks.add(rowNumber().over(DSL.orderBy(keyOrder)).as(KEY_RANK));
      }
      return ranks;
    }

    private List<Merged> sortedAndPaged(List<Merged> rows) {
      int size = orderings.size();
      String[] aliases = new String[size];
      boolean[] reversed = new boolean[size];
      for (int i = 0; i < size; i++) {
        Ordering ordering = orderings.get(i);
        if (ordering.separateCount()) {
          aliases[i] = ordering.node().countAlias;
          reversed[i] = ordering.order() == Order.DESC;
        } else {
          aliases[i] = RANK_PREFIX + i;
        }
      }
      List<Ranked> sorted = new ArrayList<>();
      for (Merged row : rows) {
        long[] ranks = new long[size + 1];
        for (int i = 0; i < size; i++) {
          ranks[i] = row.number(aliases[i]);
        }
        ranks[size] = row.number(KEY_RANK);
        sorted.add(new Ranked(row, ranks));
      }
      sorted.sort(
          (a, b) -> {
            for (int i = 0; i < size; i++) {
              int order = Long.compare(a.ranks()[i], b.ranks()[i]);
              if (order != 0) {
                return reversed[i] ? -order : order;
              }
            }
            return Long.compare(a.ranks()[size], b.ranks()[size]);
          });
      int offset = Math.min(getSelect().getOffset(), sorted.size());
      int limit = getSelect().getLimit();
      int end = limit > 0 ? Math.min(sorted.size(), offset + limit) : sorted.size();
      return sorted.subList(offset, end).stream().map(Ranked::row).toList();
    }

    /**
     * The groups of the first statement, with the rows of the other statements at the same keys.
     */
    List<Merged> merge(List<Result<Record>> results) {
      Map<String, Slot> slots = slotsOf(results);
      List<Map<List<Object>, Record>> byKeys = new ArrayList<>();
      for (Result<Record> result : results.subList(1, results.size())) {
        Map<List<Object>, Record> lookup = new HashMap<>();
        result.forEach(record -> lookup.put(keysOf(record), record));
        byKeys.add(lookup);
      }
      List<Merged> rows = new ArrayList<>();
      for (Record record : results.get(0)) {
        Merged row = new Merged(record, slots);
        if (!byKeys.isEmpty()) {
          List<Object> groupKeys = keysOf(record);
          byKeys.forEach(lookup -> row.others.add(lookup.get(groupKeys)));
        }
        rows.add(row);
      }
      return rows;
    }

    private Map<String, Slot> slotsOf(List<Result<Record>> results) {
      Map<String, Slot> slots = new HashMap<>();
      for (int statement = 0; statement < results.size(); statement++) {
        Field<?>[] fields = results.get(statement).fields();
        for (int column = 0; column < fields.length; column++) {
          slots.putIfAbsent(fields[column].getName(), new Slot(statement, column));
        }
      }
      return slots;
    }

    private List<Object> keysOf(Record record) {
      List<Object> values = new ArrayList<>();
      for (Key key : keys) {
        values.add(record.get(key.alias));
      }
      return values;
    }

    List<Map<String, Object>> groups(List<Result<Record>> results) {
      List<Merged> rows = merge(results);
      if (dropsGroups()) {
        rows = rows.stream().filter(row -> isShown(countOf(root, row), root.grant)).toList();
      }
      if (pagesInJava) {
        rows = sortedAndPaged(rows);
      }
      List<Map<String, Object>> groups = new ArrayList<>();
      for (Merged row : rows) {
        groups.add(group(root, row));
      }
      return groups;
    }

    private Node childNamed(Node node, String name, String path) {
      return node.items.stream()
          .filter(item -> item.child != null && item.column.getName().equals(name))
          .map(item -> item.child)
          .findFirst()
          .orElseThrow(() -> orderError(path));
    }

    private MolgenisException orderError(String path) {
      return new MolgenisException(
          "Cube failed: orderby '" + path + "' must name a selected dimension, label or _count");
    }

    private Map<String, Object> group(Node node, Merged row) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Item item : node.items) {
        out.put(item.outName, itemValue(node, item, row));
      }
      return out;
    }

    private Object itemValue(Node node, Item item, Merged row) {
      return switch (item.kind) {
        case COUNT, EXISTS, RANGE, SUM, AVG -> measureValue(node, item, row);
        case VALUE -> row.get(item.key.alias);
        case BIN_DATE, BIN_DATETIME, BIN_NUMBER ->
            item.bins.range(row.root.get(item.key.alias, Integer.class));
        case LABEL -> row.get(item.labelAlias);
        case LINK -> isPresent(item.child, row) ? group(item.child, row) : null;
        case NONE -> throw new IllegalStateException("A cube item is never NONE");
      };
    }

    private long countOf(Node node, Merged row) {
      return row.number(node.countAlias);
    }

    /** The value of a measure as the user's level shows it: null when it is too small to show. */
    private Object measureValue(Node node, Item item, Merged row) {
      long count = countOf(node, row);
      return switch (item.kind) {
        case EXISTS -> isShown(count, node.grant) ? count > 0 : null;
        case RANGE -> isShown(count, node.grant) ? range(count) : null;
        case COUNT -> isShown(count, node.grant) ? count : null;
        case SUM, AVG -> sumOrAverage(node, row, item.kind == Kind.SUM);
        default -> throw new IllegalStateException("Not a measure: " + item.kind);
      };
    }

    private static Map<String, Long> range(long count) {
      long step = SqlQuery.AGGREGATE_RANGE_STEPSIZE;
      long from = count / step * step;
      Map<String, Long> range = new LinkedHashMap<>();
      range.put(CubeBins.FROM, from);
      range.put(CubeBins.TO, from + step - 1);
      return range;
    }

    private Map<String, Object> sumOrAverage(Node node, Merged row, boolean sum) {
      Map<String, Object> values = new LinkedHashMap<>();
      for (Measure measure : node.measures.values()) {
        if (sum ? measure.sum : measure.avg) {
          Object value = row.get(sum ? measure.sumAlias : measure.avgAlias);
          boolean shown = isShown(row.number(measure.valueCountAlias), node.grant);
          values.put(measure.identifier, shown ? value : null);
        }
      }
      return values;
    }

    private boolean isPresent(Node node, Merged row) {
      if (node.presence != null) {
        return Boolean.TRUE.equals(row.get(node.presence.alias));
      }
      return node.identity.isEmpty()
          || node.identity.stream().anyMatch(key -> row.get(key.alias) != null);
    }

    /**
     * Moves the columns a declared index serves to the front, in the order of that index. Postgres
     * before 17 does not reorder GROUP BY keys, so this order lets the index stream.
     */
    private List<String> servingIndex(Node node) {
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

    /** Names the list steps, the cubeIndexes entries that would serve them, and ways out. */
    MolgenisException timeoutError() {
      List<String> steps = new ArrayList<>();
      List<String> missing = new ArrayList<>();
      for (Node node : nodes) {
        if (node.isList()) {
          steps.add(node.parent.table.getTableName() + "." + node.link.getName());
          suggestIndex(node, missing);
        }
      }
      return new MolgenisException(
          "Cube on "
              + tableName
              + " did not finish within "
              + timeoutSeconds
              + " seconds. List steps in the query: "
              + (steps.isEmpty() ? "none" : String.join(", ", steps))
              + "."
              + indexAdvice(missing)
              + " "
              + WAYS_OUT
              + longerLimitAdvice());
    }

    private String indexAdvice(List<String> missing) {
      if (missing.isEmpty()) {
        return " No cubeIndexes entry applies.";
      }
      return " A cubeIndexes entry would serve it: " + String.join("; ", missing) + ".";
    }

    /** A year or an array dimension of the list is no plain column, so no index serves the keys. */
    private boolean hasUnindexableKey(Node node) {
      return keys.stream()
          .filter(key -> key.dimension != null)
          .filter(
              key ->
                  key.origin == node
                      || (key.origin.parent == node && key.origin.access == Access.INLINE))
          .anyMatch(key -> key.owner != node || key.column == null);
    }

    private List<String> entryDimensions(Node node) {
      List<String> dimensions = new ArrayList<>();
      if (cells != null && node == cells.list()) {
        dimensions.add(cells.refName());
      }
      keys.stream()
          .filter(key -> key.owner == node && key.dimension != null)
          .map(key -> key.dimension)
          .filter(name -> !dimensions.contains(name))
          .forEach(dimensions::add);
      return dimensions;
    }

    /** Adds the entry for the node's keys to the missing list, if a schema save accepts it. */
    private void suggestIndex(Node node, List<String> missing) {
      if (!isRefbackByRef(node)) {
        return;
      }
      String lead = node.refBack().getName();
      List<String> dimensions = entryDimensions(node);
      if (dimensions.isEmpty()
          || hasUnindexableKey(node)
          || !savable(node.table, dimensions, lead)) {
        return;
      }
      boolean exists =
          node.table.getCubeIndexEntries().stream()
              .anyMatch(
                  declaredEntry ->
                      declaredEntry.get(declaredEntry.size() - 1).equals(lead)
                          && new HashSet<>(declaredEntry.subList(0, declaredEntry.size() - 1))
                              .equals(new HashSet<>(dimensions)));
      if (!exists) {
        missing.add(
            "table "
                + node.table.getTableName()
                + ": "
                + String.join(",", dimensions)
                + ","
                + lead);
      }
    }

    /** The check a schema save runs on a cubeIndexes entry. */
    private boolean savable(TableMetadata table, List<String> dimensions, String lead) {
      List<String> names = new ArrayList<>(dimensions);
      names.add(lead);
      try {
        table.getCubeIndexDatabaseColumns(names);
        return true;
      } catch (MolgenisException e) {
        logger.trace("cubeIndexes entry {} is not accepted by a schema save", names, e);
        return false;
      }
    }
  }
}
