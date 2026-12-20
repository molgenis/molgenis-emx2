package org.molgenis.emx2.sql.cube;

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
import org.jooq.Result;
import org.jooq.Select;
import org.jooq.SelectFieldOrAsterisk;
import org.jooq.SelectJoinStep;
import org.jooq.SelectLimitStep;
import org.jooq.WithStep;
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.SqlMolgenisException;
import org.molgenis.emx2.sql.SqlQuery;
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
public class SqlCubeReference extends QueryBean {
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

  private final SqlSchemaMetadata schema;
  private final String tableName;

  public SqlCubeReference(SqlSchemaMetadata schema, String tableName) {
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

  static Query of(Schema schema, String table) {
    return new SqlCubeReference(
        (SqlSchemaMetadata) schema.getTable(table).getMetadata().getSchema(), table);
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
      List<Map<String, Object>> groups = plan.groups(fetch(units));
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
  private List<Result<Record>> fetch(List<Select<Record>> units) {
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
    Integer level;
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
    final List<Node> nodes = new ArrayList<>();
    final List<Key> keys = new ArrayList<>();
    final SqlTableMetadata rootTable;
    final Node root;
    final List<Node> counted;
    final Filter topFilter;
    final Filter rootFilter;
    int unnests;

    Plan(SqlTableMetadata rootTable) {
      this.rootTable = rootTable;
      this.topFilter = getFilter();
      this.root = parse(rootTable, getSelect(), null, null);
      this.rootFilter = topFilter;
      assign(root);
      this.counted = nodes.stream().filter(Node::isMeasured).toList();
    }

    private boolean isRefbackByRef(Node node) {
      return node.isList() && node.link.isRefback() && node.link.getRefBackColumn().isRef();
    }

    Node parse(TableMetadata table, SelectColumn select, Column link, Node parent) {
      checkViewable(table);
      Node node = new Node(nodes.size(), table, link, parent, select.getFilter());
      node.level = checkedLevel(link, select.getLevel());
      nodes.add(node);
      for (SelectColumn sub : select.getSubselect()) {
        node.items.add(parseItem(node, sub));
      }
      node.count = node.hasKind(Kind.COUNT);
      node.joined =
          parent == null
              || node.isList()
              || PermissionEvaluator.isRowLevelRestricted(
                  schema.getDatabase().getSchema(node.table.getSchemaName()), node.table)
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
          .filteredRows(
              (SqlTableMetadata) node.table,
              node.alias,
              node.filter,
              new String[0],
              SqlQuery.PathSets.NONE)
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
      if (node.joined) {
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
      return counted.stream().filter(node -> node != root).toList();
    }

    private WithStep withCtes() {
      List<CommonTableExpression<?>> ctes = new ArrayList<>(ancestorCtes());
      ctes.add(flatCte());
      return jooq.with(ctes);
    }

    private Select<Record> rootUnit() {
      SelectJoinStep<Record> query = withCtes().select(rootFields()).from(measure(root, List.of()));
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
          .filteredRows(rootTable, root.alias, rootFilter, getSearchTerms(), SqlQuery.PathSets.NONE)
          .asTable(root.alias);
    }

    private Select<Record> flatSelect() {
      List<SelectFieldOrAsterisk> fields = new ArrayList<>();
      for (Key key : keys) {
        fields.add(key.expr.as(key.alias));
      }
      for (Node node : counted) {
        for (int i = 0; i < node.pk.size(); i++) {
          fields.add(node.pk.get(i).as(node.pkAliases.get(i)));
        }
        for (Measure measure : node.measures.values()) {
          fields.add(field(name(node.alias, measure.column.getName())).as(measure.flatAlias));
        }
      }
      return joins(root, jooq.select(fields).from(rootRows()), false);
    }

    private SelectJoinStep<Record> joins(
        Node node, SelectJoinStep<Record> from, boolean insideBranch) {
      if (node.parent != null && node.joined) {
        return itemJoins(node, withAncestors(node, joinMembers(node, from)), insideBranch);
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
      return from.leftJoin(memberRows(node))
          .on(
              SqlQuery.refJoinCondition(
                  node.link, node.parent.alias, node.alias, UnaryOperator.identity()));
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
     * The groups of one node, counted from the flat rows. The node's own pass also counts the
     * merged nodes, so one pass over the flat rows serves them all.
     */
    private org.jooq.Table<Record> measure(Node node, List<Node> alongside) {
      String source = alias("d" + node.index, node.name());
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
            field("cast(sum({0}) as bigint)", Long.class, col(source, other.partAlias()))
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
      org.jooq.Table<Record> from = dedupe(node, source, alongside);
      SelectJoinStep<Record> outer = jooq.select(outerSelect).from(from);
      List<Field<?>> ordered = followIndexes(group);
      Select<Record> measured = ordered.isEmpty() ? outer : outer.groupBy(ordered);
      return measured.asTable(node.measureAlias());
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
          other -> select.add(count(col(FLAT, other.pkAliases.get(0))).as(other.partAlias())));
      return jooq.select(select).from(table(name(FLAT))).groupBy(ordered).asTable(alias);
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
        if (node == root) {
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
      fields.add(col(node.measureAlias(), node.countAlias()).as(node.countAlias()));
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
      Field<Object> count = col(node.measureAlias(), node.countAlias());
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
      return COUNT_FIELD.equals(leaf) && node != root && node.count;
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
