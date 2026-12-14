package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.Constants.MOLGENIS_CUBE_WORK_MEM_MB;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.sql.SQLException;
import java.util.*;
import java.util.function.UnaryOperator;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.Record;
import org.jooq.Record1;
import org.jooq.Result;
import org.jooq.Select;
import org.jooq.SelectConditionStep;
import org.jooq.SelectFieldOrAsterisk;
import org.jooq.SelectGroupByStep;
import org.jooq.SelectHavingStep;
import org.jooq.SelectJoinStep;
import org.jooq.SelectLimitStep;
import org.jooq.WithStep;
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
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
 */
public class SqlCubeQuery extends QueryBean {
  public static final String CUBE_SUFFIX = "_cube";
  public static final String COUNT_FIELD = "_count";
  public static final String SUM_FIELD = "_sum";
  public static final String AVG_FIELD = "_avg";
  private static final Logger logger = LoggerFactory.getLogger(SqlCubeQuery.class);
  private static final int MAX_ALIAS_LENGTH = 40;
  private static final int DEFAULT_WORK_MEM_MB = 256;
  private static final long NANOS_PER_SECOND = 1_000_000_000L;
  private static final String RANK_PREFIX = "o_";
  private static final String KEY_RANK = "key_rank";
  private static final String FLAT = "flat";
  private static final String QUERY_FAILED = "Cube query failed";
  private static final String QUERY_CANCELED = "57014";
  private static final String UNNEST_VALUE = "v";
  private static final String SETS = "sets";
  private static final String SETS_SOURCE = "set_source";
  private static final String COVERED = "covered";
  private static final String DIM_PREFIX = "dim_";
  private static final String DIM_ROW = "dim_row";
  private static final String SELECTED = "selected_roots";
  private static final String UNCOVERED = "uncovered";
  private static final String CELLS = "cells";
  private static final String DISTINCT_MEMBERS = "distinct_members";
  private static final String REF_ROWS = "ref_rows";
  private static final String CELL_COUNT = "cell_count";
  private static final String SET_PREFIX = "s_";
  private static final String MEMBER_KEYS = "member_keys";
  private static final String MEMBER_KEY = "f";
  private static final String ARRAY_KEY = "array_key";
  private static final String PARENT = "parent";
  private static final String ANCESTOR = "anc";
  private static final String ANCESTOR_SOURCE = "a";
  private static final String ANCESTOR_ROWS = "t_rows";
  private static final String TERM = "name";

  /**
   * COUNT, SUM and AVG are never returned by {@link #kindOf(Column)}; they mark the {@code _count},
   * {@code _sum} and {@code _avg} selections.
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
    AVG
  }

  /** The way a cube is computed, in the order the planner prefers them. */
  enum Shape {
    PER_VARIABLE,
    SOLO,
    WEIGHTED,
    BRANCH,
    DIRECT,
    GENERIC
  }

  private final SqlSchemaMetadata schema;
  private final String tableName;
  private boolean generic;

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

  /** Forces the generic shape, which every other shape must agree with. */
  SqlCubeQuery generic() {
    this.generic = true;
    return this;
  }

  Shape shape() {
    return new Plan(tableMetadata()).shape();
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
    Plan plan = new Plan(tableMetadata());
    try {
      List<Select<Record>> units = plan.units();
      if (logger.isDebugEnabled()) {
        units.forEach(unit -> logger.debug(unit.getSQL(ParamType.INLINED)));
      }
      List<Map<String, Object>> groups = plan.groups(fetch(units, plan.sortOffWanted()));
      return MolgenisObjectMapper.PUBLIC
          .getWriter()
          .writeValueAsString(Map.of(getSelect().getColumn(), groups));
    } catch (MolgenisException e) {
      throw e;
    } catch (CubeTimeout e) {
      throw plan.timeoutError();
    } catch (JsonProcessingException | RuntimeException e) {
      if (isTimeout(e)) {
        logger.warn("Cube on {} was cancelled by the database", tableName, e);
        throw plan.timeoutError();
      }
      throw new SqlMolgenisException(QUERY_FAILED, e);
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
   * Inside a caller's transaction it cannot switch, because the switch would stay for the rest of
   * that transaction.
   */
  private List<Result<Record>> fetch(List<Select<Record>> units, boolean sortOff) {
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
              if (sortOff) {
                ctx.execute("SET LOCAL enable_sort = off");
              }
              return fetchAll(ctx, units, deadline);
            });
  }

  private static List<Result<Record>> fetchAll(
      DSLContext ctx, List<Select<Record>> units, long deadline) {
    List<Result<Record>> results = new ArrayList<>();
    for (Select<Record> unit : units) {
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

  private static final class Key {
    final String alias;
    final Field<?> expr;
    final boolean descending;
    Node owner;
    Node origin;
    boolean presence;
    boolean constant;
    String column;
    String dimension;

    Key(String alias, Field<?> expr, boolean descending, Node origin, boolean presence) {
      this.alias = alias;
      this.expr = expr;
      this.descending = descending;
      this.origin = origin;
      this.presence = presence;
    }

    /** Marks the key as a plain database column of the owner's table, a possible index column. */
    Key from(Node owner, String column, String dimension) {
      this.owner = owner;
      this.column = column;
      this.dimension = dimension;
      return this;
    }
  }

  private record GroupColumn(Node owner, String column, Field<?> field) {}

  /**
   * A list of members, their ref to a table, and the list below it that holds that table's sets.
   */
  private record PerVariable(
      Node list, Node ref, Node variables, List<Node> dims, List<KeyColumn> columns) {}

  /** One column of the ref's key, as the member holds it and as the variable's array holds it. */
  private record KeyColumn(String member, String variable, String referenced, boolean array) {}

  private static final class Measure {
    final Column column;
    final String flatAlias;
    final String sumAlias;
    final String avgAlias;
    boolean sum;
    boolean avg;

    Measure(Node node, Column column) {
      int position = node.measures.size();
      this.column = column;
      this.flatAlias = alias("v" + node.index + "_" + position, column.getName());
      this.sumAlias = alias("su" + node.index + "_" + position, column.getName());
      this.avgAlias = alias("av" + node.index + "_" + position, column.getName());
    }
  }

  private static final class Item {
    final Kind kind;
    final Column column;
    final Node child;
    final String alias;
    Key key;
    CubeBins bins;
    String unnestAlias;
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
      return kind == Kind.BIN_DATE || kind == Kind.BIN_DATETIME || kind == Kind.BIN_NUMBER;
    }

    String outName() {
      return switch (kind) {
        case COUNT -> COUNT_FIELD;
        case SUM -> SUM_FIELD;
        case AVG -> AVG_FIELD;
        default -> alias == null ? column.getIdentifier() : alias;
      };
    }
  }

  private static final class Node {
    final int index;
    final String alias;
    final TableMetadata table;
    final Column link;
    final Node parent;
    final Filter filter;
    final List<Item> items = new ArrayList<>();
    final Map<String, Measure> measures = new LinkedHashMap<>();
    boolean count;
    boolean joined;
    boolean splits;
    boolean arrayDimension;
    Integer level;
    Reference arrayBack;
    Key presence;
    final List<Key> identity = new ArrayList<>();
    final List<String> identityTargets = new ArrayList<>();
    final List<Field<?>> pk = new ArrayList<>();
    final List<String> pkAliases = new ArrayList<>();
    final List<String> pkColumns = new ArrayList<>();
    Node pkOwner;

    Node(int index, TableMetadata table, Column link, Node parent, Filter filter) {
      this.index = index;
      this.filter = filter;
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

    String countAlias() {
      return alias("c" + index, name());
    }

    String measureAlias() {
      return alias("m" + index, name());
    }

    String labelTableAlias() {
      return alias("lb" + index, name());
    }

    String ancestorAlias() {
      return alias("lv" + index, name());
    }

    String ancestorTermsAlias() {
      return alias("lt" + index, name());
    }

    String branchAlias() {
      return alias("b" + index, name());
    }

    String partAlias() {
      return alias("q" + index, name());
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

  private final class Plan {
    final DSLContext jooq = schema.getJooq();
    final SqlCubeFilter filters = new SqlCubeFilter(jooq, schema.getDatabase());
    final List<Node> nodes = new ArrayList<>();
    final List<Key> keys = new ArrayList<>();
    final SqlTableMetadata rootTable;
    final Node root;
    final Node solo;
    final PerVariable perVariable;
    final List<Node> counted;
    final List<Node> merged;
    final List<Node> implied;
    final Filter topFilter;
    final Filter rootFilter;
    int unnests;

    Plan(SqlTableMetadata rootTable) {
      this.rootTable = rootTable;
      this.topFilter = resolved(rootTable, getFilter());
      this.root = parse(rootTable, getSelect(), null, null);
      this.perVariable = generic ? null : perVariable();
      this.solo = perVariable == null && !generic ? soloBranch() : null;
      this.implied = perVariable == null && !generic ? impliedLists() : List.of();
      this.rootFilter = withoutImplied(topFilter, implied);
      assign(root);
      this.counted = nodes.stream().filter(Node::isMeasured).toList();
      this.merged = mergedNodes();
      if (solo != null && solo.presence != null) {
        solo.presence.constant = true;
      }
    }

    Shape shape() {
      if (perVariable != null) {
        return Shape.PER_VARIABLE;
      }
      if (solo != null) {
        return Shape.SOLO;
      }
      if (nodes.stream().anyMatch(node -> weighted(branchOf(node)))) {
        return Shape.WEIGHTED;
      }
      if (nodes.stream().anyMatch(node -> branchOf(node) != null)) {
        return Shape.BRANCH;
      }
      return countsDirectly(root) ? Shape.DIRECT : Shape.GENERIC;
    }

    /**
     * The one list that carries every dimension when the root has none of its own: that list can be
     * grouped on its own table, and the roots without a member counted apart.
     */
    private Node soloBranch() {
      boolean onlyLinksAndCounts =
          root.items.stream().allMatch(item -> item.kind == Kind.COUNT || item.kind == Kind.LINK);
      List<Item> links = root.items.stream().filter(item -> item.kind == Kind.LINK).toList();
      if (!onlyLinksAndCounts || links.size() != 1) {
        return null;
      }
      Node list = links.get(0).child;
      if (!isRefbackByRef(list) || !list.splits || rootKeyReferences(list).isEmpty()) {
        return null;
      }
      return list;
    }

    private boolean isRefbackByRef(Node node) {
      return node.isList() && node.link.isRefback() && node.link.getRefBackColumn().isRef();
    }

    /** The references of the list's foreign key, in the order of the root's primary key. */
    private List<Reference> rootKeyReferences(Node list) {
      List<Reference> refs = new ArrayList<>();
      for (Field<?> pkField : rootTable.getPrimaryKeyFields()) {
        Optional<Reference> ref =
            list.link.getRefBackColumn().getReferences().stream()
                .filter(candidate -> candidate.getReferencedColumnName().equals(pkField.getName()))
                .findFirst();
        if (ref.isEmpty()) {
          return List.of();
        }
        refs.add(ref.get());
      }
      return refs;
    }

    /**
     * Nodes counted in the pass of the root: their count is the number of flat rows with a key, so
     * no pass of their own is needed.
     */
    private List<Node> mergedNodes() {
      return counted.stream()
          .filter(node -> node != root && node.measures.isEmpty() && countsDirectly(node))
          .toList();
    }

    private Filter resolved(TableMetadata table, Filter filter) {
      return generic ? filter : filters.resolve(table, filter);
    }

    Node parse(TableMetadata table, SelectColumn select, Column link, Node parent) {
      checkViewable(table);
      Node node = new Node(nodes.size(), table, link, parent, resolved(table, select.getFilter()));
      node.level = checkedLevel(link, select.getLevel());
      nodes.add(node);
      for (SelectColumn sub : select.getSubselect()) {
        node.items.add(parseItem(node, sub));
      }
      node.count = node.hasKind(Kind.COUNT);
      node.joined =
          parent == null
              || node.isList()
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

    private org.jooq.Table<Record> memberRows(Node node) {
      if (!node.isFiltered()) {
        return tableWithInheritanceJoin(node.table).as(node.alias);
      }
      return new SqlQuery(schema, tableName)
          .filteredRows((SqlTableMetadata) node.table, node.alias, node.filter, new String[0])
          .asTable(node.alias);
    }

    private void checkViewable(TableMetadata table) {
      Schema own = schema.getDatabase().getSchema(table.getSchemaName());
      if (own == null || !PermissionEvaluator.canView(own, table)) {
        throw new MolgenisException(
            "Cannot retrieve cube: requires VIEWER permission for table: " + table.getTableName());
      }
    }

    private Item parseItem(Node node, SelectColumn sub) {
      if (COUNT_FIELD.equals(sub.getColumn())) {
        return new Item(Kind.COUNT, null, null);
      }
      if (SUM_FIELD.equals(sub.getColumn()) || AVG_FIELD.equals(sub.getColumn())) {
        return measureItem(node, sub);
      }
      Column column = node.table.getColumnByNameIncludingSubclasses(sub.getColumn());
      if (column == null) {
        throw new MolgenisException(
            "Cube failed: column "
                + sub.getColumn()
                + " unknown in table "
                + node.table.getTableName());
      }
      if (kindOf(column) != Kind.LINK) {
        checkedLevel(null, sub.getLevel());
      }
      return switch (kindOf(column)) {
        case LINK ->
            new Item(
                Kind.LINK, column, parse(column.getRefTable(), sub, column, node), sub.getAlias());
        case VALUE -> new Item(Kind.VALUE, column, null);
        case BIN_DATE, BIN_DATETIME, BIN_NUMBER -> binItem(kindOf(column), column);
        case LABEL -> labelItem(node, column);
        case NONE, COUNT, SUM, AVG ->
            throw new MolgenisException(
                "Cube failed: column "
                    + column.getName()
                    + " of type "
                    + column.getColumnType()
                    + " cannot be a dimension");
      };
    }

    private Item binItem(Kind kind, Column column) {
      Item item = new Item(kind, column, null);
      item.bins = CubeBins.of(column);
      return item;
    }

    private Item measureItem(Node node, SelectColumn sub) {
      boolean isSum = SUM_FIELD.equals(sub.getColumn());
      for (SelectColumn selected : sub.getSubselect()) {
        Column column = node.table.getColumnByNameIncludingSubclasses(selected.getColumn());
        if (column == null || !column.getColumnType().isNumericType()) {
          throw new MolgenisException(
              "Cube failed: "
                  + sub.getColumn()
                  + " needs a numeric column of table "
                  + node.table.getTableName()
                  + ", found: "
                  + selected.getColumn());
        }
        Measure measure =
            node.measures.computeIfAbsent(column.getName(), name -> new Measure(node, column));
        measure.sum |= isSum;
        measure.avg |= !isSum;
      }
      return new Item(isSum ? Kind.SUM : Kind.AVG, null, null);
    }

    private Item labelItem(Node node, Column column) {
      if (node.parent == null) {
        throw new MolgenisException(
            "Cube failed: column "
                + column.getName()
                + " is a string, and strings are labels: they are only valid on a linked node, never at the root");
      }
      return new Item(Kind.LABEL, column, null);
    }

    Key newKey(Node origin, Field<?> expr, boolean descending, String... names) {
      return newKey(origin, expr, descending, false, names);
    }

    Key newKey(Node origin, Field<?> expr, boolean descending, boolean presence, String... names) {
      Key key = new Key(alias("k" + keys.size(), names), expr, descending, origin, presence);
      keys.add(key);
      return key;
    }

    void assign(Node node) {
      node.arrayDimension = isArrayDimension(node);
      node.arrayBack = arrayBackReference(node);
      if (node.arrayDimension || node.arrayBack != null) {
        unnests++;
      }
      definePk(node);
      if (node.parent != null && node.splits) {
        if (node.hasKind(Kind.LABEL)) {
          for (int i = 0; i < node.pk.size(); i++) {
            Key key =
                newKey(
                    node, identityExpr(node, i), false, node.name(), node.identityTargets.get(i));
            node.identity.add(
                node.level == null
                    ? key.from(node.pkOwner, node.pkColumns.get(i), node.link.getName())
                    : key);
          }
        } else {
          node.presence =
              newKey(node, field(node.pk.get(0).isNotNull()), true, true, node.name(), "present");
        }
      }
      for (Item item : node.items) {
        if (item.kind == Kind.VALUE || item.isBin()) {
          item.key =
              newKey(
                  node,
                  valueExpr(node, item),
                  false,
                  node.link == null ? "" : node.name(),
                  item.column.getName());
          if (item.kind == Kind.VALUE && item.unnestAlias == null) {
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

    /** The term, or its ancestor at the node's level when the term is below that depth. */
    private Field<?> identityExpr(Node node, int position) {
      if (node.level == null) {
        return node.pk.get(position);
      }
      return field(
          "coalesce({0}, {1})",
          Object.class, col(node.ancestorAlias(), ANCESTOR), node.pk.get(position));
    }

    private Field<?> valueExpr(Node node, Item item) {
      Column column = item.column;
      Field<?> value = field(name(node.alias, column.getName()));
      if (column.getColumnType().isArray()) {
        item.unnestAlias = alias("u" + unnests, column.getName());
        unnests++;
        value = field(name(item.unnestAlias, UNNEST_VALUE));
      }
      if (item.isBin()) {
        return item.bins.index(value);
      }
      return value;
    }

    private void definePk(Node node) {
      if (node == root && solo != null) {
        node.pkOwner = solo;
        for (Reference ref : rootKeyReferences(solo)) {
          node.pk.add(field(name(solo.alias, ref.getColumnName())));
          node.pkColumns.add(ref.getColumnName());
          node.identityTargets.add(ref.getReferencedColumnName());
        }
      } else if (node.arrayDimension) {
        node.pkOwner = node;
        Reference ref = node.link.getReferences().get(0);
        node.pk.add(field(name(node.alias, UNNEST_VALUE)));
        node.pkColumns.add(ref.getReferencedColumnName());
        node.identityTargets.add(ref.getReferencedColumnName());
      } else if (node.joined) {
        node.pkOwner = node;
        for (Field<?> pkField : node.table.getPrimaryKeyFields()) {
          node.pk.add(field(name(node.alias, pkField.getName())));
          node.pkColumns.add(pkField.getName());
          node.identityTargets.add(pkField.getName());
        }
      } else {
        node.pkOwner = node.parent;
        for (Reference ref : node.link.getReferences()) {
          node.pk.add(field(name(node.parent.alias, ref.getColumnName())));
          node.pkColumns.add(ref.getColumnName());
          node.identityTargets.add(ref.getReferencedColumnName());
        }
      }
      if (node.pk.isEmpty()) {
        throw new MolgenisException(
            "Cube failed: table " + node.table.getTableName() + " has no primary key");
      }
      for (int i = 0; i < node.pk.size(); i++) {
        node.pkAliases.add(alias("p" + node.index + "_" + i, node.identityTargets.get(i)));
      }
    }

    /** The root's pass first, then one statement per node that is counted in a pass of its own. */
    List<Select<Record>> units() {
      List<Select<Record>> units = new ArrayList<>();
      units.add(rootUnit());
      for (Node node : separateNodes()) {
        units.add(nodeUnit(node));
      }
      return units;
    }

    private List<Node> separateNodes() {
      return counted.stream().filter(node -> node != root && !merged.contains(node)).toList();
    }

    private WithStep withCtes() {
      if (perVariable != null) {
        return jooq.with(perVariableCtes());
      }
      List<CommonTableExpression<?>> ctes = new ArrayList<>(ancestorCtes());
      if (selectsRootsOnce()) {
        ctes.add(selectedRootsCte());
      }
      ctes.add(flatCte());
      return jooq.with(ctes);
    }

    /**
     * The top filter's roots are computed once when the members of one list are tested against
     * them.
     */
    private boolean selectsRootsOnce() {
      return (perVariable != null || solo != null) && rootsAreSelected();
    }

    private CommonTableExpression<Record> selectedRootsCte() {
      return name(SELECTED).asMaterialized(jooq.select(asterisk()).from(rootRows()));
    }

    private Select<Record> rootUnit() {
      SelectJoinStep<Record> query =
          withCtes()
              .select(rootFields())
              .from(perVariable == null ? measure(root, merged) : perVariableMeasure());
      for (Node node : nodes) {
        if (node.hasKind(Kind.LABEL)) {
          query =
              query
                  .leftJoin(tableWithInheritanceJoin(node.table).as(node.labelTableAlias()))
                  .on(labelJoin(node));
        }
      }
      return ordersBySeparateCount() ? query : limited(query.orderBy(orderFields()));
    }

    private Select<Record> nodeUnit(Node node) {
      return withCtes().select(nodeFields(node)).from(measure(node, List.of()));
    }

    private CommonTableExpression<Record> flatCte() {
      return name(FLAT).asNotMaterialized(flatSelect());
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
      return new SqlQuery(schema, tableName)
          .filteredRows(rootTable, root.alias, rootFilter, getSearchTerms())
          .asTable(root.alias);
    }

    private Select<Record> flatSelect() {
      List<SelectFieldOrAsterisk> fields = new ArrayList<>();
      for (Key key : keys) {
        Node branch = branchOf(key.origin);
        fields.add(
            (branch == null ? key.expr : col(branch.branchAlias(), key.alias)).as(key.alias));
      }
      for (Node node : counted) {
        Node branch = branchOf(node);
        int pkColumns = weighted(branch) ? 1 : node.pk.size();
        for (int i = 0; i < pkColumns; i++) {
          String pkAlias = node.pkAliases.get(i);
          fields.add(
              (branch == null ? node.pk.get(i) : col(branch.branchAlias(), pkAlias)).as(pkAlias));
        }
        for (Measure measure : node.measures.values()) {
          fields.add(
              (branch == null
                      ? field(name(node.alias, measure.column.getName()))
                      : col(branch.branchAlias(), measure.flatAlias))
                  .as(measure.flatAlias));
        }
      }
      if (solo != null) {
        return soloMembers(fields);
      }
      return joins(root, jooq.select(fields).from(rootRows()), false);
    }

    /** The members of the list on their own table, limited to the roots that are selected. */
    private Select<Record> soloMembers(List<SelectFieldOrAsterisk> fields) {
      SelectJoinStep<Record> from =
          itemJoins(solo, jooq.select(fields).from(memberRows(solo)), true);
      List<Condition> where = new ArrayList<>(memberKeysPresent(solo));
      if (rootsAreSelected()) {
        where.add(memberKeysIn(solo));
      }
      return from.where(where);
    }

    private List<Condition> memberKeysPresent(Node list) {
      return list.link.getRefBackColumn().getReferences().stream()
          .map(ref -> field(name(list.alias, ref.getColumnName())).isNotNull())
          .toList();
    }

    /**
     * True when the list's member belongs to a selected root. Over the roots computed once, the
     * {@code is true} keeps Postgres from turning the test into a join, which would build the
     * selection again for every lookup.
     */
    private Condition memberKeysIn(Node list) {
      Field<?>[] memberKeys =
          rootKeyReferences(list).stream()
              .map(ref -> field(name(list.alias, ref.getColumnName())))
              .toArray(Field[]::new);
      if (selectsRootsOnce()) {
        Field<?>[] selectedKeys =
            rootKeyReferences(list).stream()
                .map(ref -> field(name(SELECTED, ref.getReferencedColumnName())))
                .toArray(Field[]::new);
        return condition(
            "({0}) is true",
            row(memberKeys).in(jooq.select(selectedKeys).from(table(name(SELECTED)))));
      }
      Field<?>[] rootKeys =
          rootTable.getPrimaryKeyFields().stream()
              .map(pkField -> field(name(root.alias, pkField.getName())))
              .toArray(Field[]::new);
      return row(memberKeys).in(jooq.select(rootKeys).from(rootRows()));
    }

    /** Hash grouping beats sorting when selected roots shrink the members of the one list. */
    boolean sortOffWanted() {
      return solo != null && rootsAreSelected();
    }

    private boolean rootsAreSelected() {
      Schema own = schema.getDatabase().getSchema(rootTable.getSchemaName());
      return !rootFilter.getSubfilters().isEmpty()
          || getSearchTerms().length > 0
          || rootTable.getInheritedTable() != null
          || PermissionEvaluator.isRowLevelRestricted(own, rootTable);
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

    private static boolean isTopFilterOf(Filter top, Node list) {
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

    private static boolean sameFilters(Collection<Filter> left, Collection<Filter> right) {
      if (left.size() != right.size()) {
        return false;
      }
      Iterator<Filter> other = right.iterator();
      return left.stream().allMatch(filter -> sameFilter(filter, other.next()));
    }

    private static boolean sameFilter(Filter left, Filter right) {
      return Objects.equals(left.getColumn(), right.getColumn())
          && left.getOperator() == right.getOperator()
          && Arrays.deepEquals(left.getValues(), right.getValues())
          && sameFilters(left.getSubfilters(), right.getSubfilters());
    }

    /**
     * The highest list on the path from the root to the node, when it can be reduced on its own
     * table to the distinct values the cube needs before it meets the root.
     */
    private Node branchOf(Node node) {
      if (generic || solo != null || node == null) {
        return null;
      }
      Node top = null;
      for (Node step = node; step != null; step = step.parent) {
        if (step.isList()) {
          top = step;
        }
      }
      return top != null && isRefbackByRef(top) ? top : null;
    }

    private SelectJoinStep<Record> joins(
        Node node, SelectJoinStep<Record> from, boolean insideBranch) {
      if (node.parent != null && node.joined) {
        Node branch = insideBranch ? null : branchOf(node);
        if (branch == null) {
          return itemJoins(node, withAncestors(node, joinMembers(node, from)), insideBranch);
        }
        if (implied.contains(node)) {
          return from.join(reducedBranch(node)).on(branchJoin(node));
        }
        return from.leftJoin(reducedBranch(node)).on(branchJoin(node));
      }
      return itemJoins(node, withAncestors(node, from), insideBranch);
    }

    /**
     * Looks up the ancestor of each term at the node's level, so a key reads the ancestor and keeps
     * the term itself when no ancestor is found. One lookup row per term keeps the planner's row
     * estimate, where a join on the recursive terms made it hash-group by sorting.
     */
    private SelectJoinStep<Record> withAncestors(Node node, SelectJoinStep<Record> from) {
      if (node.level == null || !node.hasKind(Kind.LABEL)) {
        return from;
      }
      return from.leftJoin(
              lateral(
                      jooq.select(col(ANCESTOR_SOURCE, ANCESTOR).as(ANCESTOR))
                          .from(table(name(node.ancestorTermsAlias())).as(ANCESTOR_SOURCE))
                          .where(col(ANCESTOR_SOURCE, TERM).eq(node.pk.get(0)))
                          .limit(1))
                  .as(node.ancestorAlias()))
          .on(trueCondition());
    }

    private List<CommonTableExpression<?>> ancestorCtes() {
      return nodes.stream()
          .filter(node -> node.level != null && node.hasKind(Kind.LABEL))
          .<CommonTableExpression<?>>map(
              node ->
                  name(node.ancestorTermsAlias())
                      .as(jooq.select(asterisk()).from(ancestorRows(node))))
          .toList();
    }

    /**
     * The terms of an ontology with the ancestor each has at the node's depth, top terms being 1.
     * Terms above that depth are their own ancestor.
     */
    private org.jooq.Table<Record> ancestorRows(Node node) {
      return table(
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
              table(name(node.table.getSchemaName(), node.table.getTableName())),
              name(node.identityTargets.get(0)),
              name(PARENT))
          .as(ANCESTOR_ROWS);
    }

    /**
     * Joins the rows of a list or a term table to its parent. An array of keys is unnested so the
     * join is on equality, which Postgres hashes, where {@code = ANY(array)} is a nested loop.
     */
    private SelectJoinStep<Record> joinMembers(Node node, SelectJoinStep<Record> from) {
      if (node.arrayDimension) {
        return from.leftJoin(
                table("lateral unnest({0})", field(name(node.parent.alias, node.link.getName())))
                    .as(node.alias, UNNEST_VALUE))
            .on(field(name(node.alias, UNNEST_VALUE)).isNotNull());
      }
      if (node.arrayBack == null) {
        return from.leftJoin(memberRows(node))
            .on(
                SqlQuery.refJoinCondition(
                    node.link, node.parent.alias, node.alias, UnaryOperator.identity()));
      }
      return from.leftJoin(unnestedMembers(node)).on(unnestedMembersJoin(node));
    }

    private org.jooq.Table<Record> unnestedMembers(Node node) {
      Field<Object> key =
          field(
              "unnest({0})", Object.class, field(name(node.alias, node.arrayBack.getColumnName())));
      return jooq.select(asterisk(), key.as(ARRAY_KEY)).from(memberRows(node)).asTable(node.alias);
    }

    private Condition unnestedMembersJoin(Node node) {
      List<Condition> same = new ArrayList<>();
      for (Reference ref : node.link.getRefBackColumn().getReferences()) {
        Field<Object> parentKey = field(name(node.parent.alias, ref.getReferencedColumnName()));
        boolean array = ref.getColumnName().equals(node.arrayBack.getColumnName());
        String memberColumn = array ? ARRAY_KEY : ref.getColumnName();
        same.add(parentKey.eq(field(name(node.alias, memberColumn))));
      }
      return and(same);
    }

    /**
     * The one reference of a refback over a ref_array that holds the array of keys, when the join
     * can unnest it: a ref_array holding two arrays pairs its elements and cannot.
     */
    private Reference arrayBackReference(Node node) {
      if (generic || perVariable != null || node.parent == null || !isRefbackOverArray(node)) {
        return null;
      }
      List<Reference> arrays =
          node.link.getRefBackColumn().getReferences().stream()
              .filter(ref -> !ref.isOverlappingRef())
              .toList();
      return arrays.size() == 1 ? arrays.get(0) : null;
    }

    private boolean isRefbackOverArray(Node node) {
      return node.isList()
          && node.link.isRefback()
          && node.link.getRefBackColumn().isRefArray()
          && node.table.getInheritedTable() == null
          && node.table.getSubclassTables().isEmpty();
    }

    /**
     * A ref_array or ontology_array that is only a dimension: the stored term is the group key, so
     * the array is unnested and the term table is read for labels after the grouping.
     */
    private boolean isArrayDimension(Node node) {
      if (generic || perVariable != null || node.parent == null || node.isFiltered()) {
        return false;
      }
      Schema own = schema.getDatabase().getSchema(node.table.getSchemaName());
      return node.link.isRefArray()
          && node.link.getReferences().size() == 1
          && node.measures.isEmpty()
          && node.items.stream()
              .allMatch(item -> item.kind == Kind.LABEL || item.kind == Kind.COUNT)
          && !PermissionEvaluator.isRowLevelRestricted(own, node.table);
    }

    private SelectJoinStep<Record> itemJoins(
        Node node, SelectJoinStep<Record> from, boolean insideBranch) {
      SelectJoinStep<Record> result = from;
      for (Item item : node.items) {
        if (item.unnestAlias != null) {
          result =
              result
                  .leftJoin(
                      table("lateral unnest({0})", field(name(node.alias, item.column.getName())))
                          .as(item.unnestAlias, UNNEST_VALUE))
                  .on(trueCondition());
        }
        if (item.child != null) {
          result = joins(item.child, result, insideBranch);
        }
      }
      return result;
    }

    /**
     * True when the select list of a branch holds the whole primary key of every list at its
     * leaves, and no join repeats a row: a distinct then removes at most the repeats of members
     * without a member below them, which the later grouping removes as well.
     */
    private boolean hasUniqueRows(Node top) {
      return rowsAreKeyed(top);
    }

    private boolean rowsAreKeyed(Node node) {
      for (Item item : node.items) {
        Node child = item.child;
        boolean keyed =
            item.unnestAlias == null
                && (child == null
                    || (!child.arrayDimension && child.arrayBack == null && rowsAreKeyed(child)));
        if (!keyed) {
          return false;
        }
      }
      return !node.isList() || counted.contains(node) || hasListBelow(node);
    }

    private static boolean hasListBelow(Node node) {
      return node.items.stream()
          .map(item -> item.child)
          .filter(Objects::nonNull)
          .anyMatch(child -> child.isList() || hasListBelow(child));
    }

    /**
     * The branch of a list: its members and everything below, reduced to the distinct values the
     * cube reads, with the foreign key to the parent.
     */
    private org.jooq.Table<Record> reducedBranch(Node top) {
      List<Field<?>> select = new ArrayList<>();
      List<Reference> refs = top.link.getRefBackColumn().getReferences();
      for (int i = 0; i < refs.size(); i++) {
        select.add(field(name(top.alias, refs.get(i).getColumnName())).as("f" + i));
      }
      keys.stream()
          .filter(key -> branchOf(key.origin) == top)
          .forEach(key -> select.add(key.expr.as(key.alias)));
      boolean weighted = weighted(top);
      List<GroupColumn> group = new ArrayList<>();
      if (weighted) {
        for (Reference ref : refs) {
          group.add(
              new GroupColumn(
                  top, ref.getColumnName(), field(name(top.alias, ref.getColumnName()))));
        }
        keys.stream()
            .filter(key -> branchOf(key.origin) == top)
            .forEach(key -> group.add(new GroupColumn(key.owner, key.column, key.expr)));
      }
      for (Node node : counted) {
        if (weighted && node == top) {
          select.add(count().as(node.pkAliases.get(0)));
        } else if (branchOf(node) == top) {
          for (int i = 0; i < node.pk.size(); i++) {
            select.add(node.pk.get(i).as(node.pkAliases.get(i)));
          }
          node.measures
              .values()
              .forEach(
                  measure ->
                      select.add(
                          field(name(node.alias, measure.column.getName())).as(measure.flatAlias)));
        }
      }
      SelectJoinStep<Record> from =
          itemJoins(
              top,
              (weighted || hasUniqueRows(top) ? jooq.select(select) : jooq.selectDistinct(select))
                  .from(memberRows(top)),
              true);
      SelectGroupByStep<Record> selected = from;
      if (top.parent == root && rootsAreSelected()) {
        selected = from.where(memberKeysIn(top));
      }
      Select<Record> reduced = weighted ? selected.groupBy(followIndexes(group)) : selected;
      return reduced.asTable(top.branchAlias());
    }

    /**
     * True when the branch holds only the counted list, once per member: its members can then be
     * counted per root and key before they meet the root, and the root pass sums those counts.
     */
    private static Field<?> countOf(Field<Object> column, boolean weighted) {
      return weighted ? field("cast(sum({0}) as bigint)", Long.class, column) : count(column);
    }

    private Node branchOfOnlyList() {
      return nodes.stream().filter(Node::isList).findFirst().map(this::branchOf).orElse(null);
    }

    private boolean weighted(Node top) {
      return top != null
          && unnests == 0
          && top.measures.isEmpty()
          && merged.contains(top)
          && !countsDirectly(root)
          && counted.stream().filter(node -> branchOf(node) == top).count() == 1
          && nodes.stream().filter(Node::isList).count() == 1;
    }

    private Condition branchJoin(Node top) {
      List<Reference> refs = top.link.getRefBackColumn().getReferences();
      List<Condition> same = new ArrayList<>();
      for (int i = 0; i < refs.size(); i++) {
        same.add(
            col(top.branchAlias(), "f" + i)
                .eq(field(name(top.parent.alias, refs.get(i).getReferencedColumnName()))));
      }
      return and(same);
    }

    /**
     * The groups of one node, counted from the flat rows. The node's own pass also counts the
     * merged nodes, so one pass over the flat rows serves them all.
     */
    private org.jooq.Table<Record> measure(Node node, List<Node> alongside) {
      boolean direct = countsDirectly(node) || (node == root && weighted(branchOfOnlyList()));
      String source = direct ? FLAT : alias("d" + node.index, node.name());
      List<GroupColumn> group = new ArrayList<>();
      List<Field<?>> outerSelect = new ArrayList<>();
      for (Key key : keys) {
        if (key.constant) {
          outerSelect.add(inline(true).as(key.alias));
          continue;
        }
        group.add(new GroupColumn(key.owner, key.column, col(source, key.alias)));
        outerSelect.add(col(source, key.alias).as(key.alias));
      }
      outerSelect.add(count(col(source, node.pkAliases.get(0))).as(node.countAlias()));
      for (Node other : alongside) {
        outerSelect.add(
            (direct
                    ? countOf(col(source, other.pkAliases.get(0)), weighted(branchOf(other)))
                    : field("cast(sum({0}) as bigint)", Long.class, col(source, other.partAlias())))
                .as(other.countAlias()));
      }
      for (Measure measure : node.measures.values()) {
        Field<Object> value = col(source, measure.flatAlias);
        if (measure.sum) {
          outerSelect.add(field("sum({0})", Object.class, value).as(measure.sumAlias));
        }
        if (measure.avg) {
          outerSelect.add(field("avg({0})", Object.class, value).as(measure.avgAlias));
        }
      }
      org.jooq.Table<Record> from = direct ? table(name(FLAT)) : dedupe(node, source, alongside);
      SelectJoinStep<Record> outer = jooq.select(outerSelect).from(from);
      List<Field<?>> ordered = followIndexes(group);
      Select<Record> measured = ordered.isEmpty() ? outer : outer.groupBy(ordered);
      if (node == root && solo != null && !implied.contains(solo)) {
        measured = measured.unionAll(rootsWithoutMembers(alongside));
      }
      return measured.asTable(node.measureAlias());
    }

    /**
     * A cube that counts roots per member of a list below a ref of a list: each distinct set of
     * keys that the small side holds is looked up once in the members, and the counts are then
     * mapped back to the rows that hold the set.
     */
    private PerVariable perVariable() {
      List<Node> lists = nodes.stream().filter(Node::isList).toList();
      if (nodes.stream().filter(Node::isMeasured).count() != 1
          || lists.size() != 2
          || !root.measures.isEmpty()) {
        return null;
      }
      Node list = lists.get(0);
      Node variables = lists.get(1);
      Node ref = variables.parent;
      boolean shape =
          list.parent == root
              && ref.parent == list
              && !ref.isList()
              && !ref.isFiltered()
              && !variables.isFiltered()
              && isRefbackByRef(list)
              && !rootKeyReferences(list).isEmpty()
              && ref.items.size() == 1
              && list.items.stream().allMatch(item -> isMemberDimension(item, ref))
              && variables.hasKind(Kind.LABEL)
              && variables.items.stream().allMatch(item -> item.kind == Kind.LABEL)
              && nodes.stream().noneMatch(node -> node.level != null)
              && variables.link.isRefback()
              && variables.link.getRefBackColumn().isRefArray()
              && variables
                  .link
                  .getRefBackColumn()
                  .getRefTableName()
                  .equals(ref.table.getTableName())
              && !hasArrayDimension();
      List<KeyColumn> columns = shape ? keyColumns(ref, variables) : List.of();
      if (columns.isEmpty()) {
        return null;
      }
      List<Node> dims =
          list.items.stream().map(item -> item.child).filter(child -> child != ref).toList();
      return new PerVariable(list, ref, variables, dims, columns);
    }

    /** A shared key column that is also a root key column cannot put one root in two sets. */
    private boolean uncoveredIsOneGroupPerRoot() {
      List<String> rootColumns =
          rootKeyReferences(perVariable.list()).stream().map(Reference::getColumnName).toList();
      return perVariable.columns().stream()
          .allMatch(column -> column.array() || rootColumns.contains(column.member()));
    }

    /**
     * The ref to the sets, or a plain ref the members are also grouped by. A dimension that can be
     * null needs a group of its own that this shape does not build, so only a required one counts.
     */
    private boolean isMemberDimension(Item item, Node ref) {
      if (item.kind != Kind.LINK) {
        return false;
      }
      Node child = item.child;
      return child == ref
          || (!child.isList()
              && (item.column.isRequired() || item.column.isPrimaryKey())
              && !child.isFiltered()
              && !child.joined
              && child.hasKind(Kind.LABEL)
              && child.items.stream().allMatch(inner -> inner.kind == Kind.LABEL));
    }

    private boolean isDimension(Key key) {
      return perVariable.dims().stream().anyMatch(dim -> isBelow(key.origin, dim));
    }

    private boolean hasArrayDimension() {
      return nodes.stream()
          .flatMap(node -> node.items.stream())
          .anyMatch(
              item ->
                  (item.kind == Kind.VALUE || item.isBin())
                      && item.column.getColumnType().isArray());
    }

    /** The columns of the ref's key, when exactly one of them is the array of the variables. */
    private List<KeyColumn> keyColumns(Node ref, Node variables) {
      List<KeyColumn> columns = new ArrayList<>();
      for (Field<?> keyField : ref.table.getPrimaryKeyFields()) {
        Optional<Reference> member =
            ref.link.getReferences().stream()
                .filter(r -> r.getReferencedColumnName().equals(keyField.getName()))
                .findFirst();
        Optional<Reference> variable =
            variables.link.getRefBackColumn().getReferences().stream()
                .filter(r -> r.getReferencedColumnName().equals(keyField.getName()))
                .findFirst();
        if (member.isEmpty() || variable.isEmpty()) {
          return List.of();
        }
        columns.add(
            new KeyColumn(
                member.get().getColumnName(),
                variable.get().getColumnName(),
                keyField.getName(),
                !variable.get().isOverlappingRef()));
      }
      return columns.stream().filter(KeyColumn::array).count() == 1 ? columns : List.of();
    }

    private List<CommonTableExpression<?>> perVariableCtes() {
      List<CommonTableExpression<?>> ctes = new ArrayList<>(ancestorCtes());
      List<Field<?>> setColumns = new ArrayList<>();
      List<Field<?>> covered = new ArrayList<>();
      for (KeyColumn column : perVariable.columns()) {
        Field<Object> variableField = field(name(SETS_SOURCE, column.variable()));
        setColumns.add(variableField.as(column.variable()));
        covered.add(
            (column.array() ? field("unnest({0})", Object.class, variableField) : variableField)
                .as(column.referenced()));
      }
      org.jooq.Table<Record> variableRows =
          tableWithInheritanceJoin(perVariable.variables().table).as(SETS_SOURCE);
      ctes.add(name(SETS).asMaterialized(jooq.selectDistinct(setColumns).from(variableRows)));
      ctes.add(name(COVERED).asMaterialized(jooq.selectDistinct(covered).from(variableRows)));
      ctes.add(name(UNCOVERED).asMaterialized(uncoveredSets()));
      if (rootsAreSelected()) {
        ctes.add(selectedRootsCte());
      }
      return ctes;
    }

    /** The rows of the ref that no row holding a set points at, shaped as one more set. */
    private Select<Record> uncoveredSets() {
      List<Field<?>> select = new ArrayList<>();
      List<Field<?>> scalars = new ArrayList<>();
      List<Condition> same = new ArrayList<>();
      for (KeyColumn column : perVariable.columns()) {
        Field<Object> own = field(name(REF_ROWS, column.referenced()));
        same.add(own.eq(field(name(COVERED, column.referenced()))));
        if (column.array()) {
          select.add(field("array_agg({0})", Object.class, own).as(column.variable()));
        } else {
          select.add(own.as(column.variable()));
          scalars.add(own);
        }
      }
      return jooq.select(select)
          .from(tableWithInheritanceJoin(perVariable.ref().table).as(REF_ROWS))
          .where(notExists(DSL.select(one()).from(table(name(COVERED))).where(and(same))))
          .groupBy(scalars);
    }

    private org.jooq.Table<Record> memberTable() {
      return memberRows(perVariable.list());
    }

    private Field<Object> memberField(String column) {
      return field(name(perVariable.list().alias, column));
    }

    private Condition memberOfRoot() {
      return SqlQuery.refJoinCondition(
          perVariable.list().link, root.alias, perVariable.list().alias, UnaryOperator.identity());
    }

    private boolean isBelow(Node node, Node ancestor) {
      for (Node step = node; step != null; step = step.parent) {
        if (step == ancestor) {
          return true;
        }
      }
      return false;
    }

    private Node segmentList() {
      return perVariable.list();
    }

    private boolean inRootSegment(Key key) {
      return !isBelow(key.origin, segmentList());
    }

    private SelectJoinStep<Record> rootSegment(SelectJoinStep<Record> from) {
      SelectJoinStep<Record> result = from;
      for (Item item : root.items) {
        if (item.child != null && item.child != segmentList()) {
          result = joins(item.child, result, false);
        }
      }
      return result;
    }

    private org.jooq.Table<Record> perVariableMeasure() {
      List<Select<Record>> arms = new ArrayList<>();
      arms.add(setGroups(SETS));
      arms.add(setGroups(UNCOVERED));
      arms.add(rootsWithMember(true, false));
      arms.add(rootsWithMember(false, false));
      Select<Record> all = arms.get(0);
      for (int i = 1; i < arms.size(); i++) {
        all = all.unionAll(arms.get(i));
      }
      return all.asTable(root.measureAlias());
    }

    /** The roots per root dimension and per row that holds a set, from one lookup per set. */
    private Select<Record> setGroups(String setsName) {
      PerVariable shape = perVariable;
      boolean variableRows = SETS.equals(setsName);
      boolean oneSet = variableRows || uncoveredIsOneGroupPerRoot();
      boolean rootJoin =
          keys.stream().anyMatch(this::inRootSegment) || (rootsAreSelected() && !oneSet);
      boolean semijoin = rootsAreSelected() && !rootJoin;
      boolean countOnly = oneSet && !rootJoin;
      List<Field<?>> cellFields = new ArrayList<>();
      List<Field<?>> cellKeys = new ArrayList<>();
      for (Key key : keys) {
        if (inRootSegment(key)) {
          cellFields.add(key.expr.as(key.alias));
          cellKeys.add(key.expr);
        }
      }
      List<org.jooq.Table<Record>> dimTables = new ArrayList<>();
      for (int i = 0; i < shape.dims().size(); i++) {
        Node dim = shape.dims().get(i);
        String dimAlias = DIM_PREFIX + i;
        dimTables.add(dimRowsWithMember(dim, dimAlias));
        for (Key key : keys) {
          if (key.origin == dim && key.column != null) {
            Field<Object> value = field(name(dimAlias, dimTarget(dim, key.column)));
            cellFields.add(value.as(key.alias));
            cellKeys.add(value);
          }
        }
      }
      List<Condition> sameVariables = new ArrayList<>();
      for (KeyColumn column : shape.columns()) {
        String setColumn = SET_PREFIX + column.variable();
        Field<Object> inSet = field(name(setsName, column.variable()));
        if (variableRows) {
          cellFields.add(inSet.as(setColumn));
          cellKeys.add(inSet);
        }
        sameVariables.add(
            col(CELLS, setColumn).eq(field(name(shape.variables().alias, column.variable()))));
      }
      if (oneSet && !countOnly) {
        cellFields.add(count().as(CELL_COUNT));
      }
      List<Condition> inMember = new ArrayList<>();
      for (KeyColumn column : shape.columns()) {
        Field<Object> inSet = field(name(setsName, column.variable()));
        inMember.add(
            column.array()
                ? condition("{0} = any({1})", memberField(column.member()), inSet)
                : memberField(column.member()).eq(inSet));
      }
      List<Field<?>> rootKeyFields = new ArrayList<>();
      List<Condition> sameRoot = new ArrayList<>();
      List<Reference> rootRefs = rootKeyReferences(shape.list());
      for (int i = 0; i < rootRefs.size(); i++) {
        rootKeyFields.add(memberField(rootRefs.get(i).getColumnName()).as(MEMBER_KEY + i));
        sameRoot.add(
            field(name(root.alias, rootRefs.get(i).getReferencedColumnName()))
                .eq(col(MEMBER_KEYS, MEMBER_KEY + i)));
      }
      for (Reference rootRef : rootRefs) {
        inMember.add(memberField(rootRef.getColumnName()).isNotNull());
      }
      if (semijoin) {
        inMember.add(memberKeysIn(shape.list()));
      }
      for (int i = 0; i < shape.dims().size(); i++) {
        for (Reference ref : shape.dims().get(i).link.getReferences()) {
          inMember.add(
              memberField(ref.getColumnName())
                  .eq(field(name(DIM_PREFIX + i, ref.getReferencedColumnName()))));
        }
      }
      Select<Record> distinctMembers =
          jooq.selectDistinct(countOnly ? varyingKeys(rootRefs, rootKeyFields) : rootKeyFields)
              .from(memberTable())
              .where(and(inMember));
      org.jooq.Table<?> members =
          countOnly
              ? lateral(
                      jooq.select(count().as(CELL_COUNT))
                          .from(distinctMembers.asTable(DISTINCT_MEMBERS)))
                  .as(MEMBER_KEYS)
              : lateral(distinctMembers).as(MEMBER_KEYS);
      if (countOnly) {
        cellFields.add(col(MEMBER_KEYS, CELL_COUNT).as(CELL_COUNT));
      }
      if (!oneSet) {
        for (int i = 0; i < rootRefs.size(); i++) {
          cellFields.add(col(MEMBER_KEYS, MEMBER_KEY + i).as(MEMBER_KEY + i));
          cellKeys.add(col(MEMBER_KEYS, MEMBER_KEY + i));
        }
      }
      SelectJoinStep<Record> cellRows =
          (oneSet ? jooq.select(cellFields) : jooq.selectDistinct(cellFields))
              .from(table(name(setsName)));
      for (org.jooq.Table<Record> dimTable : dimTables) {
        cellRows = cellRows.crossJoin(dimTable);
      }
      cellRows = cellRows.crossJoin(members);
      if (rootJoin) {
        cellRows = rootSegment(cellRows.join(rootSource()).on(and(sameRoot)));
      }
      Select<Record> cellSelect = cellRows;
      if (countOnly) {
        cellSelect = cellRows.where(col(MEMBER_KEYS, CELL_COUNT).gt(0L));
      } else if (oneSet) {
        cellSelect = cellRows.groupBy(cellKeys).having(count().gt(0));
      }
      org.jooq.Table<Record> cells = cellSelect.asTable(CELLS);
      List<Field<?>> out = new ArrayList<>();
      for (Key key : keys) {
        out.add(setGroupKey(key, variableRows).as(key.alias));
      }
      if (variableRows) {
        out.add(col(CELLS, CELL_COUNT).as(root.countAlias()));
        return jooq.select(out)
            .from(cells)
            .join(memberRowsOf(shape.variables()))
            .on(and(sameVariables));
      }
      out.add(
          (oneSet ? field("cast(sum({0}) as bigint)", Long.class, col(CELLS, CELL_COUNT)) : count())
              .as(root.countAlias()));
      List<Field<?>> rootKeys = new ArrayList<>();
      keys.stream()
          .filter(key -> inRootSegment(key) || isDimension(key))
          .forEach(key -> rootKeys.add(col(CELLS, key.alias)));
      SelectHavingStep<Record> merged = jooq.select(out).from(cells).groupBy(rootKeys);
      return rootKeys.isEmpty() ? merged.having(count().gt(0)) : merged;
    }

    /**
     * The root key fields that can differ between the members of one set. A root key column that
     * equals a scalar column of the set is the same for all of them, and a smaller key hashes
     * faster.
     */
    private List<Field<?>> varyingKeys(List<Reference> rootRefs, List<Field<?>> keyFields) {
      List<Field<?>> varying = new ArrayList<>();
      for (int i = 0; i < rootRefs.size(); i++) {
        String column = rootRefs.get(i).getColumnName();
        if (perVariable.columns().stream()
            .noneMatch(set -> !set.array() && set.member().equals(column))) {
          varying.add(keyFields.get(i));
        }
      }
      return varying.isEmpty() ? keyFields : varying;
    }

    /** The selected roots when the cube has a top filter, computed once; else the root table. */
    private org.jooq.Table<Record> rootSource() {
      return rootsAreSelected() ? table(name(SELECTED)).as(root.alias) : rootRows();
    }

    /**
     * The rows of a dimension table that some member in scope points at. A row nobody points at
     * gives an empty cell, and each empty cell still costs a lookup.
     */
    private org.jooq.Table<Record> dimRowsWithMember(Node dim, String dimAlias) {
      List<Condition> pointedAt = new ArrayList<>();
      for (Reference ref : dim.link.getReferences()) {
        pointedAt.add(
            memberField(ref.getColumnName())
                .eq(field(name(DIM_ROW, ref.getReferencedColumnName()))));
      }
      Select<Record1<Integer>> member =
          DSL.select(one()).from(memberTable()).where(and(pointedAt)).limit(1);
      return jooq.select(asterisk())
          .from(tableWithInheritanceJoin(dim.table).as(DIM_ROW))
          .where(field(member).isNotNull())
          .asTable(dimAlias);
    }

    private org.jooq.Table<Record> memberRowsOf(Node node) {
      return tableWithInheritanceJoin(node.table).as(node.alias);
    }

    private String dimTarget(Node dim, String memberColumn) {
      for (Reference ref : dim.link.getReferences()) {
        if (ref.getColumnName().equals(memberColumn)) {
          return ref.getReferencedColumnName();
        }
      }
      throw new IllegalStateException("Cube dimension column " + memberColumn + " has no target");
    }

    private Field<?> setGroupKey(Key key, boolean variableRows) {
      if (inRootSegment(key) || isDimension(key)) {
        return col(CELLS, key.alias);
      }
      if (key.origin != perVariable.variables()) {
        return inline(true);
      }
      if (variableRows) {
        return key.expr;
      }
      return key.presence ? inline(false) : inline((Object) null);
    }

    /** The roots with a member that has, or lacks, a ref row, and no row that holds a set. */
    private Select<Record> rootsWithMember(boolean memberPresent, boolean refPresent) {
      if (memberPresent && !perVariable.dims().isEmpty()) {
        return rootsWithNullMemberPerDimension();
      }
      List<Field<?>> select = new ArrayList<>();
      List<Field<?>> group = new ArrayList<>();
      for (Key key : keys) {
        if (inRootSegment(key)) {
          select.add(key.expr.as(key.alias));
          group.add(key.expr);
        } else if (key.origin == perVariable.variables() || isDimension(key)) {
          select.add((key.presence ? inline(false) : inline((Object) null)).as(key.alias));
        } else {
          boolean value = key.origin == perVariable.list() ? memberPresent : refPresent;
          select.add(inline(value).as(key.alias));
        }
      }
      select.add(count().as(root.countAlias()));
      SelectConditionStep<Record> arm =
          rootSegment(jooq.select(select).from(rootSource())).where(memberCondition(memberPresent));
      return group.isEmpty() ? arm.having(count().gt(0)) : arm.groupBy(group);
    }

    /** Roots with a member that has no ref row, once per value of the member's other dimensions. */
    private Select<Record> rootsWithNullMemberPerDimension() {
      List<Field<?>> inner = new ArrayList<>();
      List<Field<?>> select = new ArrayList<>();
      List<Field<?>> group = new ArrayList<>();
      List<Condition> absent = refColumnsAbsent();
      int next = 0;
      for (Key key : keys) {
        if (inRootSegment(key)) {
          inner.add(key.expr.as(key.alias));
          select.add(col(CELLS, key.alias).as(key.alias));
          group.add(col(CELLS, key.alias));
        } else if (isDimension(key)) {
          inner.add(memberField(key.column).as(key.alias));
          select.add(col(CELLS, key.alias).as(key.alias));
          group.add(col(CELLS, key.alias));
        } else if (key.origin == perVariable.variables()) {
          select.add((key.presence ? inline(false) : inline((Object) null)).as(key.alias));
        } else {
          select.add(inline(key.origin == perVariable.list()).as(key.alias));
        }
      }
      for (Reference ref : rootKeyReferences(perVariable.list())) {
        inner.add(memberField(ref.getColumnName()).as(MEMBER_KEY + next));
        next++;
      }
      select.add(count().as(root.countAlias()));
      org.jooq.Table<Record> cells = nullMemberCells(inner, absent).asTable(CELLS);
      return jooq.select(select).from(cells).groupBy(group);
    }

    /**
     * The members without a ref row, from their own table unless a root dimension needs the roots.
     */
    private Select<Record> nullMemberCells(List<Field<?>> inner, List<Condition> absent) {
      if (keys.stream().anyMatch(this::inRootSegment)) {
        return rootSegment(
                jooq.selectDistinct(inner)
                    .from(rootSource())
                    .join(memberTable())
                    .on(memberOfRoot()))
            .where(or(absent));
      }
      List<Condition> where = new ArrayList<>();
      where.add(or(absent));
      for (Reference ref : rootKeyReferences(perVariable.list())) {
        where.add(memberField(ref.getColumnName()).isNotNull());
      }
      if (rootsAreSelected()) {
        where.add(memberKeysIn(perVariable.list()));
      }
      return jooq.selectDistinct(inner).from(memberTable()).where(where);
    }

    /**
     * One condition per ref column that is not also a root key column: a member of a root never
     * lacks the root key, and a plain {@code or} with it could not use an index.
     */
    private List<Condition> refColumnsAbsent() {
      List<String> rootColumns =
          rootKeyReferences(perVariable.list()).stream().map(Reference::getColumnName).toList();
      return perVariable.columns().stream()
          .filter(column -> !rootColumns.contains(column.member()))
          .map(column -> memberField(column.member()).isNull())
          .toList();
    }

    private Condition memberCondition(boolean memberPresent) {
      Condition filter = memberPresent ? or(refColumnsAbsent()) : trueCondition();
      Select<?> inScope = DSL.select(one()).from(memberTable()).where(and(memberOfRoot(), filter));
      return memberPresent ? exists(inScope) : notExists(inScope);
    }

    /** The selected roots that have no member in scope: one group, with every key empty. */
    private Select<Record> rootsWithoutMembers(List<Node> alongside) {
      List<Field<?>> select = new ArrayList<>();
      for (Key key : keys) {
        select.add((key.presence ? inline(false) : inline((Object) null)).as(key.alias));
      }
      select.add(count().as(root.countAlias()));
      alongside.forEach(other -> select.add(inline(0L).as(other.countAlias())));
      Condition memberless =
          notExists(
              DSL.select(one())
                  .from(memberRows(solo))
                  .where(
                      SqlQuery.refJoinCondition(
                          solo.link, root.alias, solo.alias, UnaryOperator.identity())));
      return jooq.select(select).from(rootSource()).where(memberless).having(count().gt(0));
    }

    private org.jooq.Table<Record> dedupe(Node node, String alias, List<Node> alongside) {
      List<GroupColumn> group = new ArrayList<>();
      keys.stream()
          .filter(key -> !key.constant)
          .forEach(key -> group.add(new GroupColumn(key.owner, key.column, col(FLAT, key.alias))));
      for (int i = 0; i < node.pkAliases.size(); i++) {
        group.add(
            new GroupColumn(node.pkOwner, node.pkColumns.get(i), col(FLAT, node.pkAliases.get(i))));
      }
      node.measures
          .values()
          .forEach(measure -> group.add(new GroupColumn(null, null, col(FLAT, measure.flatAlias))));
      List<Field<?>> ordered = followIndexes(group);
      List<Field<?>> select = new ArrayList<>(ordered);
      alongside.forEach(
          other ->
              select.add(
                  (weighted(branchOf(other))
                          ? field(
                              "cast(sum({0}) as bigint)",
                              Long.class, col(FLAT, other.pkAliases.get(0)))
                          : count(col(FLAT, other.pkAliases.get(0))))
                      .as(other.partAlias())));
      return jooq.select(select).from(table(name(FLAT))).groupBy(ordered).asTable(alias);
    }

    /**
     * True when no two flat rows share the group keys and the node's key. Flat rows are identified
     * by the root key and the key of every list node, so each of those must be determined by the
     * group keys and the node's key. A refback join makes a member's foreign key equal to its
     * parent's key, or NULL when the parent has no member. So a parent key determines the member
     * key. The reverse holds only on the measured node's own path, where rows without a member are
     * not counted.
     */
    private boolean countsDirectly(Node node) {
      if (generic || unnests > 0) {
        return false;
      }
      Set<String> determined = new HashSet<>();
      keys.forEach(key -> determined.add(key.expr.toString()));
      node.pk.forEach(field -> determined.add(field.toString()));
      boolean changed = true;
      while (changed) {
        changed = false;
        for (Node list : nodes) {
          changed |= propagate(list, isOnPath(list, node), determined);
        }
      }
      return nodes.stream()
          .filter(member -> member == root || member.isList())
          .flatMap(member -> member.pk.stream())
          .allMatch(field -> determined.contains(field.toString()));
    }

    private boolean propagate(Node list, boolean onPath, Set<String> determined) {
      if (!isRefbackByRef(list)) {
        return false;
      }
      boolean changed = false;
      for (Reference ref : list.link.getRefBackColumn().getReferences()) {
        String member = field(name(list.alias, ref.getColumnName())).toString();
        String parent =
            solo != null && list.parent == root
                ? member
                : field(name(list.parent.alias, ref.getReferencedColumnName())).toString();
        if (determined.contains(parent)) {
          changed |= determined.add(member);
        }
        if (onPath && determined.contains(member)) {
          changed |= determined.add(parent);
        }
      }
      return changed;
    }

    private boolean isOnPath(Node candidate, Node measured) {
      for (Node step = measured; step != null; step = step.parent) {
        if (step == candidate) {
          return true;
        }
      }
      return false;
    }

    /**
     * Moves the columns a declared index serves to the front, in the order of that index. Postgres
     * before 17 does not reorder GROUP BY keys, so this order lets the index stream.
     */
    private List<Field<?>> followIndexes(List<GroupColumn> columns) {
      List<GroupColumn> rest = new ArrayList<>(columns);
      List<Field<?>> ordered = new ArrayList<>();
      for (Node node : nodes) {
        for (String indexColumn : servingIndex(node)) {
          for (GroupColumn candidate : List.copyOf(rest)) {
            if (candidate.owner() == node && indexColumn.equals(candidate.column())) {
              ordered.add(candidate.field());
              rest.remove(candidate);
            }
          }
        }
      }
      rest.forEach(candidate -> ordered.add(candidate.field()));
      return ordered;
    }

    /** The database columns of the first declared index whose dimensions are the node's keys. */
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
      if (perVariable != null && node == perVariable.list()) {
        dimensions.add(perVariable.ref().link.getName());
      }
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

    private Condition labelJoin(Node node) {
      List<Condition> same = new ArrayList<>();
      for (int i = 0; i < node.identity.size(); i++) {
        same.add(
            col(root.measureAlias(), node.identity.get(i).alias)
                .eq(col(node.labelTableAlias(), node.identityTargets.get(i))));
      }
      return and(same);
    }

    private List<Field<?>> rootFields() {
      List<Field<?>> fields = new ArrayList<>();
      for (Key key : keys) {
        fields.add(col(root.measureAlias(), key.alias).as(key.alias));
      }
      for (Node node : counted) {
        if (node == root || merged.contains(node)) {
          fields.addAll(measureFields(node));
        }
      }
      for (Node node : nodes) {
        for (Item item : node.items) {
          if (item.kind == Kind.LABEL) {
            fields.add(col(node.labelTableAlias(), item.column.getName()).as(item.labelAlias));
          }
        }
      }
      if (ordersBySeparateCount()) {
        fields.addAll(rankFields());
      }
      return fields;
    }

    private List<Field<?>> nodeFields(Node node) {
      List<Field<?>> fields = new ArrayList<>();
      for (Key key : keys) {
        fields.add(col(node.measureAlias(), key.alias).as(key.alias));
      }
      fields.addAll(measureFields(node));
      return fields;
    }

    private List<Field<?>> measureFields(Node node) {
      List<Field<?>> fields = new ArrayList<>();
      fields.add(
          col(merged.contains(node) ? root.measureAlias() : node.measureAlias(), node.countAlias())
              .as(node.countAlias()));
      for (Measure measure : node.measures.values()) {
        if (measure.sum) {
          fields.add(col(node.measureAlias(), measure.sumAlias).as(measure.sumAlias));
        }
        if (measure.avg) {
          fields.add(col(node.measureAlias(), measure.avgAlias).as(measure.avgAlias));
        }
      }
      return fields;
    }

    private Field<Object> countField(Node node) {
      Field<Object> count =
          col(merged.contains(node) ? root.measureAlias() : node.measureAlias(), node.countAlias());
      return node == root ? count : coalesce(count, 0);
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
        return countField(node);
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

    /** True for the count of a node that has its own statement, which the root's does not hold. */
    private boolean isSeparateCount(String path) {
      Node node = orderNode(path);
      String leaf = path.substring(path.lastIndexOf('.') + 1);
      return COUNT_FIELD.equals(leaf) && node != root && node.count && !merged.contains(node);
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
      if (ordersBySeparateCount()) {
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
        case COUNT -> countValue(node, row);
        case VALUE -> row.get(item.key.alias);
        case BIN_DATE, BIN_DATETIME, BIN_NUMBER ->
            item.bins.range(row.root.get(item.key.alias, Integer.class));
        case LABEL -> row.get(item.labelAlias);
        case SUM -> measureValues(node, row, true);
        case AVG -> measureValues(node, row, false);
        case LINK -> isPresent(item.child, row) ? group(item.child, row) : null;
        case NONE -> throw new IllegalStateException("A cube item is never NONE");
      };
    }

    private Object countValue(Node node, Merged row) {
      Object count = row.get(node.countAlias());
      return count == null && node != root ? Long.valueOf(0) : count;
    }

    private Map<String, Object> measureValues(Node node, Merged row, boolean sum) {
      Map<String, Object> values = new LinkedHashMap<>();
      for (Measure measure : node.measures.values()) {
        if (sum ? measure.sum : measure.avg) {
          values.put(
              measure.column.getIdentifier(), row.get(sum ? measure.sumAlias : measure.avgAlias));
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

    private Field<Object> col(String table, String column) {
      return field(name(table, column));
    }
  }
}
