package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.sql.SQLException;
import java.util.*;
import java.util.function.UnaryOperator;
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
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.molgenis.emx2.Column;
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
  private static final String FLAT = "flat";
  private static final String QUERY_FAILED = "Cube query failed";
  private static final String QUERY_CANCELED = "57014";
  private static final String UNNEST_VALUE = "v";
  private static final Set<Operator> ONTOLOGY_MEMBER_OPERATORS =
      EnumSet.of(
          Operator.MATCH_ANY_INCLUDING_CHILDREN,
          Operator.MATCH_PATH,
          Operator.SEARCH_INCLUDING_PARENTS);

  /**
   * COUNT, SUM and AVG are never returned by {@link #kindOf(Column)}; they mark the {@code _count},
   * {@code _sum} and {@code _avg} selections.
   */
  public enum Kind {
    LINK,
    VALUE,
    YEAR_DATE,
    YEAR_DATETIME,
    LABEL,
    NONE,
    COUNT,
    SUM,
    AVG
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
      case DATE, DATE_ARRAY -> Kind.YEAR_DATE;
      case DATETIME, DATETIME_ARRAY -> Kind.YEAR_DATETIME;
      case STRING, TEXT, EMAIL, HYPERLINK, AUTO_ID -> Kind.LABEL;
      default -> Kind.NONE;
    };
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    throw new MolgenisException("A cube can only be retrieved as JSON");
  }

  @Override
  public String retrieveJSON() {
    SqlTableMetadata table = schema.getTableMetadata(tableName);
    if (table == null) {
      throw new MolgenisException(
          "Cube failed: table " + tableName + " unknown in schema " + schema.getName());
    }
    Plan plan = new Plan(table);
    try {
      Select<Record> sql = plan.query();
      if (logger.isDebugEnabled()) {
        logger.debug(sql.getSQL(ParamType.INLINED));
      }
      Result<Record> result = fetch(sql);
      List<Map<String, Object>> groups = new ArrayList<>();
      for (Record record : result) {
        groups.add(plan.group(plan.root, record));
      }
      return MolgenisObjectMapper.PUBLIC
          .getWriter()
          .writeValueAsString(Map.of(getSelect().getColumn(), groups));
    } catch (MolgenisException e) {
      throw e;
    } catch (JsonProcessingException | RuntimeException e) {
      if (isTimeout(e)) {
        logger.warn("Cube on {} was cancelled by the database", tableName, e);
        throw plan.timeoutError();
      }
      throw new SqlMolgenisException(QUERY_FAILED, e);
    }
  }

  /**
   * Runs the cube read-only. Inside a caller's transaction it cannot switch, because the switch
   * would stay for the rest of that transaction.
   */
  private Result<Record> fetch(Select<Record> sql) {
    if (((SqlDatabase) schema.getDatabase()).inTx()) {
      return sql.fetch();
    }
    return schema
        .getJooq()
        .transactionResult(
            configuration -> {
              DSLContext ctx = DSL.using(configuration);
              ctx.execute("SET TRANSACTION READ ONLY");
              return ctx.fetch(sql);
            });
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
    String column;
    String dimension;

    Key(String alias, Field<?> expr, boolean descending) {
      this.alias = alias;
      this.expr = expr;
      this.descending = descending;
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
    Key key;
    String unnestAlias;
    String labelAlias;

    Item(Kind kind, Column column, Node child) {
      this.kind = kind;
      this.column = column;
      this.child = child;
    }

    boolean isYear() {
      return kind == Kind.YEAR_DATE || kind == Kind.YEAR_DATETIME;
    }

    String outName() {
      return switch (kind) {
        case COUNT -> COUNT_FIELD;
        case SUM -> SUM_FIELD;
        case AVG -> AVG_FIELD;
        default -> column.getIdentifier();
      };
    }
  }

  private static final class Node {
    final int index;
    final String alias;
    final TableMetadata table;
    final Column link;
    final Node parent;
    final List<Filter> scope = new ArrayList<>();
    final List<Item> items = new ArrayList<>();
    final Map<String, Measure> measures = new LinkedHashMap<>();
    boolean count;
    boolean joined;
    boolean splits;
    Key presence;
    final List<Key> identity = new ArrayList<>();
    final List<String> identityTargets = new ArrayList<>();
    final List<Field<?>> pk = new ArrayList<>();
    final List<String> pkAliases = new ArrayList<>();
    final List<String> pkColumns = new ArrayList<>();
    Node pkOwner;

    Node(int index, TableMetadata table, Column link, Node parent) {
      this.index = index;
      this.table = table;
      this.link = link;
      this.parent = parent;
      this.alias = parent == null ? alias("r", name()) : alias("n" + index, name());
    }

    String name() {
      return link == null ? table.getTableName() : link.getName();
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

    boolean hasYear() {
      return items.stream().anyMatch(Item::isYear);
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
  }

  private final class Plan {
    final DSLContext jooq = schema.getJooq();
    final List<Node> nodes = new ArrayList<>();
    final List<Key> keys = new ArrayList<>();
    final SqlTableMetadata rootTable;
    final Node root;
    int unnests;

    Plan(SqlTableMetadata rootTable) {
      this.rootTable = rootTable;
      this.root = parse(rootTable, getSelect(), null, null);
      assign(root);
    }

    Node parse(TableMetadata table, SelectColumn select, Column link, Node parent) {
      checkViewable(table);
      Node node = new Node(nodes.size(), table, link, parent);
      nodes.add(node);
      node.scope.addAll(scopeOf(node));
      for (SelectColumn sub : select.getSubselect()) {
        node.items.add(parseItem(node, sub));
      }
      node.count = node.hasKind(Kind.COUNT);
      node.joined =
          parent == null
              || node.isList()
              || node.hasKind(Kind.VALUE)
              || node.hasYear()
              || node.hasKind(Kind.LINK)
              || !node.measures.isEmpty();
      node.splits =
          node.hasKind(Kind.VALUE)
              || node.hasYear()
              || node.hasKind(Kind.LABEL)
              || node.items.stream().anyMatch(item -> item.child != null && item.child.splits);
      return node;
    }

    /**
     * The filter blocks a node's members must match: the filter itself for the root, else the plain
     * nested blocks on its link, found through {@code _and} and {@code _or}. {@code _has} blocks
     * limit no members.
     */
    private List<Filter> scopeOf(Node node) {
      if (node.parent == null) {
        return getFilter() == null ? List.of() : List.of(getFilter());
      }
      List<Filter> blocks = new ArrayList<>();
      node.parent.scope.forEach(container -> collectBlocks(container, node.link, blocks));
      return blocks;
    }

    private void collectBlocks(Filter container, Column link, List<Filter> blocks) {
      for (Filter filter : container.getSubfilters()) {
        if (Operator.AND.equals(filter.getOperator()) || Operator.OR.equals(filter.getOperator())) {
          collectBlocks(filter, link, blocks);
        } else if (link.getName().equals(filter.getColumn())) {
          block(filter).ifPresent(blocks::add);
        }
      }
    }

    private Optional<Filter> block(Filter filter) {
      Operator operator = filter.getOperator();
      if (operator == null) {
        return Optional.of(filter);
      }
      if (ONTOLOGY_MEMBER_OPERATORS.contains(operator)) {
        return Optional.of(
            FilterBean.and(new FilterBean(operator.getName(), operator, filter.getValues())));
      }
      return Optional.empty();
    }

    private org.jooq.Table<Record> memberRows(Node node) {
      if (!node.isList() || node.scope.isEmpty()) {
        return tableWithInheritanceJoin(node.table).as(node.alias);
      }
      Filter matchingAnyBlock =
          FilterBean.and(
              FilterBean.or(
                  node.scope.stream()
                      .map(block -> FilterBean.and(block.getSubfilters().toArray(new Filter[0])))
                      .toList()));
      return new SqlQuery(schema, tableName)
          .filteredRows((SqlTableMetadata) node.table, node.alias, matchingAnyBlock, new String[0])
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
      return switch (kindOf(column)) {
        case LINK -> new Item(Kind.LINK, column, parse(column.getRefTable(), sub, column, node));
        case VALUE -> new Item(Kind.VALUE, column, null);
        case YEAR_DATE, YEAR_DATETIME -> new Item(kindOf(column), column, null);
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

    Key newKey(Field<?> expr, boolean descending, String... names) {
      Key key = new Key(alias("k" + keys.size(), names), expr, descending);
      keys.add(key);
      return key;
    }

    void assign(Node node) {
      definePk(node);
      if (node.parent != null && node.splits) {
        if (node.hasKind(Kind.LABEL)) {
          for (int i = 0; i < node.pk.size(); i++) {
            node.identity.add(
                newKey(node.pk.get(i), false, node.name(), node.identityTargets.get(i))
                    .from(node.pkOwner, node.pkColumns.get(i), node.link.getName()));
          }
        } else {
          node.presence = newKey(field(node.pk.get(0).isNotNull()), true, node.name(), "present");
        }
      }
      for (Item item : node.items) {
        if (item.kind == Kind.VALUE || item.isYear()) {
          item.key =
              newKey(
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

    private Field<?> valueExpr(Node node, Item item) {
      Column column = item.column;
      Field<?> value = field(name(node.alias, column.getName()));
      if (column.getColumnType().isArray()) {
        item.unnestAlias = alias("u" + unnests++, column.getName());
        value = field(name(item.unnestAlias, UNNEST_VALUE));
      }
      if (item.isYear()) {
        return field("cast(extract(year from {0}) as integer)", Integer.class, value);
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

    Select<Record> query() {
      List<Node> counted = nodes.stream().filter(Node::isMeasured).toList();
      SelectJoinStep<Record> query =
          jooq.with(name(FLAT).as(flatSelect(counted)))
              .select(outputFields(counted))
              .from(measure(root));
      for (Node node : counted) {
        if (node != root) {
          query = query.leftJoin(measure(node)).on(sameKeys(node));
        }
      }
      for (Node node : nodes) {
        if (node.hasKind(Kind.LABEL)) {
          query =
              query
                  .leftJoin(tableWithInheritanceJoin(node.table).as(node.labelTableAlias()))
                  .on(labelJoin(node));
        }
      }
      return limited(query.orderBy(orderFields()));
    }

    private Select<Record> limited(SelectLimitStep<Record> ordered) {
      int limit = getSelect().getLimit();
      int offset = getSelect().getOffset();
      if (limit > 0) {
        return ordered.limit(limit).offset(offset);
      }
      return ordered.offset(offset);
    }

    private Select<Record> flatSelect(List<Node> counted) {
      List<SelectFieldOrAsterisk> fields = new ArrayList<>();
      keys.forEach(key -> fields.add(key.expr.as(key.alias)));
      for (Node node : counted) {
        for (int i = 0; i < node.pk.size(); i++) {
          fields.add(node.pk.get(i).as(node.pkAliases.get(i)));
        }
        for (Measure measure : node.measures.values()) {
          fields.add(field(name(node.alias, measure.column.getName())).as(measure.flatAlias));
        }
      }
      SelectJoinStep<Record> from =
          jooq.select(fields)
              .from(
                  new SqlQuery(schema, tableName)
                      .filteredRows(rootTable, root.alias, getFilter(), getSearchTerms())
                      .asTable(root.alias));
      return joins(root, from);
    }

    private SelectJoinStep<Record> joins(Node node, SelectJoinStep<Record> from) {
      SelectJoinStep<Record> result = from;
      if (node.parent != null && node.joined) {
        result =
            result
                .leftJoin(memberRows(node))
                .on(
                    SqlQuery.refJoinCondition(
                        node.link, node.parent.alias, node.alias, UnaryOperator.identity()));
      }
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
          result = joins(item.child, result);
        }
      }
      return result;
    }

    private org.jooq.Table<Record> measure(Node node) {
      boolean direct = countsDirectly(node);
      String source = direct ? FLAT : alias("d" + node.index, node.name());
      List<GroupColumn> group = new ArrayList<>();
      List<Field<?>> outerSelect = new ArrayList<>();
      for (Key key : keys) {
        group.add(new GroupColumn(key.owner, key.column, col(source, key.alias)));
        outerSelect.add(col(source, key.alias).as(key.alias));
      }
      outerSelect.add(count(col(source, node.pkAliases.get(0))).as(node.countAlias()));
      for (Measure measure : node.measures.values()) {
        Field<Object> value = col(source, measure.flatAlias);
        if (measure.sum) {
          outerSelect.add(field("sum({0})", Object.class, value).as(measure.sumAlias));
        }
        if (measure.avg) {
          outerSelect.add(field("avg({0})", Object.class, value).as(measure.avgAlias));
        }
      }
      org.jooq.Table<Record> from = direct ? table(name(FLAT)) : dedupe(node, source);
      SelectJoinStep<Record> outer = jooq.select(outerSelect).from(from);
      List<Field<?>> ordered = followIndexes(group);
      Select<Record> measured = ordered.isEmpty() ? outer : outer.groupBy(ordered);
      return measured.asTable(node.measureAlias());
    }

    private org.jooq.Table<Record> dedupe(Node node, String alias) {
      List<GroupColumn> group = new ArrayList<>();
      keys.forEach(key -> group.add(new GroupColumn(key.owner, key.column, col(FLAT, key.alias))));
      for (int i = 0; i < node.pkAliases.size(); i++) {
        group.add(
            new GroupColumn(node.pkOwner, node.pkColumns.get(i), col(FLAT, node.pkAliases.get(i))));
      }
      node.measures
          .values()
          .forEach(measure -> group.add(new GroupColumn(null, null, col(FLAT, measure.flatAlias))));
      List<Field<?>> ordered = followIndexes(group);
      return jooq.select(ordered).from(table(name(FLAT))).groupBy(ordered).asTable(alias);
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
      if (unnests > 0) {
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
      if (!list.isList() || !list.link.isRefback() || !list.link.getRefBackColumn().isRef()) {
        return false;
      }
      boolean changed = false;
      for (Reference ref : list.link.getRefBackColumn().getReferences()) {
        String member = field(name(list.alias, ref.getColumnName())).toString();
        String parent = field(name(list.parent.alias, ref.getReferencedColumnName())).toString();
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
      List<String> entries = new ArrayList<>();
      for (Node node : nodes) {
        if (node.isList()) {
          steps.add(node.parent.table.getTableName() + "." + node.link.getName());
          suggestIndex(node).ifPresent(entries::add);
        }
      }
      return new MolgenisException(
          "Cube on "
              + tableName
              + " did not finish within "
              + SqlDatabase.MAX_EXECUTION_TIME_IN_SECONDS
              + " seconds. List steps in the query: "
              + (steps.isEmpty() ? "none" : String.join(", ", steps))
              + ". A cubeIndexes entry would serve it: "
              + (entries.isEmpty() ? "none applies" : String.join("; ", entries))
              + ". Add a filter to the cube, or split it per group: run one cube per value of a"
              + " dimension.");
    }

    private Optional<String> suggestIndex(Node node) {
      Column lead = node.link.isRefback() ? node.link.getRefBackColumn() : null;
      List<String> dimensions =
          keys.stream()
              .filter(key -> key.owner == node && key.dimension != null)
              .map(key -> key.dimension)
              .distinct()
              .toList();
      if (lead == null || dimensions.isEmpty()) {
        return Optional.empty();
      }
      return Optional.of(
          "table "
              + node.table.getTableName()
              + ": "
              + String.join(",", dimensions)
              + ","
              + lead.getName());
    }

    private Condition sameKeys(Node node) {
      List<Condition> same = new ArrayList<>();
      for (Key key : keys) {
        same.add(
            col(node.measureAlias(), key.alias)
                .isNotDistinctFrom(col(root.measureAlias(), key.alias)));
      }
      return and(same);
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

    private List<Field<?>> outputFields(List<Node> counted) {
      List<Field<?>> fields = new ArrayList<>();
      for (Key key : keys) {
        fields.add(col(root.measureAlias(), key.alias).as(key.alias));
      }
      for (Node node : counted) {
        fields.add(countField(node).as(node.countAlias()));
        for (Measure measure : node.measures.values()) {
          if (measure.sum) {
            fields.add(col(node.measureAlias(), measure.sumAlias).as(measure.sumAlias));
          }
          if (measure.avg) {
            fields.add(col(node.measureAlias(), measure.avgAlias).as(measure.avgAlias));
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
      for (Key key : keys) {
        Field<?> field = col(root.measureAlias(), key.alias);
        order.add(key.descending ? field.desc().nullsLast() : field.asc().nullsLast());
      }
      return order;
    }

    private Field<?> orderField(String path) {
      String[] parts = path.split("\\.");
      Node node = root;
      for (int i = 0; i < parts.length - 1; i++) {
        node = childNamed(node, parts[i], path);
      }
      String leaf = parts[parts.length - 1];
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

    Map<String, Object> group(Node node, Record record) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Item item : node.items) {
        out.put(item.outName(), itemValue(node, item, record));
      }
      return out;
    }

    private Object itemValue(Node node, Item item, Record record) {
      return switch (item.kind) {
        case COUNT -> record.get(node.countAlias());
        case VALUE -> record.get(item.key.alias);
        case YEAR_DATE, YEAR_DATETIME ->
            yearRange(item.kind, record.get(item.key.alias, Integer.class));
        case LABEL -> record.get(item.labelAlias);
        case SUM -> measureValues(node, record, true);
        case AVG -> measureValues(node, record, false);
        case LINK -> isPresent(item.child, record) ? group(item.child, record) : null;
        case NONE -> throw new IllegalStateException("A cube item is never NONE");
      };
    }

    private Map<String, Object> measureValues(Node node, Record record, boolean sum) {
      Map<String, Object> values = new LinkedHashMap<>();
      for (Measure measure : node.measures.values()) {
        if (sum ? measure.sum : measure.avg) {
          values.put(
              measure.column.getIdentifier(),
              record.get(sum ? measure.sumAlias : measure.avgAlias));
        }
      }
      return values;
    }

    private boolean isPresent(Node node, Record record) {
      if (node.presence != null) {
        return Boolean.TRUE.equals(record.get(node.presence.alias));
      }
      return node.identity.isEmpty()
          || node.identity.stream().anyMatch(key -> record.get(key.alias) != null);
    }

    private Map<String, Object> yearRange(Kind kind, Integer year) {
      if (year == null) {
        return null;
      }
      String suffix = kind == Kind.YEAR_DATETIME ? "T00:00:00" : "";
      Map<String, Object> range = new LinkedHashMap<>();
      range.put("from", String.format("%04d-01-01%s", year, suffix));
      range.put("to", String.format("%04d-01-01%s", year + 1, suffix));
      return range;
    }

    private Field<Object> col(String table, String column) {
      return field(name(table, column));
    }
  }
}
