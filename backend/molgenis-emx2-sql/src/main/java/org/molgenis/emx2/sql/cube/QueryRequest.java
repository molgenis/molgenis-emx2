package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.sql.cube.SqlCubeQuery.AVG_FIELD;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.COUNT_FIELD;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.EXISTS_FIELD;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.PARENT;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.RANGE_FIELD;
import static org.molgenis.emx2.sql.cube.SqlCubeQuery.SUM_FIELD;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.Field;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.molgenis.emx2.sql.cube.SqlCubeQuery.Kind;

/**
 * What the user asked of a cube and whether they may ask it: the tree of nodes, items and keys,
 * built once from the request. Everything else reads the tree and never changes it.
 */
final class QueryRequest {
  private static final int MAX_ALIAS_LENGTH = 40;

  final List<Node> nodes;
  final List<Key> keys = new ArrayList<>();
  final Node root;
  final Filter topFilter;
  final List<Ordering> orderings;
  final boolean pagesInJava;
  private final SqlSchemaMetadata schema;
  private final SqlTableMetadata rootTable;
  private final QueryBean query;
  private final FilterRewriter filters;

  QueryRequest(SqlSchemaMetadata schema, SqlTableMetadata rootTable, QueryBean query) {
    this.schema = schema;
    this.rootTable = rootTable;
    this.query = query;
    this.filters = new FilterRewriter(schema.getJooq());
    Permissions.Touched touched = new Permissions.Touched();
    parseAt(Permissions.Level.VIEWER, touched);
    Parsed parsed = parseAt(touched.level(), touched);
    this.topFilter = parsed.topFilter();
    this.root = parsed.root();
    this.nodes = parsed.nodes();
    assign(root);
    requireExactCountToOrder(touched);
    this.orderings =
        query.getOrderBy().entrySet().stream()
            .map(entry -> ordering(entry.getKey(), entry.getValue()))
            .toList();
    this.pagesInJava = orderings.stream().anyMatch(Ordering::separateCount) || dropsGroups();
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
  enum PartialRole {
    MEMBERS,
    SUM,
    VALUES
  }

  record Partial(String name, PartialRole role, Measure measure) {}

  static final class Measure {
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
    Bins bins;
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
    final Permissions permissions;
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

    Node(
        int index,
        TableMetadata table,
        Column link,
        Node parent,
        Filter filter,
        Permissions permissions) {
      this.index = index;
      this.filter = filter;
      this.permissions = permissions;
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

  /** A required link holds a value only for rows of the table that declares it, not a subclass. */
  static boolean isDeclaredAbove(Node node) {
    return (node.link.isRequired() || node.link.isPrimaryKey())
        && node.parent.table.getColumn(node.link.getName()) != null;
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

  private record Parsed(Filter topFilter, Node root, List<Node> nodes) {}

  /**
   * An orderBy entry, read once; a separate count is that of a counted node other than the root.
   */
  record Ordering(String path, Node node, String leaf, Order order, boolean separateCount) {}

  /**
   * Parses the select and the top filter with every permission no higher than cap. A pass at Viewer
   * finds the lowest level among the tables the query reads, and the lookups it closes; the
   * answering pass needs both before it reads any key.
   */
  private Parsed parseAt(Permissions.Level cap, Permissions.Touched touched) {
    try {
      Permissions rootPermissions = rootPermissions(cap, touched);
      Filter top = filters.resolve(query.getFilter(), rootPermissions);
      List<Node> parsed = new ArrayList<>();
      Node parsedRoot = parse(parsed, rootTable, query.getSelect(), null, null, rootPermissions);
      return new Parsed(top, parsedRoot, parsed);
    } catch (LevelRefusal e) {
      throw new MolgenisException(e.getMessage() + touched.because());
    }
  }

  private void requireExactCountToOrder(Permissions.Touched touched) {
    for (String path : query.getOrderBy().keySet()) {
      if (isCountPath(path) && !orderNode(path).permissions.isExact()) {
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

  private Permissions rootPermissions(Permissions.Level cap, Permissions.Touched touched) {
    Permissions permissions = Permissions.root(schema.getDatabase(), rootTable, cap, touched);
    if (permissions == null) {
      throw new LevelRefusal(
          "Cannot retrieve cube: requires EXISTS permission for table: "
              + rootTable.getTableName());
    }
    if (query.getSearchTerms().length > 0) {
      permissions.readsSearch();
      if (!permissions.isViewer()) {
        throw new LevelRefusal(
            "Cannot search a cube: requires VIEWER permission for table: "
                + rootTable.getTableName());
      }
    }
    return permissions;
  }

  private Node parse(
      List<Node> parsed,
      TableMetadata table,
      SelectColumn select,
      Column link,
      Node parent,
      Permissions permissions) {
    Node node =
        new Node(
            parsed.size(),
            table,
            link,
            parent,
            filters.resolve(select.getFilter(), permissions),
            permissions);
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
        || node.permissions.isRowLevelRestricted()
        || node.isFiltered()
        || node.hasKind(Kind.VALUE)
        || node.hasBin()
        || node.hasKind(Kind.LINK)
        || !node.measures.isEmpty();
  }

  /** The level of an ontology link, which needs an ontology table that names each term's parent. */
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
      if (!node.permissions.canRange()) {
        throw notOffered(node, RANGE_FIELD);
      }
      return Item.of(Kind.RANGE, null);
    }
    if (COUNT_FIELD.equals(sub.getColumn())) {
      if (!node.permissions.canCount()) {
        throw notOffered(node, COUNT_FIELD);
      }
      return Item.of(Kind.COUNT, null);
    }
    if (SUM_FIELD.equals(sub.getColumn()) || AVG_FIELD.equals(sub.getColumn())) {
      if (!node.permissions.canCount()) {
        throw notOffered(node, sub.getColumn());
      }
      return measureItem(node, sub);
    }
    Column column = node.permissions.column(sub.getColumn());
    if (column == null) {
      throw new MolgenisException(
          "Cube failed: column "
              + sub.getColumn()
              + " unknown in table "
              + node.table.getTableName());
    }
    Kind kind = node.permissions.kindAt(column);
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
    Permissions child = node.permissions.child(column);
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
    item.bins = Bins.of(column);
    return item;
  }

  private Item measureItem(Node node, SelectColumn sub) {
    boolean isSum = SUM_FIELD.equals(sub.getColumn());
    for (SelectColumn selected : sub.getSubselect()) {
      Column column = node.permissions.column(selected.getColumn());
      if (column == null || !column.getColumnType().isNumericType()) {
        throw new MolgenisException(
            "Cube failed: "
                + sub.getColumn()
                + " needs a numeric column of table "
                + node.table.getTableName()
                + ", found: "
                + selected.getColumn());
      }
      if (!node.permissions.offersMeasureOf(column)) {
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
    if (!node.permissions.isOpen(column)) {
      throw new LevelRefusal(
          notOfferedMessage(node, column.getName()) + node.permissions.whyClosed());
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

  private void assign(Node node) {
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
        && !node.permissions.isRowLevelRestricted();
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

  /** Below Count a group of fewer than 10 roots is left out, whatever is selected. */
  boolean dropsGroups() {
    return !root.permissions.isExact();
  }

  private Node childNamed(Node node, String name, String path) {
    return node.items.stream()
        .filter(item -> item.child != null && item.column.getName().equals(name))
        .map(item -> item.child)
        .findFirst()
        .orElseThrow(() -> orderError(path));
  }

  static MolgenisException orderError(String path) {
    return new MolgenisException(
        "Cube failed: orderby '" + path + "' must name a selected dimension, label or _count");
  }
}
