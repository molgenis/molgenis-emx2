package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.and;
import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.lateral;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.notExists;
import static org.jooq.impl.DSL.one;
import static org.jooq.impl.DSL.or;
import static org.jooq.impl.DSL.row;
import static org.jooq.impl.DSL.table;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Record1;
import org.jooq.Select;
import org.jooq.SelectConditionStep;
import org.jooq.SelectHavingStep;
import org.jooq.SelectJoinStep;
import org.jooq.impl.DSL;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.sql.SqlCubeQuery.Item;
import org.molgenis.emx2.sql.SqlCubeQuery.Key;
import org.molgenis.emx2.sql.SqlCubeQuery.KeyKind;
import org.molgenis.emx2.sql.SqlCubeQuery.Kind;
import org.molgenis.emx2.sql.SqlCubeQuery.Node;

/**
 * Step 4 of the form, per cell: a cube that counts roots per member of a list below a ref of a
 * list, as the variables of an instrument. Each distinct set of keys that the small side holds is
 * looked up once in the members, with an index range scan, and the counts are mapped back to the
 * rows that hold the set. Every other group, the members without a variable and the roots without a
 * member, is one more branch of the union.
 */
final class SqlCubeCells {
  private static final String SETS = "sets";
  private static final String SETS_SOURCE = "set_source";
  private static final String COVERED = "covered";
  private static final String DIM_PREFIX = "dim_";
  private static final String DIM_ROW = "dim_row";
  private static final String UNCOVERED = "uncovered";
  private static final String CELLS = "cells";
  private static final String DISTINCT_MEMBERS = "distinct_members";
  private static final String REF_ROWS = "ref_rows";
  private static final String CELL_COUNT = "cell_count";
  private static final String SET_PREFIX = "s_";
  private static final String MEMBER_KEYS = "member_keys";
  private static final String MEMBER_KEY = "f";

  /** The columns of the ref's key: as the member holds them, and as the variable's array does. */
  private record KeyColumn(String member, String variable, String referenced, boolean array) {}

  private final DSLContext jooq;
  private final SqlTableMetadata rootTable;
  private final Node root;
  private final List<Key> keys;
  private final Node list;
  private final Node ref;
  private final Node variables;
  private final List<Node> dims;
  private final List<KeyColumn> columns;
  private final boolean rootsSelected;
  private final org.jooq.Table<Record> rootRows;
  private final Function<Node, org.jooq.Table<Record>> memberRows;

  private SqlCubeCells(
      DSLContext jooq,
      SqlTableMetadata rootTable,
      List<Node> nodes,
      List<Key> keys,
      boolean rootsSelected,
      org.jooq.Table<Record> rootRows,
      Function<Node, org.jooq.Table<Record>> memberRows,
      List<Node> lists,
      List<KeyColumn> columns) {
    this.jooq = jooq;
    this.rootTable = rootTable;
    this.root = nodes.get(0);
    this.keys = keys;
    this.list = lists.get(0);
    this.variables = lists.get(1);
    this.ref = variables.parent;
    this.dims = list.items.stream().map(item -> item.child).filter(child -> child != ref).toList();
    this.columns = columns;
    this.rootsSelected = rootsSelected;
    this.rootRows = rootRows;
    this.memberRows = memberRows;
  }

  /**
   * The cube as cells, when its tree is a root with simple dimensions, one list of the root with a
   * ref to the sets and plain ref dimensions, and below that ref the list that holds the sets.
   */
  static SqlCubeCells of(
      DSLContext jooq,
      SqlTableMetadata rootTable,
      List<Node> nodes,
      List<Key> keys,
      boolean rootsSelected,
      org.jooq.Table<Record> rootRows,
      Function<Node, org.jooq.Table<Record>> memberRows) {
    Node root = nodes.get(0);
    List<Node> lists = nodes.stream().filter(Node::isList).toList();
    if (nodes.stream().filter(Node::isMeasured).count() != 1
        || lists.size() != 2
        || !root.measures.isEmpty()
        || nodes.stream().anyMatch(node -> node.level != null)) {
      return null;
    }
    Node list = lists.get(0);
    Node variables = lists.get(1);
    Node ref = variables.parent;
    boolean shape =
        list.parent == root
            && ref.parent == list
            && isRootSegmentPlain(root, list)
            && !ref.isList()
            && !ref.isFiltered()
            && !variables.isFiltered()
            && SqlCubeQuery.isRefbackByRef(list)
            && !rootKeyReferences(rootTable, list).isEmpty()
            && ref.items.size() == 1
            && list.items.stream().allMatch(item -> isMemberDimension(item, ref))
            && variables.hasKind(Kind.LABEL)
            && variables.items.stream().allMatch(item -> item.kind == Kind.LABEL)
            && variables.link.isRefback()
            && variables.link.getRefBackColumn().isRefArray()
            && variables.link.getRefBackColumn().getRefTableName().equals(ref.table.getTableName());
    List<KeyColumn> columns = shape ? keyColumns(ref, variables) : List.of();
    if (columns.isEmpty()) {
      return null;
    }
    return new SqlCubeCells(
        jooq, rootTable, nodes, keys, rootsSelected, rootRows, memberRows, lists, columns);
  }

  /** The root holds, next to the list, values and plain labels of its own row only. */
  private static boolean isRootSegmentPlain(Node root, Node list) {
    return root.items.stream()
        .allMatch(
            item ->
                item.child == list
                    || item.kind == Kind.COUNT
                    || (item.key != null && !item.isArray())
                    || (item.child != null && item.child.access() == SqlCubeQuery.Access.INLINE));
  }

  private static List<Reference> rootKeyReferences(SqlTableMetadata rootTable, Node list) {
    List<Reference> refs = new ArrayList<>();
    for (Field<?> pkField : rootTable.getPrimaryKeyFields()) {
      Optional<Reference> found =
          list.link.getRefBackColumn().getReferences().stream()
              .filter(candidate -> candidate.getReferencedColumnName().equals(pkField.getName()))
              .findFirst();
      if (found.isEmpty()) {
        return List.of();
      }
      refs.add(found.get());
    }
    return refs;
  }

  /**
   * The ref to the sets, or a plain ref the members are also grouped by. A dimension that can be
   * null needs a group of its own that this strategy does not build, so only a required one counts.
   */
  private static boolean isMemberDimension(Item item, Node ref) {
    if (item.kind != Kind.LINK) {
      return false;
    }
    Node child = item.child;
    return child == ref
        || (!child.isList()
            && SqlCubeQuery.isDeclaredAbove(child)
            && !child.isFiltered()
            && !child.joined
            && child.hasKind(Kind.LABEL)
            && child.items.stream().allMatch(inner -> inner.kind == Kind.LABEL));
  }

  /** The columns of the ref's key, when exactly one of them is the array of the variables. */
  private static List<KeyColumn> keyColumns(Node ref, Node variables) {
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

  Node list() {
    return list;
  }

  List<CommonTableExpression<?>> ctes() {
    List<CommonTableExpression<?>> ctes = new ArrayList<>();
    List<Field<?>> setColumns = new ArrayList<>();
    List<Field<?>> covered = new ArrayList<>();
    for (KeyColumn column : columns) {
      Field<Object> variableField = field(name(SETS_SOURCE, column.variable()));
      setColumns.add(variableField.as(column.variable()));
      covered.add(
          (column.array() ? field("unnest({0})", Object.class, variableField) : variableField)
              .as(column.referenced()));
    }
    org.jooq.Table<Record> variableRows = tableWithInheritanceJoin(variables.table).as(SETS_SOURCE);
    ctes.add(name(SETS).asMaterialized(jooq.selectDistinct(setColumns).from(variableRows)));
    ctes.add(name(COVERED).asMaterialized(jooq.selectDistinct(covered).from(variableRows)));
    ctes.add(name(UNCOVERED).asMaterialized(uncoveredSets()));
    if (rootsSelected) {
      ctes.add(
          name(SqlCubeQuery.SELECTED)
              .asMaterialized(SqlCubeQuery.selectedRootsQuery(jooq, rootRows)));
    }
    return ctes;
  }

  /** The rows of the ref that no row holding a set points at, shaped as one more set. */
  private Select<Record> uncoveredSets() {
    List<Field<?>> select = new ArrayList<>();
    List<Field<?>> scalars = new ArrayList<>();
    List<Condition> same = new ArrayList<>();
    for (KeyColumn column : columns) {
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
        .from(tableWithInheritanceJoin(ref.table).as(REF_ROWS))
        .where(notExists(DSL.select(one()).from(table(name(COVERED))).where(and(same))))
        .groupBy(scalars);
  }

  private org.jooq.Table<Record> memberTable() {
    return memberRows.apply(list);
  }

  private Field<Object> memberField(String column) {
    return field(name(list.alias, column));
  }

  private Condition memberOfRoot() {
    return SqlQuery.refJoinCondition(list.link, root.alias, list.alias, UnaryOperator.identity());
  }

  private boolean inRootSegment(Key key) {
    return !SqlCubeQuery.isBelow(key.origin, list);
  }

  private boolean isDimension(Key key) {
    return dims.stream().anyMatch(dim -> SqlCubeQuery.isBelow(key.origin, dim));
  }

  private boolean isPresence(Key key) {
    return key.kind == KeyKind.PRESENCE;
  }

  /** A key of the root segment, read from the root's own row. */
  private Field<?> rootKey(Key key) {
    Field<Object> column =
        switch (key.kind) {
          case VALUE, BIN -> field(name(root.alias, key.item.column.getName()));
          case IDENTITY -> field(name(root.alias, key.origin.pkColumns.get(key.position)));
          case PRESENCE -> throw new IllegalStateException("A root key is never a presence");
        };
    return key.kind == KeyKind.BIN ? key.item.bins.index(column) : column;
  }

  /** The measured table of the root: every group, as one union. */
  org.jooq.Table<Record> measured() {
    Select<Record> all = setGroups(SETS);
    all = all.unionAll(setGroups(UNCOVERED));
    all = all.unionAll(rootsWithMember(true));
    all = all.unionAll(rootsWithMember(false));
    return all.asTable(root.measureAlias());
  }

  /** A shared key column that is also a root key column cannot put one root in two sets. */
  private boolean uncoveredIsOneGroupPerRoot() {
    List<String> rootColumns =
        rootKeyReferences(rootTable, list).stream().map(Reference::getColumnName).toList();
    return columns.stream()
        .allMatch(column -> column.array() || rootColumns.contains(column.member()));
  }

  /** The roots per root dimension and per row that holds a set, from one lookup per set. */
  private Select<Record> setGroups(String setsName) {
    boolean variableRows = SETS.equals(setsName);
    boolean oneSet = variableRows || uncoveredIsOneGroupPerRoot();
    boolean rootJoin = keys.stream().anyMatch(this::inRootSegment) || (rootsSelected && !oneSet);
    boolean semijoin = rootsSelected && !rootJoin;
    boolean countOnly = oneSet && !rootJoin;
    List<Field<?>> cellFields = new ArrayList<>();
    List<Field<?>> cellKeys = new ArrayList<>();
    for (Key key : keys) {
      if (inRootSegment(key)) {
        cellFields.add(rootKey(key).as(key.alias));
        cellKeys.add(rootKey(key));
      }
    }
    List<org.jooq.Table<Record>> dimTables = new ArrayList<>();
    for (int i = 0; i < dims.size(); i++) {
      Node dim = dims.get(i);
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
    for (KeyColumn column : columns) {
      String setColumn = SET_PREFIX + column.variable();
      Field<Object> inSet = field(name(setsName, column.variable()));
      if (variableRows) {
        cellFields.add(inSet.as(setColumn));
        cellKeys.add(inSet);
      }
      sameVariables.add(
          SqlCubeQuery.col(CELLS, setColumn).eq(field(name(variables.alias, column.variable()))));
    }
    if (oneSet && !countOnly) {
      cellFields.add(count().as(CELL_COUNT));
    }
    List<Condition> inMember = new ArrayList<>();
    for (KeyColumn column : columns) {
      Field<Object> inSet = field(name(setsName, column.variable()));
      inMember.add(
          column.array()
              ? condition("{0} = any({1})", memberField(column.member()), inSet)
              : memberField(column.member()).eq(inSet));
    }
    List<Field<?>> rootKeyFields = new ArrayList<>();
    List<Condition> sameRoot = new ArrayList<>();
    List<Reference> rootRefs = rootKeyReferences(rootTable, list);
    for (int i = 0; i < rootRefs.size(); i++) {
      rootKeyFields.add(memberField(rootRefs.get(i).getColumnName()).as(MEMBER_KEY + i));
      sameRoot.add(
          field(name(root.alias, rootRefs.get(i).getReferencedColumnName()))
              .eq(SqlCubeQuery.col(MEMBER_KEYS, MEMBER_KEY + i)));
    }
    for (Reference rootRef : rootRefs) {
      inMember.add(memberField(rootRef.getColumnName()).isNotNull());
    }
    if (semijoin) {
      inMember.add(memberKeysIn());
    }
    for (int i = 0; i < dims.size(); i++) {
      for (Reference dimRef : dims.get(i).link.getReferences()) {
        inMember.add(
            memberField(dimRef.getColumnName())
                .eq(field(name(DIM_PREFIX + i, dimRef.getReferencedColumnName()))));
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
      cellFields.add(SqlCubeQuery.col(MEMBER_KEYS, CELL_COUNT).as(CELL_COUNT));
    }
    if (!oneSet) {
      for (int i = 0; i < rootRefs.size(); i++) {
        cellFields.add(SqlCubeQuery.col(MEMBER_KEYS, MEMBER_KEY + i).as(MEMBER_KEY + i));
        cellKeys.add(SqlCubeQuery.col(MEMBER_KEYS, MEMBER_KEY + i));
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
      cellRows = cellRows.join(rootSource()).on(and(sameRoot));
    }
    Select<Record> cellSelect = cellRows;
    if (countOnly) {
      cellSelect = cellRows.where(SqlCubeQuery.col(MEMBER_KEYS, CELL_COUNT).gt(0L));
    } else if (oneSet) {
      cellSelect = cellRows.groupBy(cellKeys).having(count().gt(0));
    }
    org.jooq.Table<Record> cells = cellSelect.asTable(CELLS);
    List<Field<?>> out = new ArrayList<>();
    for (Key key : keys) {
      out.add(setGroupKey(key, variableRows).as(key.alias));
    }
    if (variableRows) {
      out.add(SqlCubeQuery.col(CELLS, CELL_COUNT).as(root.countAlias()));
      return jooq.select(out)
          .from(cells)
          .join(tableWithInheritanceJoin(variables.table).as(variables.alias))
          .on(and(sameVariables));
    }
    out.add(
        (oneSet
                ? field("cast(sum({0}) as bigint)", Long.class, SqlCubeQuery.col(CELLS, CELL_COUNT))
                : count())
            .as(root.countAlias()));
    List<Field<?>> rootKeys = new ArrayList<>();
    keys.stream()
        .filter(key -> inRootSegment(key) || isDimension(key))
        .forEach(key -> rootKeys.add(SqlCubeQuery.col(CELLS, key.alias)));
    SelectHavingStep<Record> merged = jooq.select(out).from(cells).groupBy(rootKeys);
    return rootKeys.isEmpty() ? merged.having(count().gt(0)) : merged;
  }

  /**
   * True when the list's member belongs to a selected root. Over the roots computed once, the
   * {@code is true} keeps Postgres from turning the test into a join, which would build the
   * selection again for every lookup.
   */
  private Condition memberKeysIn() {
    Field<?>[] memberKeys =
        rootKeyReferences(rootTable, list).stream()
            .map(r -> field(name(list.alias, r.getColumnName())))
            .toArray(Field[]::new);
    Field<?>[] selectedKeys =
        rootKeyReferences(rootTable, list).stream()
            .map(r -> field(name(SqlCubeQuery.SELECTED, r.getReferencedColumnName())))
            .toArray(Field[]::new);
    return condition(
        "({0}) is true",
        row(memberKeys).in(jooq.select(selectedKeys).from(table(name(SqlCubeQuery.SELECTED)))));
  }

  /**
   * The root key fields that can differ between the members of one set. A root key column that
   * equals a scalar column of the set is the same for all of them, and a smaller key hashes faster.
   */
  private List<Field<?>> varyingKeys(List<Reference> rootRefs, List<Field<?>> keyFields) {
    List<Field<?>> varying = new ArrayList<>();
    for (int i = 0; i < rootRefs.size(); i++) {
      String column = rootRefs.get(i).getColumnName();
      if (columns.stream().noneMatch(set -> !set.array() && set.member().equals(column))) {
        varying.add(keyFields.get(i));
      }
    }
    return varying.isEmpty() ? keyFields : varying;
  }

  /** The selected roots when the cube has a top filter, computed once; else the root table. */
  private org.jooq.Table<Record> rootSource() {
    return rootsSelected ? table(name(SqlCubeQuery.SELECTED)).as(root.alias) : rootRows;
  }

  /**
   * The rows of a dimension table that some member in scope points at. A row nobody points at gives
   * an empty cell, and each empty cell still costs a lookup.
   */
  private org.jooq.Table<Record> dimRowsWithMember(Node dim, String dimAlias) {
    List<Condition> pointedAt = new ArrayList<>();
    for (Reference dimRef : dim.link.getReferences()) {
      pointedAt.add(
          memberField(dimRef.getColumnName())
              .eq(field(name(DIM_ROW, dimRef.getReferencedColumnName()))));
    }
    Select<Record1<Integer>> member =
        DSL.select(one()).from(memberTable()).where(and(pointedAt)).limit(1);
    return jooq.select(asterisk())
        .from(tableWithInheritanceJoin(dim.table).as(DIM_ROW))
        .where(field(member).isNotNull())
        .asTable(dimAlias);
  }

  private String dimTarget(Node dim, String memberColumn) {
    for (Reference dimRef : dim.link.getReferences()) {
      if (dimRef.getColumnName().equals(memberColumn)) {
        return dimRef.getReferencedColumnName();
      }
    }
    throw new IllegalStateException("Cube dimension column " + memberColumn + " has no target");
  }

  private Field<?> setGroupKey(Key key, boolean variableRows) {
    if (inRootSegment(key) || isDimension(key)) {
      return SqlCubeQuery.col(CELLS, key.alias);
    }
    if (key.origin != variables) {
      return inline(true);
    }
    if (variableRows) {
      return field(name(variables.alias, variables.pkColumns.get(key.position)));
    }
    return isPresence(key) ? inline(false) : inline((Object) null);
  }

  /** The roots with a member that has, or lacks, a ref row, and no row that holds a set. */
  private Select<Record> rootsWithMember(boolean memberPresent) {
    if (memberPresent && !dims.isEmpty()) {
      return rootsWithNullMemberPerDimension();
    }
    List<Field<?>> select = new ArrayList<>();
    List<Field<?>> group = new ArrayList<>();
    for (Key key : keys) {
      if (inRootSegment(key)) {
        select.add(rootKey(key).as(key.alias));
        group.add(rootKey(key));
      } else if (key.origin == variables || isDimension(key)) {
        select.add((isPresence(key) ? inline(false) : inline((Object) null)).as(key.alias));
      } else {
        select.add(inline(key.origin == list && memberPresent).as(key.alias));
      }
    }
    select.add(count().as(root.countAlias()));
    SelectConditionStep<Record> arm =
        jooq.select(select).from(rootSource()).where(memberCondition(memberPresent));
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
        inner.add(rootKey(key).as(key.alias));
        select.add(SqlCubeQuery.col(CELLS, key.alias).as(key.alias));
        group.add(SqlCubeQuery.col(CELLS, key.alias));
      } else if (isDimension(key)) {
        inner.add(memberField(key.column).as(key.alias));
        select.add(SqlCubeQuery.col(CELLS, key.alias).as(key.alias));
        group.add(SqlCubeQuery.col(CELLS, key.alias));
      } else if (key.origin == variables) {
        select.add((isPresence(key) ? inline(false) : inline((Object) null)).as(key.alias));
      } else {
        select.add(inline(key.origin == list).as(key.alias));
      }
    }
    for (Reference rootRef : rootKeyReferences(rootTable, list)) {
      inner.add(memberField(rootRef.getColumnName()).as(MEMBER_KEY + next));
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
      return jooq.selectDistinct(inner)
          .from(rootSource())
          .join(memberTable())
          .on(memberOfRoot())
          .where(or(absent));
    }
    List<Condition> where = new ArrayList<>();
    where.add(or(absent));
    for (Reference rootRef : rootKeyReferences(rootTable, list)) {
      where.add(memberField(rootRef.getColumnName()).isNotNull());
    }
    if (rootsSelected) {
      where.add(memberKeysIn());
    }
    return jooq.selectDistinct(inner).from(memberTable()).where(where);
  }

  /**
   * One condition per ref column that is not also a root key column: a member of a root never lacks
   * the root key, and a plain {@code or} with it could not use an index.
   */
  private List<Condition> refColumnsAbsent() {
    List<String> rootColumns =
        rootKeyReferences(rootTable, list).stream().map(Reference::getColumnName).toList();
    return columns.stream()
        .filter(column -> !rootColumns.contains(column.member()))
        .map(column -> memberField(column.member()).isNull())
        .toList();
  }

  private Condition memberCondition(boolean memberPresent) {
    Condition filter = memberPresent ? or(refColumnsAbsent()) : DSL.trueCondition();
    Select<?> inScope = DSL.select(one()).from(memberTable()).where(and(memberOfRoot(), filter));
    return memberPresent ? exists(inScope) : notExists(inScope);
  }

  /** Names the list and its ref column for the index advice. */
  String refName() {
    return ref.link.getName();
  }
}
