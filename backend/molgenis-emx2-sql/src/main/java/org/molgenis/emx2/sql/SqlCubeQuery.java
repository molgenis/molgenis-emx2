package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.denseRank;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.rowNumber;
import static org.jooq.impl.DSL.using;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_WORK_MEM_MB;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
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
 * all. The root's relation is then grouped on the dimensions and counted.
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
  public static final int MIN_VISIBLE = 10;
  private static final Logger logger = LoggerFactory.getLogger(SqlCubeQuery.class);
  private static final int MAX_ALIAS_LENGTH = 40;
  private static final int MAX_SPLIT = 4;
  static final int MAX_BRANCHES = 300;
  private static final int DEFAULT_WORK_MEM_MB = 256;
  private static final long NANOS_PER_SECOND = 1_000_000_000L;
  private static final String RANK_PREFIX = "o_";
  private static final String KEY_RANK = "key_rank";
  private static final String QUERY_FAILED = "Cube query failed";
  private static final String QUERY_CANCELED = "57014";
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

  public SqlCubeQuery(SqlSchemaMetadata schema, String tableName) {
    super(tableName + CUBE_SUFFIX);
    this.schema = schema;
    this.tableName = tableName;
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
    } catch (CubeTimeout e) {
      throw timeoutError(plan);
    } catch (MolgenisException e) {
      throw isTimeout(e) ? timeoutError(plan) : e;
    } catch (JsonProcessingException | RuntimeException e) {
      if (isTimeout(e)) {
        logger.warn("Cube on {} was cancelled by the database", tableName, e);
        throw timeoutError(plan);
      }
      throw new SqlMolgenisException(QUERY_FAILED, e);
    }
  }

  /** The database can cancel any statement of the cube, also one that reads the metadata. */
  private MolgenisException timeoutError(Plan plan) {
    if (plan != null) {
      return plan.timeoutError();
    }
    return new MolgenisException(
        "Cube on "
            + tableName
            + " did not finish within "
            + SqlDatabase.MAX_EXECUTION_TIME_IN_SECONDS
            + " seconds while it was planned. Add a filter to the cube, or split it per group: run"
            + " one cube per value of a dimension.");
  }

  /** The time limit of the whole cube ran out between two of its statements. */
  private static final class CubeTimeout extends RuntimeException {
    CubeTimeout() {
      super("Cube time limit reached", null, false, false);
    }
  }

  /**
   * Runs the units one after the other in one read-only transaction, so they all see one snapshot.
   * Inside a caller's transaction it cannot switch, because the switch would stay for the rest of
   * that transaction.
   */
  private List<Result<Record>> fetch(List<ResultQuery<Record>> units) {
    long deadline =
        System.nanoTime() + SqlDatabase.MAX_EXECUTION_TIME_IN_SECONDS * NANOS_PER_SECOND;
    if (((SqlDatabase) schema.getDatabase()).inTx()) {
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
    int megabytes =
        (Integer)
            EnvironmentProperty.getParameter(MOLGENIS_CUBE_WORK_MEM_MB, DEFAULT_WORK_MEM_MB, INT);
    return "SET LOCAL work_mem = '" + megabytes + "MB'";
  }

  private static boolean isTimeout(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sqlException
          && QUERY_CANCELED.equals(sqlException.getSQLState())) {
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

  private static final class Measure {
    final Column column;
    final String flatAlias;
    final String sumAlias;
    final String avgAlias;
    final String valueCountAlias;
    boolean sum;
    boolean avg;

    Measure(Node node, Column column) {
      int position = node.measures.size();
      this.column = column;
      this.flatAlias = alias("v" + node.index + "_" + position, column.getName());
      this.sumAlias = alias("su" + node.index + "_" + position, column.getName());
      this.avgAlias = alias("av" + node.index + "_" + position, column.getName());
      this.valueCountAlias = alias("vc" + node.index + "_" + position, column.getName());
    }
  }

  static final class Item {
    final Kind kind;
    final Column column;
    final Node child;
    final String alias;
    Key key;
    CubeBins bins;
    String labelAlias;

    Item(Kind kind, Column column, Node child, String alias) {
      this.kind = kind;
      this.column = column;
      this.child = child;
      this.alias = alias;
    }

    Item(Kind kind, Column column, Node child) {
      this(kind, column, child, null);
    }

    boolean isBin() {
      return kind.isBin();
    }

    boolean isArray() {
      return column != null && column.getColumnType().isArray();
    }

    boolean needsCount() {
      return kind == Kind.COUNT || kind == Kind.EXISTS || kind == Kind.RANGE;
    }

    String outName() {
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
    final List<Item> items = new ArrayList<>();
    final Map<String, Measure> measures = new LinkedHashMap<>();
    boolean count;
    boolean joined;
    boolean splits;
    boolean arrayDimension;
    Integer level;
    Key presence;
    final List<Key> identity = new ArrayList<>();
    final List<String> identityTargets = new ArrayList<>();
    final List<String> pkAliases = new ArrayList<>();
    final List<String> pkColumns = new ArrayList<>();
    Node pkOwner;

    Node(int index, TableMetadata table, Column link, Node parent, Filter filter, CubeGrant grant) {
      this.index = index;
      this.filter = filter;
      this.grant = grant;
      this.table = table;
      this.link = link;
      this.parent = parent;
      this.alias = parent == null ? alias("r", name()) : alias("n" + index, name());
    }

    String name() {
      return link == null ? table.getTableName() : link.getName();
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

    Access access() {
      if (parent == null) {
        return Access.ROOT;
      }
      if (arrayDimension) {
        return Access.ARRAY;
      }
      return joined ? Access.BODY : Access.INLINE;
    }

    String countAlias() {
      return alias("c" + index, name());
    }

    String measureAlias() {
      return alias("m" + index, name());
    }

    String labelTableAlias() {
      return alias("lb" + index, name());
    }

    String ancestorTermsAlias() {
      return alias("lt" + index, name());
    }

    String bodyAlias() {
      return alias("b" + index, name());
    }

    String bodyCte() {
      return alias("w" + index, name());
    }
  }

  /** A group of the root's statement and the rows of the other statements at the same keys. */
  private static final class Merged {
    final Record root;
    final List<Record> others = new ArrayList<>();

    Merged(Record root) {
      this.root = root;
    }

    Object get(String alias) {
      if (root.field(alias) != null) {
        return root.get(alias);
      }
      for (Record other : others) {
        if (other != null && other.field(alias) != null) {
          return other.get(alias);
        }
      }
      return null;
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
    return node.isList() && node.link.isRefback() && node.link.getRefBackColumn().isRef();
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
    final SqlCubeFilter filters = new SqlCubeFilter(jooq, schema.getDatabase());
    final List<Node> nodes = new ArrayList<>();
    final List<Key> keys = new ArrayList<>();
    final SqlTableMetadata rootTable;
    final Node root;
    final Filter topFilter;
    final List<Node> counted;
    final List<Node> implied;
    final Filter rootFilter;

    Plan(SqlTableMetadata rootTable) {
      this.rootTable = rootTable;
      CubeGrant.Touched touched = touchedTables();
      try {
        CubeGrant rootGrant = rootGrant(rootTable, touched.level(), touched);
        this.topFilter = filters.resolve(rootTable, getFilter(), rootGrant);
        this.root = parse(rootTable, getSelect(), null, null, rootGrant);
      } catch (LevelRefusal e) {
        throw new MolgenisException(e.getMessage() + touched.because());
      }
      assign(root);
      requireExactCountToOrder(touched);
      this.implied = impliedLists();
      this.rootFilter = withoutImplied(topFilter, implied);
      this.counted = nodes.stream().filter(Node::isMeasured).toList();
    }

    /**
     * The lowest level among the tables the query reads, found with every grant at its own level,
     * and the lookups the query closes. The answering pass needs both before it reads any key.
     */
    private CubeGrant.Touched touchedTables() {
      CubeGrant.Touched touched = new CubeGrant.Touched();
      try {
        CubeGrant rootGrant = rootGrant(rootTable, CubeGrant.Level.VIEWER, touched);
        filters.resolve(rootTable, getFilter(), rootGrant);
        parse(rootTable, getSelect(), null, null, rootGrant);
      } catch (LevelRefusal e) {
        throw new MolgenisException(e.getMessage() + touched.because());
      }
      nodes.clear();
      return touched;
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

    private static boolean hasInheritance(TableMetadata table) {
      return table.getInheritedTable() != null || !table.getSubclassTables().isEmpty();
    }

    private org.jooq.Table<Record> memberRows(Node node) {
      if (!node.isFiltered()) {
        return tableWithInheritanceJoin(node.table).as(node.alias);
      }
      return new SqlQuery(schema, tableName)
          .filteredRows((SqlTableMetadata) node.table, node.alias, node.filter, new String[0])
          .asTable(node.alias);
    }

    private CubeGrant rootGrant(
        TableMetadata table, CubeGrant.Level cap, CubeGrant.Touched touched) {
      CubeGrant grant = CubeGrant.root(schema.getDatabase(), table, cap, touched);
      if (grant == null) {
        throw new LevelRefusal(
            "Cannot retrieve cube: requires EXISTS permission for table: " + table.getTableName());
      }
      if (getSearchTerms().length > 0) {
        grant.readsSearch(schema.getDatabase(), table);
      }
      if (getSearchTerms().length > 0 && !grant.isViewer()) {
        throw new LevelRefusal(
            "Cannot search a cube: requires VIEWER permission for table: " + table.getTableName());
      }
      return grant;
    }

    Node parse(
        TableMetadata table, SelectColumn select, Column link, Node parent, CubeGrant grant) {
      Node node =
          new Node(
              nodes.size(),
              table,
              link,
              parent,
              filters.resolve(table, select.getFilter(), grant),
              grant);
      node.level = checkedLevel(link, select.getLevel());
      nodes.add(node);
      for (SelectColumn sub : select.getSubselect()) {
        node.items.add(parseItem(node, sub));
      }
      node.count = node.items.stream().anyMatch(Item::needsCount);
      node.joined =
          parent == null
              || node.isList()
              || CubeGrant.isRowLevelRestricted(schema.getDatabase(), node.table)
              || node.isFiltered()
              || node.hasKind(Kind.VALUE)
              || node.hasBin()
              || node.hasKind(Kind.LINK)
              || !node.measures.isEmpty();
      node.splits =
          node.hasKind(Kind.VALUE)
              || node.hasBin()
              || node.hasKind(Kind.LABEL)
              || node.items.stream().anyMatch(item -> item.child != null && item.child.splits);
      return node;
    }

    /**
     * The level of an ontology link, which needs an ontology table that names each term's parent.
     */
    private Integer checkedLevel(Column link, Integer level) {
      if (level == null) {
        return null;
      }
      boolean ontology =
          link != null
              && (link.getColumnType() == ColumnType.ONTOLOGY
                  || link.getColumnType() == ColumnType.ONTOLOGY_ARRAY);
      if (!ontology) {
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
      return new LevelRefusal(
          "Cube failed: "
              + name
              + " of table "
              + node.table.getTableName()
              + " is not available at your permission level");
    }

    private Item parseItem(Node node, SelectColumn sub) {
      if (EXISTS_FIELD.equals(sub.getColumn())) {
        return new Item(Kind.EXISTS, null, null);
      }
      if (RANGE_FIELD.equals(sub.getColumn())) {
        if (!node.grant.canRange()) {
          throw notOffered(node, RANGE_FIELD);
        }
        return new Item(Kind.RANGE, null, null);
      }
      if (COUNT_FIELD.equals(sub.getColumn())) {
        if (!node.grant.canCount()) {
          throw notOffered(node, COUNT_FIELD);
        }
        return new Item(Kind.COUNT, null, null);
      }
      if (SUM_FIELD.equals(sub.getColumn()) || AVG_FIELD.equals(sub.getColumn())) {
        if (!node.grant.canCount()) {
          throw notOffered(node, sub.getColumn());
        }
        return measureItem(node, sub);
      }
      Column column = node.grant.column(schema.getDatabase(), node.table, sub.getColumn());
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
        case LINK -> linkItem(node, column, sub);
        case VALUE -> new Item(Kind.VALUE, column, null);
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

    private Item linkItem(Node node, Column column, SelectColumn sub) {
      CubeGrant child = node.grant.child(schema.getDatabase(), column);
      if (child == null) {
        throw notOffered(node, column.getName() + " (leading to " + column.getRefTableName() + ")");
      }
      return new Item(
          Kind.LINK, column, parse(column.getRefTable(), sub, column, node, child), sub.getAlias());
    }

    private Item binItem(Kind kind, Column column) {
      Item item = new Item(kind, column, null);
      item.bins = CubeBins.of(column);
      return item;
    }

    private Item measureItem(Node node, SelectColumn sub) {
      boolean isSum = SUM_FIELD.equals(sub.getColumn());
      for (SelectColumn selected : sub.getSubselect()) {
        Column column = node.grant.column(schema.getDatabase(), node.table, selected.getColumn());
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
      return new Item(isSum ? Kind.SUM : Kind.AVG, null, null);
    }

    private Item labelItem(Node node, Column column) {
      if (!node.grant.offersLabel(column)) {
        throw new LevelRefusal(
            notOffered(node, column.getName()).getMessage() + node.grant.whyClosed());
      }
      if (node.parent == null) {
        throw new MolgenisException(
            "Cube failed: column "
                + column.getName()
                + " is a string, and strings are labels: they are only valid on a linked node, never at the root");
      }
      return new Item(Kind.LABEL, column, null);
    }

    private Key newKey(Node origin, KeyKind kind, Item item, int position, String... names) {
      Key key = new Key(alias("k" + keys.size(), names), kind, origin, item, position);
      keys.add(key);
      return key;
    }

    void assign(Node node) {
      node.arrayDimension = isArrayDimension(node);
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
          && node.link.getReferences().size() == 1
          && node.measures.isEmpty()
          && node.items.stream().allMatch(item -> item.kind == Kind.LABEL || item.needsCount())
          && !CubeGrant.isRowLevelRestricted(schema.getDatabase(), node.table);
    }

    private void definePk(Node node) {
      if (node.arrayDimension) {
        node.pkOwner = node;
        Reference ref = node.link.getReferences().get(0);
        node.pkColumns.add(ref.getReferencedColumnName());
        node.identityTargets.add(ref.getReferencedColumnName());
      } else if (node.joined) {
        node.pkOwner = node;
        for (Field<?> pkField : node.table.getPrimaryKeyFields()) {
          node.pkColumns.add(pkField.getName());
          node.identityTargets.add(pkField.getName());
        }
      } else {
        node.pkOwner = node.parent;
        for (Reference ref : node.link.getReferences()) {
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
      for (Node node : counted) {
        Form form = new Form(node);
        units.add(
            node == root
                ? rootUnit(
                    jooq.select(rootFields())
                        .from(form.table(form.groupFirst()).as(root.measureAlias())))
                : form.query(form.groupFirst()));
      }
      return units;
    }

    private ResultQuery<Record> rootUnit(SelectJoinStep<Record> query) {
      for (Node node : nodes) {
        if (node.hasKind(Kind.LABEL)) {
          query =
              query
                  .leftJoin(tableWithInheritanceJoin(node.table).as(node.labelTableAlias()))
                  .on(labelJoin(node));
        }
      }
      return pagesInJava() ? query : limited(query.orderBy(orderFields()));
    }

    private Select<Record> limited(SelectLimitStep<Record> ordered) {
      int limit = getSelect().getLimit();
      int offset = getSelect().getOffset();
      if (limit > 0) {
        return ordered.limit(limit).offset(offset);
      }
      return ordered.offset(offset);
    }

    private org.jooq.Table<Record> rootRows() {
      return rootRows(rootFilter);
    }

    private org.jooq.Table<Record> rootRows(Filter filter) {
      return new SqlQuery(schema, tableName)
          .filteredRows(rootTable, root.alias, filter, getSearchTerms())
          .asTable(root.alias);
    }

    private boolean rootsAreSelected() {
      return rootsAreSelected(rootFilter);
    }

    private boolean rootsAreSelected(Filter filter) {
      return !filter.getSubfilters().isEmpty()
          || getSearchTerms().length > 0
          || rootTable.getInheritedTable() != null
          || CubeGrant.isRowLevelRestricted(schema.getDatabase(), rootTable);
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
     * The statement of one counted node: the cube's cells as group by keys, with the node's keys
     * counted once per cell. The roots are grouped into classes by their own dimension values and
     * the sets of members they hold; the classes fan out over the sets.
     */
    private final class Form {
      final Node unit;
      final Node base;
      final boolean grouped;
      final Set<Node> path = new HashSet<>();
      final List<QueryPart> parts = new ArrayList<>();
      final Map<String, String> ctes = new LinkedHashMap<>();
      final Set<Node> deferred = new HashSet<>();
      final Set<String> literals = new HashSet<>();

      Form(Node unit) {
        this.unit = unit;
        this.grouped = unit == root || isPrivateChain(unit);
        this.base = grouped ? unit : root;
        for (Node step = unit; step != null; step = step.parent) {
          path.add(step);
        }
      }

      /** Every step from the node up to the root is a refback by ref: each row has one parent. */
      private boolean isPrivateChain(Node node) {
        for (Node step = node; step != root; step = step.parent) {
          if (!isRefbackByRef(step)) {
            return false;
          }
        }
        return true;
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

      /** The stages of one group-first statement: what each stage selects and how they join. */
      private final class Stages {
        final List<String> ctes = new ArrayList<>();
        final StringBuilder classFrom = new StringBuilder();
        final Map<String, String> classColumns = new LinkedHashMap<>();
        final StringBuilder fanFrom = new StringBuilder();
        final Map<String, String> fanKeys = new LinkedHashMap<>();
        boolean sets;
      }

      private String classColumn(Stages stages, String alias, String expression) {
        stages.classColumns.putIfAbsent(alias, expression);
        return q("c", alias);
      }

      /**
       * The statement of the root: the roots grouped into classes by their own dimension values and
       * the sets of members they hold, the classes fanned out over those sets, and the roots
       * counted per cell as the sum of the class sizes.
       */
      String groupFirst() {
        Stages stages = new Stages();
        stages.classFrom.append(rows(base));
        for (Node step = base; step != root; step = step.parent) {
          Join up = join(step, "x");
          stages
              .classFrom
              .append(" join ")
              .append(rows(step.parent))
              .append(" on ")
              .append(equalities(up.up(), up.side()));
        }
        segment(base, null, stages);
        for (Node step = base; step != root; step = step.parent) {
          segment(step.parent, step, stages);
        }
        unitInSegment(stages);
        List<Node> leveled =
            nodes.stream().filter(node -> node.level != null && !node.identity.isEmpty()).toList();
        if (!stages.sets && leveled.isEmpty() && grouped) {
          return plainClasses(stages);
        }
        return withSets(stages, leveled);
      }

      /** The key and measure values of a counted node that the root's own rows reach. */
      private void unitInSegment(Stages stages) {
        if (grouped || !isSegmentNode(unit)) {
          return;
        }
        Node holder = unit.access() == Access.INLINE ? unit.parent : unit;
        List<String> names = carried();
        for (int i = 0; i < names.size(); i++) {
          stages.classColumns.put(
              names.get(i), carryExpr(holder, column -> q(holder.alias, column), i));
          stages.fanKeys.put(names.get(i), q("c", names.get(i)));
        }
      }

      private boolean isSegmentNode(Node node) {
        for (Node step = node; step != root; step = step.parent) {
          if (step.isList()) {
            return false;
          }
        }
        return true;
      }

      /** No set: every class is one cell, so the class stage is the group by. */
      private String plainClasses(Stages stages) {
        List<String> select = new ArrayList<>();
        stages.classColumns.forEach(
            (alias, expression) -> select.add(expression + " as " + q(alias)));
        for (Measure measure : base.measures.values()) {
          select.add(q(base.alias, measure.column.getName()) + " as " + q(measure.flatAlias));
        }
        List<String> outer = new ArrayList<>();
        List<String> ordinals = new ArrayList<>();
        for (String alias : stages.classColumns.keySet()) {
          outer.add(q("d", alias) + " as " + q(alias));
          ordinals.add(String.valueOf(outer.size()));
        }
        outer.add("count(*) as " + q(base.countAlias()));
        outer.addAll(measureSelects(base, false));
        String relation =
            "(select "
                + String.join(COLUMN_SEPARATOR, select.isEmpty() ? List.of("1 as one") : select)
                + " from "
                + stages.classFrom
                + ") as "
                + q("d");
        return withCtes(
            "select "
                + String.join(COLUMN_SEPARATOR, outer)
                + " from "
                + relation
                + (ordinals.isEmpty() ? "" : GROUP_BY + String.join(COLUMN_SEPARATOR, ordinals)));
      }

      private String withCtes(String select) {
        return ctes.isEmpty()
            ? select
            : "with " + String.join(COLUMN_SEPARATOR, ctes.values()) + " " + select;
      }

      private String withSets(Stages stages, List<Node> leveled) {
        List<String> partial = new ArrayList<>();
        List<String> partialNames = new ArrayList<>();
        int position = 0;
        for (Measure measure : base.measures.values()) {
          String value = q(base.alias, measure.column.getName());
          partial.add("sum(" + value + ") as " + q("ps" + base.index + "_" + position));
          partial.add("count(" + value + ") as " + q("pc" + base.index + "_" + position));
          partialNames.add("ps" + base.index + "_" + position);
          partialNames.add("pc" + base.index + "_" + position);
          position++;
        }
        List<String> classSelect = new ArrayList<>();
        stages.classColumns.forEach(
            (alias, expression) -> classSelect.add(expression + " as " + q(alias)));
        List<String> ordinals = new ArrayList<>();
        for (int i = 1; i <= classSelect.size(); i++) {
          ordinals.add(String.valueOf(i));
        }
        classSelect.add("count(*) as n");
        classSelect.addAll(partial);
        stages.ctes.add(
            q("cls")
                + " as materialized (select row_number() over () as cid, x.* from (select "
                + String.join(COLUMN_SEPARATOR, classSelect)
                + " from "
                + stages.classFrom
                + (ordinals.isEmpty() ? "" : GROUP_BY + String.join(COLUMN_SEPARATOR, ordinals))
                + ") as x)");
        List<String> carried = new ArrayList<>(List.of("cid", "n"));
        carried.addAll(partialNames);
        List<String> fanSelect = new ArrayList<>();
        if (grouped) {
          for (String name : carried) {
            fanSelect.add(q("c", name) + " as " + q(name));
          }
        } else {
          carried = carried();
          for (String name : carried) {
            fanSelect.add(stages.fanKeys.get(name) + " as " + q(name));
          }
        }
        for (Key key : keys) {
          fanSelect.add(stages.fanKeys.get(key.alias) + " as " + q(key.alias));
        }
        String fan =
            "select distinct "
                + String.join(COLUMN_SEPARATOR, fanSelect)
                + " from "
                + q("cls")
                + " as "
                + q("c")
                + stages.fanFrom
                + (grouped
                    ? ""
                    : " where " + stages.fanKeys.get(unit.pkAliases.get(0)) + " is not null");
        String last = "fan";
        stages.ctes.add(q("fan") + " as materialized (" + fan + ")");
        if (!leveled.isEmpty()) {
          stages.ctes.add(
              q("fan_level")
                  + " as materialized ("
                  + mapLevels(q("fan") + " as " + q("d"), leveled, carried)
                  + ")");
          last = "fan_level";
        }
        List<String> out = new ArrayList<>();
        List<String> groupBy = new ArrayList<>();
        for (Key key : keys) {
          out.add(q("d", key.alias) + " as " + q(key.alias));
          groupBy.add(String.valueOf(out.size()));
        }
        if (grouped) {
          out.add(
              "cast(coalesce(sum(" + q("d", "n") + "), 0) as bigint) as " + q(base.countAlias()));
          out.addAll(measureSelects(base, true));
        } else {
          out.add("count(*) as " + q(unit.countAlias()));
          out.addAll(measureSelects(unit, false));
        }
        stages.ctes.add(
            q("gf")
                + " as materialized (select "
                + String.join(COLUMN_SEPARATOR, out)
                + " from "
                + q(last)
                + " as "
                + q("d")
                + (groupBy.isEmpty() ? "" : GROUP_BY + String.join(COLUMN_SEPARATOR, groupBy))
                + ")");
        List<String> all = new ArrayList<>(ctes.values());
        all.addAll(stages.ctes);
        return "with " + String.join(COLUMN_SEPARATOR, all) + " select * from " + q("gf");
      }

      /** The root's own row, the non-list refs that hold dimensions, and the sets below them. */
      private void segment(Node node, Node skip, Stages stages) {
        for (Key key : keys) {
          if (key.origin == node) {
            segmentKey(node, key, stages);
          }
        }
        for (Item item : node.items) {
          Node child = item.child;
          if (child == null || child == skip || !isRelevant(child)) {
            continue;
          }
          if (child.isList()) {
            list(node, child, stages);
          } else if (child.access() == Access.BODY) {
            Join join = join(child, "x");
            stages
                .classFrom
                .append(" left join ")
                .append(rows(child))
                .append(" on ")
                .append(equalities(join.up(), join.side()));
            segment(child, null, stages);
          } else {
            segment(child, null, stages);
          }
        }
      }

      private void segmentKey(Node node, Key key, Stages stages) {
        Item item = key.item;
        if (item != null && item.isArray()) {
          String raw =
              classColumn(stages, key.alias + "_raw", q(node.alias, item.column.getName()));
          stages.sets = true;
          stages.fanFrom.append(nullSafeUnnest(raw, q("u" + key.alias), UNNEST_VALUE));
          stages.fanKeys.put(key.alias, ownKey(node, key, column -> raw));
          return;
        }
        String expression;
        if (node.access() == Access.INLINE) {
          expression = q(node.parent.alias, node.pkColumns.get(key.position));
        } else if (key.kind == KeyKind.PRESENCE) {
          expression = "(" + q(node.alias, node.pkColumns.get(0)) + " is not null)";
        } else {
          expression = ownKey(node, key, column -> q(node.alias, column));
        }
        stages.classColumns.put(key.alias, expression);
        stages.fanKeys.put(key.alias, q("c", key.alias));
      }

      private void list(Node parent, Node list, Stages stages) {
        stages.sets = true;
        if (list.access() == Access.ARRAY) {
          String array =
              classColumn(
                  stages,
                  "ra" + list.index,
                  q(parent.alias, list.link.getReferences().get(0).getColumnName()));
          stages.fanFrom.append(safeUnnest(array, list.alias));
          for (Key key : keys) {
            if (key.origin == list) {
              stages.fanKeys.put(key.alias, q(list.alias, "e0"));
            }
          }
          if (unit == list) {
            stages.fanKeys.put(unit.pkAliases.get(0), q(list.alias, "e0"));
          }
        } else if (parent == base && list.link.isRefback()) {
          signature(list, stages);
        } else {
          keyed(parent, list, stages);
        }
      }

      /** A list of members that point at the root: the root holds the set of their tuples. */
      private void signature(Node list, Stages stages) {
        Node parent = list.parent;
        List<Key> below = keys.stream().filter(key -> isBelow(key.origin, list)).toList();
        String mem = q("mm" + list.index);
        String tup = q("tp" + list.index);
        String sig = q("sg" + list.index);
        List<String> tupleNames = new ArrayList<>(below.stream().map(key -> key.alias).toList());
        if (isBelow(unit, list)) {
          tupleNames.addAll(carried());
        }
        List<String> names = tupleNames.stream().map(SqlCubeQuery::q).toList();
        String textKey =
            "concat_ws(chr(1)"
                + names.stream()
                    .map(name -> ", coalesce(b." + name + "::text, chr(2))")
                    .collect(Collectors.joining())
                + ")";
        Relation relation = relation(list);
        Join join = join(list, "x");
        int width = join.up().size();
        List<String> up = new ArrayList<>();
        for (int i = 0; i < width; i++) {
          up.add(q(UP + i));
        }
        stages.ctes.add(
            mem
                + " as materialized (select b.*, "
                + textKey
                + " as tk from ("
                + relation.text()
                + ") as b)");
        stages.ctes.add(
            tup
                + " as materialized (select row_number() over (order by x.tk) as tid, x.* from"
                + " (select distinct tk"
                + names.stream().map(name -> ", " + name).collect(Collectors.joining())
                + " from "
                + mem
                + ") as x)");
        stages.ctes.add(
            sig
                + " as materialized (select "
                + String.join(COLUMN_SEPARATOR, up.stream().map(name -> "m." + name).toList())
                + ", array_agg(distinct t.tid order by t.tid) as tids from "
                + mem
                + " as m join "
                + tup
                + " as t on t.tk = m.tk group by "
                + String.join(
                    COLUMN_SEPARATOR,
                    IntStream.rangeClosed(1, width).mapToObj(String::valueOf).toList())
                + ")");
        String set = "t" + list.index;
        List<Reference> refs = list.link.getRefBackColumn().getReferences();
        List<String> same = new ArrayList<>();
        for (int i = 0; i < width; i++) {
          same.add(
              q("s" + list.index, UP + i)
                  + " = "
                  + q(parent.alias, refs.get(i).getReferencedColumnName()));
        }
        boolean isImplied = implied.contains(list);
        stages
            .classFrom
            .append(isImplied ? " join " : " left join ")
            .append(sig)
            .append(" as ")
            .append(q("s" + list.index))
            .append(" on ")
            .append(String.join(" and ", same));
        stages.classColumns.put(set, q("s" + list.index, "tids"));
        String member = q("u" + list.index);
        String dictionaryName = "d" + list.index;
        String dictionary = q(dictionaryName);
        stages
            .fanFrom
            .append(isImplied ? " cross join lateral unnest(" : " left join lateral unnest(")
            .append(q("c", set))
            .append(") as ")
            .append(member)
            .append("(tid)")
            .append(isImplied ? "" : " on true")
            .append(" left join ")
            .append(tup)
            .append(" as ")
            .append(dictionary)
            .append(" on ")
            .append(dictionary)
            .append(".tid = ")
            .append(member)
            .append(".tid");
        for (Key key : below) {
          String value = q(dictionaryName, key.alias);
          stages.fanKeys.put(
              key.alias, key.kind == KeyKind.PRESENCE ? "coalesce(" + value + ", false)" : value);
        }
        if (isBelow(unit, list)) {
          carried().forEach(name -> stages.fanKeys.put(name, q(dictionaryName, name)));
        }
      }

      /**
       * A list whose key sits on a row of the class: the class holds the key, the fan looks it up.
       */
      private void keyed(Node parent, Node list, Stages stages) {
        Join join =
            join(
                list,
                "x" + list.index,
                column ->
                    classColumn(stages, "pk" + list.index + "_" + column, q(parent.alias, column)));
        Relation relation = relation(list);
        String body = q(list.bodyAlias());
        String lateral = q("m" + list.index);
        List<Key> below = keys.stream().filter(key -> isBelow(key.origin, list)).toList();
        List<String> select = new ArrayList<>();
        for (Key key : below) {
          select.add(body + "." + q(key.alias) + " as " + q(key.alias));
        }
        if (isBelow(unit, list)) {
          for (String name : carried()) {
            select.add(body + "." + q(name) + " as " + q(name));
            stages.fanKeys.put(name, lateral + "." + q(name));
          }
        }
        if (select.isEmpty()) {
          select.add("1 as one");
        }
        stages
            .fanFrom
            .append(
                implied.contains(list)
                    ? " cross join lateral (select "
                    : " left join lateral (select ")
            .append(String.join(COLUMN_SEPARATOR, select))
            .append(" from (")
            .append(relation.text())
            .append(") as ")
            .append(body)
            .append(join.sideFrom())
            .append(" where ")
            .append(equalities(upOf(list, join.up().size()), join.side()))
            .append(") as ")
            .append(lateral)
            .append(implied.contains(list) ? "" : " on true");
        for (Key key : below) {
          String value = lateral + "." + q(key.alias);
          stages.fanKeys.put(
              key.alias, key.kind == KeyKind.PRESENCE ? "coalesce(" + value + ", false)" : value);
        }
      }

      private List<String> measureSelects(Node owner, boolean partial) {
        List<String> select = new ArrayList<>();
        int position = 0;
        for (Measure measure : owner.measures.values()) {
          String value = q("d", measure.flatAlias);
          String sum = q("d", "ps" + owner.index + "_" + position);
          String have = q("d", "pc" + owner.index + "_" + position);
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
          position++;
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
      private String mapLevels(String relation, List<Node> leveled, List<String> carried) {
        List<String> select = new ArrayList<>();
        StringBuilder joins = new StringBuilder();
        for (Key key : keys) {
          Node node = key.origin;
          if (key.kind == KeyKind.IDENTITY && leveled.contains(node)) {
            String terms = q(node.ancestorTermsAlias());
            ctes.computeIfAbsent(
                node.ancestorTermsAlias(),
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
        for (String name : carried) {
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
            DSL.table(name(node.table.getSchemaName(), node.table.getTableName())),
            name(node.identityTargets.get(0)),
            name(PARENT));
      }

      /** The selected roots, computed once per statement. */
      String selectedRoots() {
        ctes.computeIfAbsent(
            SELECTED,
            name ->
                q(SELECTED)
                    + " as materialized ("
                    + ph(selectedRootsQuery(jooq, rootRows()))
                    + ")");
        return q(SELECTED);
      }

      /** The rows of a node, with the node's filter, as a FROM item. */
      String rows(Node node) {
        if (node == root && rootsAreSelected()) {
          return selectedRoots() + " as " + q(node.alias);
        }
        if (!node.isFiltered() && !hasInheritance(node.table)) {
          return q(node.table.getSchemaName(), node.table.getTableName()) + " as " + q(node.alias);
        }
        return "(" + ph(jooq.select(asterisk()).from(memberRows(node))) + ") as " + q(node.alias);
      }

      boolean isForced(Node node) {
        return path.contains(node) || implied.contains(node) || !canBeAbsent(node);
      }

      /** A required, unfiltered ref that the user sees in full always has a row. */
      boolean canBeAbsent(Node node) {
        if (node.access() == Access.ARRAY) {
          return true;
        }
        boolean always =
            node.link.isRef()
                && isDeclaredAbove(node)
                && !node.isFiltered()
                && !CubeGrant.isRowLevelRestricted(schema.getDatabase(), node.table);
        return !always;
      }

      boolean isRelevant(Node node) {
        return node.splits || path.contains(node) || implied.contains(node);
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
          switch (child.access()) {
            case BODY -> bodies.add(child);
            case ARRAY -> arrays.add(child);
            default -> inlines.add(child);
          }
          if (child.access() == Access.BODY && !isForced(child)) {
            optional.add(child);
          }
        }
        return new Kids(bodies, arrays, inlines, optional);
      }

      /**
       * The relation of a node: distinct rows of the key to its parent, dimensions, and unit keys.
       */
      String body(Node node) {
        return relation(node).text();
      }

      /** The relation as text, and as its branches when a parent may join each branch itself. */
      private record Relation(String text, List<String> branches) {}

      private Relation relation(Node node) {
        Kids kids = kids(node);
        int combos = 1 << kids.optional().size();
        Map<Node, Source> sources = new HashMap<>();
        for (Node child : kids.bodies()) {
          sources.put(child, source(child, combos, !kids.optional().contains(child)));
        }
        List<String> branches = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<Set<String>> literalSets = new ArrayList<>();
        for (int mask = 0; mask < combos; mask++) {
          List<Node> absent = new ArrayList<>();
          for (int i = 0; i < kids.optional().size(); i++) {
            if ((mask & (1 << i)) == 0) {
              absent.add(kids.optional().get(i));
            }
          }
          for (Map<Node, String> chosen : choices(kids, absent, sources)) {
            names.clear();
            literals.clear();
            String written = branch(node, kids, absent, chosen, names);
            checkBranchTotal(written);
            branches.add(written);
            literalSets.add(new HashSet<>(literals));
          }
        }
        String all = String.join(" union all ", branches);
        if (isUnique(node, kids)) {
          return new Relation(all, branches);
        }
        if (isArrayStep(node)) {
          deferred.add(node);
          return new Relation(all, branches);
        }
        return new Relation(grouped(branches, names, literalSets), List.of());
      }

      /**
       * Each branch groups on its own, so that the branches run in parallel; the union groups
       * again.
       */
      private String grouped(
          List<String> branches, List<String> names, List<Set<String>> literalSets) {
        if (branches.size() == 1) {
          return branches.get(0) + GROUP_BY + groupOrder(names, literalSets.get(0));
        }
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < branches.size(); i++) {
          parts.add("(" + branches.get(i) + GROUP_BY + groupOrder(names, literalSets.get(i)) + ")");
        }
        return "select * from ("
            + String.join(" union all ", parts)
            + ") as t"
            + GROUP_BY
            + groupOrder(names, Set.of());
      }

      /** Each way to read the present children: one branch of each, in turn. */
      private List<Map<Node, String>> choices(
          Kids kids, List<Node> absent, Map<Node, Source> sources) {
        List<Map<Node, String>> result = new ArrayList<>();
        result.add(new HashMap<>());
        for (Node child : kids.bodies()) {
          if (absent.contains(child)) {
            continue;
          }
          List<String> items = sources.get(child).items();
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
        if (node.parent == null) {
          return false;
        }
        Join join = join(node, "x");
        return !join.upFrom().isEmpty() || !join.sideFrom().isEmpty();
      }

      /**
       * The relation of a child as a FROM item: inline, or a CTE where several branches read it.
       */
      private Source source(Node child, int combos, boolean forced) {
        Relation relation = relation(child);
        int reads = forced ? combos : combos / 2;
        if (reads <= 1) {
          List<String> items =
              relation.branches().size() > 1 && relation.branches().size() <= MAX_SPLIT
                  ? relation.branches().stream().map(text -> "(" + text + ")").toList()
                  : List.of("(" + relation.text() + ")");
          return new Source(items);
        }
        ctes.put(child.bodyCte(), q(child.bodyCte()) + " as (" + relation.text() + ")");
        return new Source(List.of(q(child.bodyCte())));
      }

      private record Source(List<String> items) {}

      private String groupOrder(List<String> names, Set<String> skip) {
        List<Integer> ordered = new ArrayList<>();
        for (Node served : nodes) {
          for (String indexColumn : servingIndex(served)) {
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
        return ordered.isEmpty()
            ? "1"
            : String.join(COLUMN_SEPARATOR, ordered.stream().map(String::valueOf).toList());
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
            !kids.arrays().isEmpty()
                || kids.bodies().stream().anyMatch(child -> !join(child, "x").sideFrom().isEmpty())
                || node.items.stream().anyMatch(item -> item.key != null && item.isArray())
                || (node.parent != null && !join(node, "x").upFrom().isEmpty());
        if (unnested || kids.bodies().stream().anyMatch(deferred::contains)) {
          return false;
        }
        Set<String> held = new HashSet<>(pinned(node));
        if (node.parent != null) {
          held.addAll(plainUp(node));
        }
        if (node == unit || unit.parent == node && unit.access() == Access.INLINE) {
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

      /** The columns of the node that its filter fixes to one value. */
      private Set<String> pinned(Node node) {
        Set<String> columns = new HashSet<>();
        if (!node.isFiltered() || node.filter.getOperator() == Operator.OR) {
          return columns;
        }
        for (Filter sub : node.filter.getSubfilters()) {
          Column column = node.table.getColumnByNameIncludingSubclasses(sub.getColumn());
          boolean one =
              sub.getSubfilters().isEmpty()
                  && sub.getValues() != null
                  && sub.getValues().length == 1
                  && (sub.getOperator() == Operator.EQUALS
                      || sub.getOperator() == Operator.MATCH_ANY);
          if (column == null || !one) {
            continue;
          }
          if (column.isRef() && column.getReferences().size() == 1) {
            columns.add(column.getReferences().get(0).getColumnName());
          } else if (!column.isReference() && !column.getColumnType().isArray()) {
            columns.add(column.getName());
          }
        }
        return columns;
      }

      /** The columns of the node that its key to the parent holds as they are. */
      private List<String> plainUp(Node node) {
        Column link = node.link;
        if (link.isRef() || link.isRefArray()) {
          return link.getReferences().stream().map(Reference::getReferencedColumnName).toList();
        }
        Column back = link.getRefBackColumn();
        return back.isRef()
            ? back.getReferences().stream().map(Reference::getColumnName).toList()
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
        if (link.isRef() || link.isRefArray()) {
          List<Reference> refs = link.getReferences();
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
          Column back = link.getRefBackColumn();
          List<Reference> refs = back.getReferences();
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

      /**
       * Branches multiply across tables, so the cap counts every select written in the statement.
       */
      private int branchTotal;

      private void checkBranchTotal(String written) {
        branchTotal += written.split(" union all ", -1).length;
        if (branchTotal > MAX_BRANCHES) {
          throw new MolgenisException(
              "A cube can write at most "
                  + MAX_BRANCHES
                  + " union branches for the optional refs and lists it reads, found "
                  + branchTotal
                  + ". Select fewer optional refs or lists.");
        }
      }

      private String branch(
          Node node, Kids kids, List<Node> absent, Map<Node, String> sources, List<String> names) {
        List<Node> present = new ArrayList<>();
        kids.bodies().stream().filter(child -> !absent.contains(child)).forEach(present::add);
        List<String> from = new ArrayList<>();
        List<String> where = new ArrayList<>();
        Function<String, String> self = column -> q(node.alias, column);
        Map<Node, Join> joins = new HashMap<>();
        from.add(rows(node));
        if (node.parent != null) {
          Join own = join(node, "x");
          from.add(own.upFrom());
          if (node.link.isRefback()) {
            own.up().forEach(up -> where.add(up + " is not null"));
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
          String array = self.apply(child.link.getReferences().get(0).getColumnName());
          if (path.contains(child)) {
            from.add(unnest(List.of(array), child.alias));
            where.add(q(child.alias, "e0") + " is not null");
          } else {
            from.add(safeUnnest(array, child.alias));
          }
        }
        for (Node child : present) {
          Join join = join(child, "ul" + child.index, self);
          from.add(join.sideFrom());
          joins.put(child, join);
        }
        for (Node child : present) {
          Join join = joins.get(child);
          from.add(
              " join "
                  + sources.get(child)
                  + " as "
                  + q(child.bodyAlias())
                  + " on "
                  + equalities(upOf(child, join.up().size()), join.side()));
        }
        for (Node child : kids.inlines()) {
          if (path.contains(child)) {
            where.add(self.apply(child.pkColumns.get(0)) + " is not null");
          }
        }
        List<String> select = columns(node, absent, self, names);
        return "select "
            + String.join(COLUMN_SEPARATOR, select)
            + " from "
            + String.join("", from)
            + (where.isEmpty() ? "" : " where " + String.join(" and ", where));
      }

      private List<String> upOf(Node child, int size) {
        List<String> up = new ArrayList<>();
        for (int i = 0; i < size; i++) {
          up.add(q(child.bodyAlias(), UP + i));
        }
        return up;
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

      private String nullSafeUnnest(String given, String lateral, String column) {
        String array = given;
        return CROSS_LATERAL
            + "case when cardinality("
            + array
            + ") > 0 then "
            + array
            + " else array_append("
            + array
            + ", null) end) as "
            + lateral
            + "("
            + column
            + ")";
      }

      /**
       * The select list of one branch: the parent key, every key below, the unit keys, measures.
       */
      private List<String> columns(
          Node node, List<Node> absent, Function<String, String> self, List<String> names) {
        List<String> select = new ArrayList<>();
        if (node.parent != null) {
          Join own = join(node, "x");
          for (int i = 0; i < own.up().size(); i++) {
            add(select, names, UP + i, own.up().get(i));
          }
        }
        for (Key key : keys) {
          if (isBelow(key.origin, node)) {
            add(select, names, key.alias, keyExpr(node, key, absent, self));
          }
        }
        if (isBelow(unit, node)) {
          List<String> carried = carried();
          for (int i = 0; i < carried.size(); i++) {
            add(select, names, carried.get(i), carryExpr(node, self, i));
          }
        }
        return select;
      }

      private void add(List<String> select, List<String> names, String name, String expr) {
        select.add(expr + " as " + q(name));
        names.add(name);
        if (NULL.equals(expr)
            || expr.startsWith(NULL + "::")
            || "true".equals(expr)
            || "false".equals(expr)) {
          literals.add(name);
        }
      }

      /** The unit's key or measure, read from its own row or from the relation below. */
      private String carryExpr(Node node, Function<String, String> self, int index) {
        int keyCount = unit.pkAliases.size();
        if (node == unit) {
          return index < keyCount
              ? self.apply(unit.pkColumns.get(index))
              : q(node.alias, measureColumn(unit, index - keyCount).getName());
        }
        if (unit.parent == node && unit.access() != Access.BODY) {
          return unit.access() == Access.ARRAY
              ? q(unit.alias, "e0")
              : self.apply(unit.pkColumns.get(index));
        }
        Node child = childToward(node, unit);
        return q(child.bodyAlias(), carried().get(index));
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

      private String keyExpr(Node node, Key key, List<Node> absent, Function<String, String> self) {
        if (key.origin == node) {
          return ownKey(node, key, self);
        }
        Node child = childToward(node, key.origin);
        boolean missing = absent.contains(child);
        return switch (child.access()) {
          case BODY -> missing ? absentValue(key) : q(child.bodyAlias(), key.alias);
          case ARRAY -> missing ? absentValue(key) : q(child.alias, "e0");
          case INLINE -> self.apply(child.pkColumns.get(key.position));
          case ROOT -> throw new IllegalStateException("The root is no child");
        };
      }

      private String absentValue(Key key) {
        if (key.kind == KeyKind.PRESENCE) {
          return "false";
        }
        DataType<?> type = keyType(key);
        return type == null ? NULL : NULL + "::" + type.getCastTypeName();
      }

      /** A union of branches needs the same type in each branch, also where the key is absent. */
      private DataType<?> keyType(Key key) {
        return switch (key.kind) {
          case PRESENCE -> null;
          case BIN -> SQLDataType.INTEGER;
          case IDENTITY ->
              key.origin.table.getPrimaryKeyFields().stream()
                  .filter(
                      field -> field.getName().equals(key.origin.identityTargets.get(key.position)))
                  .map(Field::getDataType)
                  .findFirst()
                  .orElse(null);
          case VALUE -> {
            DataType<?> type = key.item.column.getJooqField().getDataType();
            yield key.item.isArray() ? type.getArrayComponentDataType() : type;
          }
        };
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
            col(root.measureAlias(), node.identity.get(i).alias)
                .eq(col(node.labelTableAlias(), node.identityTargets.get(i))));
      }
      return DSL.and(same);
    }

    private List<Field<?>> rootFields() {
      List<Field<?>> fields = new ArrayList<>();
      for (Key key : keys) {
        fields.add(col(root.measureAlias(), key.alias).as(key.alias));
      }
      for (Node counter : List.of(root)) {
        fields.add(col(root.measureAlias(), counter.countAlias()).as(counter.countAlias()));
        for (Measure measure : counter.measures.values()) {
          if (measure.sum) {
            fields.add(col(root.measureAlias(), measure.sumAlias).as(measure.sumAlias));
          }
          if (measure.avg) {
            fields.add(col(root.measureAlias(), measure.avgAlias).as(measure.avgAlias));
          }
          if (!counter.grant.isExact()) {
            fields.add(
                col(root.measureAlias(), measure.valueCountAlias).as(measure.valueCountAlias));
          }
        }
      }
      for (Node node : nodes) {
        for (Item item : node.items) {
          if (item.kind == Kind.LABEL) {
            fields.add(col(node.labelTableAlias(), item.column.getName()).as(item.labelAlias));
          }
        }
      }
      if (pagesInJava()) {
        fields.addAll(rankFields());
      }
      return fields;
    }

    private List<OrderField<?>> orderFields() {
      List<OrderField<?>> order = new ArrayList<>();
      for (Map.Entry<String, Order> entry : getOrderBy().entrySet()) {
        Field<?> field = orderField(entry.getKey());
        order.add(
            entry.getValue() == Order.DESC ? field.desc().nullsLast() : field.asc().nullsLast());
      }
      order.addAll(keyOrderFields());
      return order;
    }

    private List<OrderField<?>> keyOrderFields() {
      List<OrderField<?>> order = new ArrayList<>();
      for (Key key : keys) {
        Field<?> field = col(root.measureAlias(), key.alias);
        order.add(key.descending ? field.desc().nullsLast() : field.asc().nullsLast());
      }
      return order;
    }

    private Node orderNode(String path) {
      String[] parts = path.split("\\.");
      Node node = root;
      for (int i = 0; i < parts.length - 1; i++) {
        node = childNamed(node, parts[i], path);
      }
      return node;
    }

    private Field<?> orderField(String path) {
      Node node = orderNode(path);
      String leaf = path.substring(path.lastIndexOf('.') + 1);
      if (COUNT_FIELD.equals(leaf) && (node.count || node == root)) {
        return col(root.measureAlias(), root.countAlias());
      }
      for (Item item : node.items) {
        if (item.column != null && item.column.getName().equals(leaf)) {
          if (item.key != null) {
            return col(root.measureAlias(), item.key.alias);
          }
          if (item.labelAlias != null) {
            return col(node.labelTableAlias(), leaf);
          }
        }
      }
      throw orderError(path);
    }

    /** True for the count of a counted node other than the root, whether it rides or not. */
    private boolean isSeparateCount(String path) {
      Node node = orderNode(path);
      String leaf = path.substring(path.lastIndexOf('.') + 1);
      return COUNT_FIELD.equals(leaf) && node != root && node.count;
    }

    /**
     * A group is left out in Java, after its counts are known, so limit and offset must count the
     * groups that stay.
     */
    boolean pagesInJava() {
      return ordersBySeparateCount() || dropsGroups();
    }

    /** Below Count a group of fewer than 10 roots is left out, whatever is selected. */
    private boolean dropsGroups() {
      return !root.grant.isExact();
    }

    private boolean isVisible(Merged row) {
      return countOf(root, row) >= MIN_VISIBLE;
    }

    private static boolean isShown(long count, CubeGrant grant) {
      return grant.isExact() || count >= MIN_VISIBLE;
    }

    boolean ordersBySeparateCount() {
      return getOrderBy().keySet().stream().anyMatch(this::isSeparateCount);
    }

    /**
     * The groups of an order that names a separate count can only be ordered after the merge. The
     * root's statement ranks every other entry, so no string is compared in Java.
     */
    private List<Field<?>> rankFields() {
      List<Field<?>> ranks = new ArrayList<>();
      int position = 0;
      for (Map.Entry<String, Order> entry : getOrderBy().entrySet()) {
        if (!isSeparateCount(entry.getKey())) {
          Field<?> field = orderField(entry.getKey());
          OrderField<?> order =
              entry.getValue() == Order.DESC ? field.desc().nullsLast() : field.asc().nullsLast();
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
      Comparator<Merged> comparator = (a, b) -> 0;
      int position = 0;
      for (Map.Entry<String, Order> entry : getOrderBy().entrySet()) {
        comparator = comparator.thenComparing(entryComparator(entry, position));
        position++;
      }
      List<Merged> sorted = new ArrayList<>(rows);
      sorted.sort(comparator.thenComparingLong(row -> row.number(KEY_RANK)));
      int offset = Math.min(getSelect().getOffset(), sorted.size());
      int limit = getSelect().getLimit();
      int end = limit > 0 ? Math.min(sorted.size(), offset + limit) : sorted.size();
      return sorted.subList(offset, end);
    }

    private Comparator<Merged> entryComparator(Map.Entry<String, Order> entry, int position) {
      if (!isSeparateCount(entry.getKey())) {
        String rank = RANK_PREFIX + position;
        return Comparator.comparingLong(row -> row.number(rank));
      }
      String count = orderNode(entry.getKey()).countAlias();
      Comparator<Merged> byCount = Comparator.comparingLong(row -> row.number(count));
      return entry.getValue() == Order.DESC ? byCount.reversed() : byCount;
    }

    /**
     * The groups of the first statement, with the rows of the other statements at the same keys.
     */
    List<Merged> merge(List<Result<Record>> results) {
      List<Map<List<Object>, Record>> byKeys = new ArrayList<>();
      for (Result<Record> result : results.subList(1, results.size())) {
        Map<List<Object>, Record> lookup = new HashMap<>();
        result.forEach(record -> lookup.put(keysOf(record), record));
        byKeys.add(lookup);
      }
      List<Merged> rows = new ArrayList<>();
      for (Record record : results.get(0)) {
        Merged row = new Merged(record);
        List<Object> groupKeys = keysOf(record);
        byKeys.forEach(lookup -> row.others.add(lookup.get(groupKeys)));
        rows.add(row);
      }
      return rows;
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
        rows = rows.stream().filter(this::isVisible).toList();
      }
      if (pagesInJava()) {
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
        out.put(item.outName(), itemValue(node, item, row));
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
      return row.number(node.countAlias());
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
      long from = count / MIN_VISIBLE * MIN_VISIBLE;
      Map<String, Long> range = new LinkedHashMap<>();
      range.put("from", from);
      range.put("to", from + MIN_VISIBLE - 1);
      return range;
    }

    private Map<String, Object> sumOrAverage(Node node, Merged row, boolean sum) {
      Map<String, Object> values = new LinkedHashMap<>();
      for (Measure measure : node.measures.values()) {
        if (sum ? measure.sum : measure.avg) {
          Object value = row.get(sum ? measure.sumAlias : measure.avgAlias);
          boolean shown =
              node.grant.isExact() || row.number(measure.valueCountAlias) >= MIN_VISIBLE;
          values.put(measure.column.getIdentifier(), shown ? value : null);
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
      List<String> declared = new ArrayList<>();
      for (Node node : nodes) {
        if (node.isList()) {
          steps.add(node.parent.table.getTableName() + "." + node.link.getName());
          suggestIndex(node, missing, declared);
        }
      }
      return new MolgenisException(
          "Cube on "
              + tableName
              + " did not finish within "
              + SqlDatabase.MAX_EXECUTION_TIME_IN_SECONDS
              + " seconds. List steps in the query: "
              + (steps.isEmpty() ? "none" : String.join(", ", steps))
              + "."
              + indexAdvice(missing, declared)
              + " Add a filter to the cube, or split it per group: run one cube per value of a"
              + " dimension.");
    }

    private String indexAdvice(List<String> missing, List<String> declared) {
      StringBuilder advice = new StringBuilder();
      if (!missing.isEmpty()) {
        advice
            .append(" A cubeIndexes entry would serve it: ")
            .append(String.join("; ", missing))
            .append(".");
      }
      if (!declared.isEmpty()) {
        advice
            .append(" Already declared, and not enough for this cube: ")
            .append(String.join("; ", declared))
            .append(".");
      }
      return advice.isEmpty() ? " No cubeIndexes entry applies." : advice.toString();
    }

    /** A year or an array dimension of the list is no plain column, so no index serves the keys. */
    private boolean hasUnindexableKey(Node node) {
      return keys.stream()
          .filter(key -> key.dimension != null)
          .filter(
              key ->
                  key.origin == node
                      || (key.origin.parent == node && !key.origin.joined && !key.origin.isList()))
          .anyMatch(key -> key.owner != node || key.column == null);
    }

    private List<String> entryDimensions(Node node) {
      List<String> dimensions = new ArrayList<>();
      keys.stream()
          .filter(key -> key.owner == node && key.dimension != null)
          .map(key -> key.dimension)
          .filter(name -> !dimensions.contains(name))
          .forEach(dimensions::add);
      return dimensions;
    }

    /** Adds the entry for the node's keys to the declared or the missing list, if one can exist. */
    private void suggestIndex(Node node, List<String> missing, List<String> declared) {
      if (!isRefbackByRef(node)) {
        return;
      }
      String lead = node.link.getRefBackColumn().getName();
      List<String> dimensions = entryDimensions(node);
      boolean stored =
          dimensions.stream()
              .map(node.table::getColumn)
              .allMatch(column -> column != null && !column.isRefback());
      if (dimensions.isEmpty() || !stored || hasUnindexableKey(node)) {
        return;
      }
      String entry =
          "table " + node.table.getTableName() + ": " + String.join(",", dimensions) + "," + lead;
      boolean exists =
          node.table.getCubeIndexEntries().stream()
              .anyMatch(
                  declaredEntry ->
                      declaredEntry.get(declaredEntry.size() - 1).equals(lead)
                          && new HashSet<>(declaredEntry.subList(0, declaredEntry.size() - 1))
                              .equals(new HashSet<>(dimensions)));
      (exists ? declared : missing).add(entry);
    }
  }
}
