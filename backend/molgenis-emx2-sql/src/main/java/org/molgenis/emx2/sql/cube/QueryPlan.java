package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.denseRank;
import static org.jooq.impl.DSL.rowNumber;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;
import static org.molgenis.emx2.sql.cube.QueryRequest.isBelow;
import static org.molgenis.emx2.sql.cube.QueryRequest.isRefbackByRef;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.COUNT_FIELD;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.qualified;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.Record;
import org.jooq.ResultQuery;
import org.jooq.Select;
import org.jooq.SelectJoinStep;
import org.jooq.SelectLimitStep;
import org.jooq.impl.DSL;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlQuery.PathSets;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.molgenis.emx2.sql.cube.QueryRequest.Access;
import org.molgenis.emx2.sql.cube.QueryRequest.Item;
import org.molgenis.emx2.sql.cube.QueryRequest.Key;
import org.molgenis.emx2.sql.cube.QueryRequest.Measure;
import org.molgenis.emx2.sql.cube.QueryRequest.Node;
import org.molgenis.emx2.sql.cube.QueryRequest.Ordering;
import org.molgenis.emx2.sql.cube.SqlCubeQuery.Kind;

/**
 * Decides which statements the cube needs, and writes the root's labels, order and paging.
 *
 * <p>One statement counts the root and every counted list that can ride along: the list's members
 * add their counts and measure values as partial sums at the member grain, and each level sums
 * them. A counted node that cannot ride, because a level, a ref_array body or a binned array could
 * put one root twice into a group, keeps a statement of its own, merged in Java by the group keys.
 */
final class QueryPlan {
  final DSLContext jooq;
  private final SqlSchemaMetadata schema;
  private final String tableName;
  private final QueryBean query;
  final QueryRequest request;
  final List<Node> nodes;
  final List<Key> keys;
  final SqlTableMetadata rootTable;
  final Node root;
  final Filter topFilter;
  final Cells cells;
  final List<Node> counted;
  final List<Node> riders;
  final List<Node> implied;
  final Filter rootFilter;
  final Map<Node, List<String>> indexOrderedColumnsByNode = new HashMap<>();
  final List<Ordering> orderings;
  final boolean pagesInJava;

  QueryPlan(SqlSchemaMetadata schema, SqlTableMetadata rootTable, QueryBean query) {
    this.schema = requireNonNull(schema);
    this.rootTable = requireNonNull(rootTable);
    this.query = requireNonNull(query);
    this.tableName = rootTable.getTableName();
    this.jooq = schema.getJooq();
    this.request = new QueryRequest(schema, rootTable, query);
    this.topFilter = request.topFilter;
    this.root = request.root;
    this.nodes = request.nodes;
    this.keys = request.keys;
    this.orderings = request.orderings;
    this.pagesInJava = request.pagesInJava;
    nodes.forEach(node -> indexOrderedColumnsByNode.put(node, indexOrderedColumns(node)));
    this.cells =
        anyRowLevelRestricted()
            ? null
            : Cells.of(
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
   * The root's statement first. It counts the root and carries the counts and sums of every rider.
   * Every other counted node has a statement of its own.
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
      QueryStatement statement = new QueryStatement(this, node);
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
    int limit = query.getSelect().getLimit();
    int offset = query.getSelect().getOffset();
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
        if (!counter.permissions.isExact()) {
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
        ranks.add(denseRank().over(DSL.orderBy(order)).as(QueryResponse.RANK_PREFIX + position));
      }
      position++;
    }
    List<OrderField<?>> keyOrder = keyOrderFields();
    if (!keyOrder.isEmpty()) {
      ranks.add(rowNumber().over(DSL.orderBy(keyOrder)).as(QueryResponse.KEY_RANK));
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
    throw QueryRequest.orderError(ordering.path());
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
   * A counted list whose members the root's statement counts as partial sums: it holds a dimension,
   * so it is an optional child anyway; each member has one parent chain of refbacks to the root, no
   * unnest repeats a row on that chain, and nothing in the cube can put one root twice into a
   * group. A list without a dimension would double the union branches, so it keeps its own
   * statement.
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
  boolean isRefbackChain(Node unit) {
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
                            .anyMatch(item -> item.key != null && item.isArray() && item.isBin()));
  }

  /**
   * The lists of the root whose node filter is also a top filter on the same link. Their roots are
   * the roots with a member, so the top filter need not select them a second time.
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

  boolean needsSelectedRoots() {
    return needsSelectedRoots(rootFilter);
  }

  private boolean needsSelectedRoots(Filter filter) {
    return !filter.getSubfilters().isEmpty()
        || query.getSearchTerms().length > 0
        || rootTable.isSubclass()
        || root.permissions.isRowLevelRestricted();
  }

  private boolean anyRowLevelRestricted() {
    return nodes.stream().anyMatch(node -> node.permissions.isRowLevelRestricted());
  }

  org.jooq.Table<Record> rootRows(Filter filter, PathSets pathSets) {
    return new SqlQuery(schema, tableName)
        .filteredRows(rootTable, root.alias, filter, query.getSearchTerms(), pathSets)
        .asTable(root.alias);
  }

  org.jooq.Table<Record> memberRows(Node node, PathSets pathSets) {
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

  static boolean hasInheritance(TableMetadata table) {
    return table.isSubclass() || !table.getSubclassTables().isEmpty();
  }
}
