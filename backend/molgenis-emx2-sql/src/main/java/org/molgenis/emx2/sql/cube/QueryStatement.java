package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.sql.cube.QueryRequest.isBelow;
import static org.molgenis.emx2.sql.cube.QueryRequest.isDeclaredAbove;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.PARENT;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.SELECTED;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.quoted;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.selectedRootsQuery;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jooq.DataType;
import org.jooq.Field;
import org.jooq.QueryPart;
import org.jooq.Record;
import org.jooq.ResultQuery;
import org.jooq.SelectSelectStep;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.sql.SqlQuery.PathSets;
import org.molgenis.emx2.sql.cube.QueryRequest.Access;
import org.molgenis.emx2.sql.cube.QueryRequest.Item;
import org.molgenis.emx2.sql.cube.QueryRequest.Key;
import org.molgenis.emx2.sql.cube.QueryRequest.KeyKind;
import org.molgenis.emx2.sql.cube.QueryRequest.Measure;
import org.molgenis.emx2.sql.cube.QueryRequest.Node;
import org.molgenis.emx2.sql.cube.QueryRequest.Partial;
import org.molgenis.emx2.sql.cube.QueryRequest.PartialRole;

/**
 * The statement of one counted node. Its relation holds, for each group of dimension values, the
 * keys of that node once; the statement counts them. The root's statement also carries the riders:
 * each rider adds, per member, one count and its measure values, and every level sums them. The
 * path from the root to the node is present in every row; every other optional node also gives its
 * groups without a member.
 *
 * <p>Every statement has one form. Each node of the tree gives a relation of distinct (key of its
 * parent, dimensions below it), built from the deepest node up with inner joins on equality. A node
 * that may have no member also gives the groups where it has none, as one more branch of a union
 * all. The root's relation is then grouped on the dimensions and counted. A filter's set of
 * referenced rows that itself has a path into a further table is computed once per statement as a
 * CTE and read wherever the filter applies; a set from one table stays inline.
 */
final class QueryStatement implements PathSets {
  static final int MAX_BRANCHES = 300;
  private static final int MAX_SPLIT = 4;
  private static final String UNNEST_VALUE = "v";
  private static final String ANCESTOR = "anc";
  private static final String ANCESTOR_ROWS = "t_rows";
  private static final String TERM = "name";
  private static final String UP = "up";
  private static final String COLUMN_SEPARATOR = ", ";
  private static final String NULL = "null";
  private static final String GROUP_BY = " group by ";
  private static final String UNION_ALL = " union all ";
  private static final String CROSS_LATERAL = " cross join lateral unnest(";

  private final QueryPlan plan;
  final Node unit;
  final List<Node> rides;
  final Set<Node> path = new HashSet<>();
  final List<QueryPart> parts = new ArrayList<>();
  final Map<String, String> ctes = new LinkedHashMap<>();
  final Map<String, String> pathSetNames = new HashMap<>();
  final Set<Node> deferred = new HashSet<>();
  final Map<Node, String> rowTexts = new HashMap<>();
  final Map<String, PartialRole> partialRoles = new HashMap<>();

  /** Branches multiply across tables, so the cap counts every select written in the statement. */
  private int branchTotal;

  QueryStatement(QueryPlan plan, Node unit) {
    this.plan = requireNonNull(plan);
    this.unit = requireNonNull(unit);
    this.rides = unit == plan.root ? plan.riders : List.of();
    for (Node step = unit; step != null; step = step.parent) {
      path.add(step);
    }
    for (Node rider : rides) {
      rider.partials().forEach(partial -> partialRoles.put(partial.name(), partial.role()));
    }
  }

  /** The columns a child's relation joins to its parent: the child's side and the parent's side. */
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
    String relation = "(" + relation(plan.root).text() + ") as " + quoted("d");
    List<Node> leveled = leveledNodes();
    if (!leveled.isEmpty()) {
      relation = "(" + toAncestorTerms(relation, leveled) + ") as " + quoted("d");
    }
    List<String> select = new ArrayList<>();
    List<String> keyNames = new ArrayList<>();
    for (Key key : plan.keys) {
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
    return plan.jooq.resultQuery(sql, parts.toArray(QueryPart[]::new));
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

  /** The relation of a child as a FROM item: inline, or a CTE where several branches read it. */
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
      if (plan.needsSelectedRoots()) {
        where.add(isSelectedRoot(plan.root.pkColumns, self));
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
        select.stream().filter(Selected::constant).map(Selected::name).collect(Collectors.toSet()));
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
   * Each branch groups on its own, so that the branches run in parallel; the union groups again.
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
    for (Node served : plan.nodes) {
      for (String indexColumn : plan.indexOrderedColumnsByNode.get(served)) {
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
    return plan.keys.stream().filter(key -> key.alias.equals(alias)).findFirst().orElse(null);
  }

  /** The root's own table is read only for its dimensions, selection and foreign keys. */
  private boolean canSkipRows(Node node, Children children, List<Node> present) {
    if (node != plan.root || present.isEmpty() || !node.measures.isEmpty()) {
      return false;
    }
    boolean ownKeys = node.items.stream().anyMatch(item -> item.key != null);
    boolean refbacks = children.bodies().stream().allMatch(child -> child.link.isRefback());
    if (ownKeys || !refbacks || !children.arrays().isEmpty() || !children.inlines().isEmpty()) {
      return false;
    }
    Node driver = present.get(0);
    List<String> names = referencedNames(driver);
    return children.bodies().stream().allMatch(child -> names.containsAll(referencedNames(child)))
        && (unit != plan.root || names.containsAll(plan.root.pkColumns));
  }

  private List<String> referencedNames(Node child) {
    return child.references().stream().map(Reference::getReferencedColumnName).toList();
  }

  /**
   * How the child joins its parent. The child side and the parent side are the same number of
   * expressions, to be equal one by one. An array of keys is unnested on the side that holds it, so
   * every join is on equality.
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

  /** The select list of one branch: the parent key, every key below, the unit keys, measures. */
  private List<Selected> columns(
      Node node, List<Node> absent, Function<String, String> self, List<String> up) {
    List<Selected> select = new ArrayList<>();
    for (int i = 0; i < up.size(); i++) {
      select.add(new Selected(UP + i, up.get(i), false));
    }
    for (Key key : plan.keys) {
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

  private Selected keyColumn(Node node, Key key, List<Node> absent, Function<String, String> self) {
    if (key.origin == node) {
      return new Selected(key.alias, ownKeyValue(node, key, self), key.kind == KeyKind.PRESENCE);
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
      case INLINE -> new Selected(key.alias, self.apply(child.pkColumns.get(key.position)), false);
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
                      field -> field.getName().equals(key.origin.identityTargets.get(key.position)))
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
   * What a rider adds at a node: from its own row, itself, the value of each measure and whether it
   * has one; from the relation below, the sums that relation holds, or none where it is absent.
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
                .getCastTypeName(plan.jooq.configuration())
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
      String rows =
          placeholder(selectedRootsQuery(plan.jooq, plan.rootRows(plan.rootFilter, this)));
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
            plan.jooq.renderInlined(subQuery),
            sql -> {
              String created = "path_set_" + pathSetNames.size();
              ctes.put(
                  created, quoted(created) + " as materialized (" + placeholder(subQuery) + ")");
              return created;
            });
    return (SelectSelectStep) plan.jooq.select(asterisk()).from(DSL.table(name(cte)));
  }

  /** The rows of a node, with the node's filter, as a FROM item. */
  String nodeRows(Node node) {
    if (node == plan.root && plan.needsSelectedRoots()) {
      return selectedRoots() + " as " + quoted(node.alias);
    }
    if (!node.isFiltered() && !QueryPlan.hasInheritance(node.table)) {
      return quoted(node.table.getSchemaName(), node.table.getTableName())
          + " as "
          + quoted(node.alias);
    }
    return rowTexts.computeIfAbsent(
        node,
        ignored ->
            "("
                + placeholder(plan.jooq.select(asterisk()).from(plan.memberRows(node, this)))
                + ") as "
                + quoted(node.alias));
  }

  String placeholder(QueryPart part) {
    parts.add(part);
    return "{" + (parts.size() - 1) + "}";
  }

  private List<Node> leveledNodes() {
    return plan.nodes.stream()
        .filter(node -> node.level != null && !node.identity.isEmpty())
        .toList();
  }

  private List<String> measureSelects(Node owner, boolean partial) {
    List<String> select = new ArrayList<>();
    for (Measure measure : owner.measures.values()) {
      String value = quoted("d", measure.flatAlias);
      String sum = quoted("d", measure.partialSumAlias);
      String have = quoted("d", measure.partialValueAlias);
      if (!owner.permissions.isExact()) {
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
   * Replaces each term by its ancestor at the node's level, after the relation holds each term once
   * per root. A term above that level stays itself.
   */
  private String toAncestorTerms(String relation, List<Node> leveled) {
    List<String> select = new ArrayList<>();
    StringBuilder joins = new StringBuilder();
    for (Key key : plan.keys) {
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
    return path.contains(node) || plan.implied.contains(node) || !mayBeAbsent(node);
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
            && !node.permissions.isRowLevelRestricted();
    return !always;
  }

  boolean isRead(Node node) {
    return node.splits
        || path.contains(node)
        || plan.implied.contains(node)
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
    if (node == plan.root && unit != plan.root) {
      return joinsOnlyPath(children) && plan.isRefbackChain(unit);
    }
    Set<String> held = new HashSet<>(pinnedColumns(node));
    if (node.parent != null) {
      held.addAll(parentKeyColumns(node));
    }
    if (node == unit || unit.parent == node && unit.access == Access.INLINE) {
      held.addAll(unit.pkColumns);
    }
    for (Key key : plan.keys) {
      if (key.owner == node && key.column != null) {
        held.add(key.column);
      }
    }
    List<String> primary = node.table.getPrimaryKeyFields().stream().map(Field::getName).toList();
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
        && (filter.getOperator() == Operator.EQUALS || filter.getOperator() == Operator.MATCH_ANY);
  }

  /**
   * A composite reference whose only column that is not shared with the node's own key is named by
   * one value of the referenced key: that column is pinned.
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
   * A relation that is grouped after an unnest repeats its rows only once the parent has grouped
   * them: grouping first sorts or hashes rows that a join would have reduced.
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
    return node == plan.root && unit == plan.root && rides.isEmpty() && leveledNodes().isEmpty();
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

  /** An array that is only a dimension: every term once, and one empty term where it has none. */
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
