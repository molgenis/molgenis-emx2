package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.selectDistinct;
import static org.molgenis.emx2.sql.SqlQuery.UNNEST_0;
import static org.molgenis.emx2.sql.groupby.GroupByAggregateFunction.AVG;
import static org.molgenis.emx2.sql.groupby.GroupByAggregateFunction.COUNT;
import static org.molgenis.emx2.sql.groupby.GroupByAggregateFunction.EXISTS;
import static org.molgenis.emx2.sql.groupby.GroupByAggregateFunction.MAX;
import static org.molgenis.emx2.sql.groupby.GroupByAggregateFunction.MIN;
import static org.molgenis.emx2.sql.groupby.GroupByAggregateFunction.RANGE;
import static org.molgenis.emx2.sql.groupby.GroupByAggregateFunction.SUM;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkBreaksPermitted;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkFilterPermitted;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkSearchPermitted;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkSelectPermitted;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkUsePermitted;
import static org.molgenis.emx2.sql.groupby.GroupByPermissions.checkViewPermitted;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;

class GroupBySelection {

  private static final String BY = "_by";

  private final GroupByAliases aliases = new GroupByAliases();
  private final GroupBySelectedTable base;
  private final Query query;
  private final Map<GroupBySelected, Order> orderBy = new LinkedHashMap<>();

  GroupBySelection(TableMetadata table, Query query) {
    this.query = requireNonNull(query);
    if (query.getSearchTerms().length > 0) {
      checkSearchPermitted(table);
    }
    this.base = createSelectedTable(null, null, table, query.getSelect(), query.getFilter());
    base.withAllLinkedTables().forEach(this::applyRoles);
    query.getOrderBy().forEach((path, order) -> orderBy.put(getOrderField(path), order));
  }

  /**
   * The weakest role on the tables that a count depends on decides how the user sees it: the tables
   * on the path to the count, and all tables that form groups.
   */
  private void applyRoles(GroupBySelectedTable table) {
    Set<TableMetadata> usedTables = new LinkedHashSet<>();
    for (GroupBySelectedTable used : base.withAllReadTables()) {
      if (used.isOnPathTo(table) || used.hasDimensions()) {
        usedTables.addAll(used.usedTables());
      }
    }
    if (table.hasRowCount()) {
      usedTables.forEach(GroupByPermissions::checkCountPermitted);
    }
    if (table.hasNumbers()) {
      checkNumbersPermitted(table, usedTables);
    }
    if (usedTables.stream().anyMatch(GroupByPermissions::hasRoundedCounts)) {
      table.roundRowCounts();
    }
  }

  /** An exact sum per group of a table with rounded counts would give those counts away. */
  private void checkNumbersPermitted(GroupBySelectedTable table, Set<TableMetadata> usedTables) {
    for (GroupBySelectedTable linked = table;
        !linked.isBase() && !linked.parent().isBase();
        linked = linked.parent()) {
      checkViewPermitted(linked.parent().metadata(), linked.parentLinkColumn());
    }
    usedTables.forEach(GroupByPermissions::checkExactCountPermitted);
  }

  GroupBySelectedTable base() {
    return base;
  }

  String[] searchTerms() {
    return query.getSearchTerms();
  }

  Map<GroupBySelected, Order> orderBy() {
    return orderBy;
  }

  int limit() {
    return query.getSelect().getLimit();
  }

  int offset() {
    return query.getSelect().getOffset();
  }

  GroupByAliases aliases() {
    return aliases;
  }

  private GroupBySelectedTable createSelectedTable(
      GroupBySelectedTable parent,
      Column parentLinkColumn,
      TableMetadata metadata,
      SelectColumn select,
      Filter filter) {
    GroupBySelectedTable table =
        createTable(
            makePathName(parent, metadata, select),
            parent,
            parentLinkColumn,
            metadata,
            filter,
            selectsOnlyLabelsAndAggregates(metadata, select));
    if (select.getSubselect().isEmpty()) {
      throw new MolgenisException(
          "Select at least one field of '" + select.getResultKey() + "' in the grouped count");
    }
    for (SelectColumn field : select.getSubselect()) {
      table.addField(getFieldName(metadata, field), createSelectedField(table, field));
    }
    if (select.getLevel() != null) {
      checkSelectsNoDimension(table);
      setLevel(table, select.getLevel());
    }
    if (table.fields().values().stream().anyMatch(GroupBySelectedLabel.class::isInstance)) {
      groupByPrimaryKey(table);
    }
    return table;
  }

  private GroupBySelectedTable createTable(
      String name,
      @Nullable GroupBySelectedTable parent,
      @Nullable Column parentLinkColumn,
      TableMetadata metadata,
      Filter filter,
      boolean groupsOnlyByKey) {
    checkUsePermitted(metadata);
    checkHasPrimaryKey(metadata);
    checkFilterPermitted(metadata, filter);
    Name alias = aliases.makeTableAlias(name);
    GroupBySqlUnnestedArray unnestedArray =
        groupsOnlyByKey && canUnnestWithoutCte(parent, parentLinkColumn, filter)
            ? new GroupBySqlUnnestedArray(
                parent.sourceField(parentLinkColumn.getReferences().getFirst().getColumnName()),
                aliases.makeTableAlias(alias.last() + "_elements"))
            : null;
    return new GroupBySelectedTable(
        alias, parent, parentLinkColumn, unnestedArray, metadata, filter, aliases);
  }

  private void setLevel(GroupBySelectedTable table, int level) {
    table.setLevel(createAncestors(table.name(), table.metadata(), level, null));
  }

  private GroupByOntologyLevel createAncestors(
      String name, TableMetadata ontology, @Nullable Integer level, @Nullable String childrenOf) {
    return new GroupByOntologyLevel(
        aliases.makeTableAlias(name + "_ancestors"), ontology, level, childrenOf);
  }

  /**
   * An array of refs needs no CTE when each element that the user sees gives its own group: labels
   * group by the key of the linked row. A hidden or filtered element would give an empty group.
   */
  private static boolean canUnnestWithoutCte(
      @Nullable GroupBySelectedTable parent, @Nullable Column link, Filter filter) {
    return parent != null
        && link != null
        && link.isRefArray()
        && link.getReferences().size() == 1
        && filter.getSubfilters().isEmpty()
        && (parent.isBase() || parent.isList())
        && !GroupByPermissions.isRowLevelRestricted(link.getRefTable());
  }

  private static boolean selectsOnlyLabelsAndAggregates(TableMetadata table, SelectColumn select) {
    return select.getLevel() == null
        && select.getSubselect().stream().allMatch(field -> isLabelOrAggregate(table, field));
  }

  private static boolean isLabelOrAggregate(TableMetadata table, SelectColumn field) {
    Column column = table.getColumnByNameIncludingSubclasses(field.getColumn());
    return column == null
        ? !BY.equals(field.getColumn())
        : GroupByFieldType.of(table, false, column) == GroupByFieldType.LABEL;
  }

  private static String makePathName(
      GroupBySelectedTable parent, TableMetadata metadata, SelectColumn select) {
    if (parent == null) {
      return metadata.getTableName();
    }
    return parent.isBase() ? select.getResultKey() : parent.name() + "_" + select.getResultKey();
  }

  private static String getFieldName(TableMetadata table, SelectColumn select) {
    if (select.getAlias() != null) {
      return select.getAlias();
    }
    Column column = table.getColumnByNameIncludingSubclasses(select.getColumn());
    return column == null ? select.getColumn() : column.getIdentifier();
  }

  private void groupByPrimaryKey(GroupBySelectedTable table) {
    List<Field<?>> keys = table.metadata().getPrimaryKeyFields();
    for (Field<?> key : keys) {
      String link = table.parentLinkColumn().getName();
      String name = keys.size() == 1 ? link : link + "." + key.getName();
      Field<Object> value = table.sourceField(key.getName());
      if (table.level() != null) {
        value = table.level().ancestorOf(value);
      }
      table.addLabelKey(new GroupByColumn(aliases.makeColumnAlias(name), table, value));
    }
  }

  private GroupBySelected createSelectedField(GroupBySelectedTable table, SelectColumn select) {
    return switch (select.getColumn()) {
      case "_exists" -> table.rowCount(EXISTS);
      case "_count" -> table.rowCount(COUNT);
      case "_range" -> table.rowCount(RANGE);
      case "_sum" -> createSelectedColumnAggregate(table, SUM, select);
      case "_avg" -> createSelectedColumnAggregate(table, AVG, select);
      case "_min" -> createSelectedColumnAggregate(table, MIN, select);
      case "_max" -> createSelectedColumnAggregate(table, MAX, select);
      case BY -> createPathDimension(table, select);
      default -> createSelectedColumn(table, select);
    };
  }

  private GroupBySelectedColumnAggregate createSelectedColumnAggregate(
      GroupBySelectedTable table, GroupByAggregateFunction function, SelectColumn select) {
    Map<String, GroupBySelectedAggregate> result = new LinkedHashMap<>();
    for (SelectColumn selected : select.getSubselect()) {
      Column column = getColumn(table.metadata(), selected.getColumn());
      checkViewPermitted(table.metadata(), column);
      if (!column.getColumnType().isNumericType()) {
        throw new MolgenisException(
            describe(column)
                + " is not a number, so a grouped count has no %s of it"
                    .formatted(select.getColumn()));
      }
      GroupByColumn number = table.findOrAddNumberColumn(column.getName());
      Name alias =
          aliases.makeColumnAlias(number.alias().last() + "_" + function.name().toLowerCase());
      result.put(
          getFieldName(table.metadata(), selected),
          new GroupBySelectedAggregate(alias, function, number, alias));
    }
    return new GroupBySelectedColumnAggregate(result);
  }

  private GroupBySelected createSelectedColumn(GroupBySelectedTable table, SelectColumn select) {
    Column column = getColumn(table.metadata(), select.getColumn());
    if (select.getLevel() != null) {
      checkLevel(column, select.getLevel());
    }
    GroupByFieldType type = GroupByFieldType.of(table.metadata(), table.isBase(), column);
    if (type != GroupByFieldType.NONE) {
      checkSelectPermitted(table.metadata(), table.isBase(), column);
    }
    return switch (type) {
      case LINK ->
          createSelectedTable(table, column, column.getRefTable(), select, select.getFilter());
      case VALUE, BIN -> createSelectedDimension(table, column);
      case LABEL -> createSelectedLabel(table, column);
      case NONE -> throw new MolgenisException(refusalAsDimension(column));
    };
  }

  private static String refusalAsDimension(Column column) {
    return describe(column) + " cannot be a dimension" + adviceForDimension(column);
  }

  private static String adviceForDimension(Column column) {
    if (column.getColumnType().isStringyType()) {
      return ". Use an ontology or an enum";
    }
    boolean canHaveGroupBreaks =
        column.getColumnType().isNumericType() || GroupBreaks.isPeriod(column.getColumnType());
    return canHaveGroupBreaks ? " without 'groupBreaks'" : "";
  }

  private GroupBySelectedLabel createSelectedLabel(GroupBySelectedTable table, Column column) {
    return new GroupBySelectedLabel(
        new GroupByColumn(
            aliases.makeColumnAlias(column.getName()), table, table.sourceField(column.getName())));
  }

  private GroupBySelectedDimension createSelectedDimension(
      GroupBySelectedTable table, Column column) {
    return createSelectedDimension(table, column, findBreaks(column, null));
  }

  private GroupBySelectedDimension createSelectedDimension(
      GroupBySelectedTable table, Column column, @Nullable GroupBreaks breaks) {
    boolean isArray = column.getColumnType().isArray();
    Field<Object> value = table.sourceField(column.getName());
    if (isArray) {
      value = field(UNNEST_0, Object.class, value);
    }
    if (breaks != null) {
      value = breaks.binNumber(value).coerce(Object.class);
    }
    Table<?> elements = null;
    if (isArray) {
      Name elementsAlias = aliases.makeTableAlias(table.name() + "_" + column.getName());
      elements = selectDistinct(value.as(column.getName())).asTable(elementsAlias);
      value = field(elementsAlias.append(column.getName()));
    }
    return new GroupBySelectedDimension(
        new GroupByColumn(aliases.makeColumnAlias(column.getName()), table, value),
        column.getName(),
        breaks,
        elements);
  }

  private GroupBySelectedPathDimension createPathDimension(
      GroupBySelectedTable table, SelectColumn select) {
    if (select.getPaths().isEmpty()) {
      throw new MolgenisException("'_by' needs at least one path");
    }
    String name = makePathName(table, table.metadata(), select);
    List<GroupByPath> paths =
        select.getPaths().stream().map(path -> GroupByPath.of(table.metadata(), path)).toList();
    paths.forEach(path -> checkSameEnd(paths.getFirst(), path, select.getBreaks() == null));
    Column end = paths.getFirst().end();
    List<GroupBySelectedPath> selected =
        paths.stream().map(path -> createSelectedPath(table, name, path, select)).toList();
    boolean countsParents = selected.stream().anyMatch(GroupBySelectedPath::countsParents);
    GroupBreaks breaks = end.isReference() ? null : findBreaks(end, select.getBreaks());
    NamedGroups groups = createNamedGroups(select, end, breaks);
    GroupByOntologyLevel parents =
        countsParents
            ? createAncestors(
                name + "_parents", end.getRefTable(), select.getLevel(), select.getParent())
            : null;
    Name pairs = null;
    List<GroupByColumn> columns = selected.getFirst().values();
    if (selected.size() > 1 || !selected.getFirst().hasOneValuePerRow() || parents != null) {
      pairs = aliases.makeTableAlias(name);
      columns = createPairColumns(table, name, pairs, columns.size(), groups);
    } else if (groups != null) {
      columns = createGroupColumns(name, columns, groups);
    }
    GroupBySelectedPathDimension.Label label =
        end.isReference() ? createLabelOfPathEnd(name, end.getRefTable()) : null;
    return new GroupBySelectedPathDimension(
        pairs,
        groups,
        columns,
        selected,
        breaks,
        label,
        parents,
        createTermFields(
            name,
            select,
            label != null && label.metadata().getTableType() == TableType.ONTOLOGIES));
  }

  private Map<String, Name> createTermFields(String name, SelectColumn select, boolean isTerm) {
    Map<String, Name> result = new LinkedHashMap<>();
    for (String field : List.of(GroupByOntologyLevel.PARENT, GroupByOntologyLevel.DEFINITION)) {
      if (select.has(field)) {
        result.put(field, isTerm ? aliases.makeColumnAlias(name + "_" + field) : null);
      }
    }
    return result;
  }

  @Nullable
  private static GroupBreaks findBreaks(Column column, @Nullable String[] breaks) {
    if (breaks != null) {
      return GroupBreaks.of("breaks", breaks, column.getColumnType());
    }
    return GroupBreaks.hasBreaks(column) ? GroupBreaks.of(column) : null;
  }

  @Nullable
  private static NamedGroups createNamedGroups(
      SelectColumn select, Column end, @Nullable GroupBreaks breaks) {
    if (select.getGroups().isEmpty()) {
      return null;
    }
    return new NamedGroups(
        select.getGroups(),
        value -> breaks == null ? value : String.valueOf(getBinNumber(end, breaks, value)));
  }

  private static int getBinNumber(Column column, GroupBreaks breaks, String name) {
    GroupByBin bin = GroupByBin.of(column, name);
    Integer result = breaks.findBinNumber(bin.lowerBound(), bin.upperBound());
    if (result == null) {
      throw new MolgenisException(
          "'%s' in 'groups' is not one of the bins of column '%s'"
              .formatted(name, column.getName()));
    }
    return result;
  }

  /** For one path with one value per row, where each row itself tells its group. */
  private List<GroupByColumn> createGroupColumns(
      String name, List<GroupByColumn> values, NamedGroups groups) {
    List<Field<Object>> fields = values.stream().map(GroupByColumn::sourceField).toList();
    Field<Integer> number = groups.numberOf(fields);
    number = groups.orNumberWithoutValue(number, fields.getFirst().isNull());
    GroupBySelectedTable end = values.getFirst().table();
    List<GroupByColumn> result = new ArrayList<>();
    result.add(createColumn(name, end, number));
    groups.partsOutsideGroups(fields).forEach(part -> result.add(createColumn(name, end, part)));
    return result;
  }

  private GroupByColumn createColumn(String name, GroupBySelectedTable table, Field<?> field) {
    return new GroupByColumn(aliases.makeColumnAlias(name), table, field.coerce(Object.class));
  }

  private List<GroupByColumn> createPairColumns(
      GroupBySelectedTable table, String name, Name pairs, int size, @Nullable NamedGroups groups) {
    List<GroupByColumn> values = new ArrayList<>();
    for (int i = 0; i < size; i++) {
      Name alias = aliases.makeColumnAlias(name);
      values.add(new GroupByColumn(alias, table, field(pairs.append(alias))));
    }
    if (groups == null) {
      return values;
    }
    Name alias = aliases.makeColumnAlias(name + "_group");
    Field<Integer> number = field(pairs.append(alias), Integer.class);
    Condition hasNoValue = values.getFirst().sourceField().isNull();
    number = groups.orNumberWithoutValue(number, number.isNull().and(hasNoValue));
    List<GroupByColumn> result = new ArrayList<>();
    result.add(new GroupByColumn(alias, table, number.coerce(Object.class)));
    result.addAll(values);
    return result;
  }

  private GroupBySelectedPath createSelectedPath(
      GroupBySelectedTable table, String name, GroupByPath path, SelectColumn select) {
    Column end = path.end();
    Integer level = select.getLevel();
    if (level != null) {
      checkLevel(end, level);
    }
    if (select.getParent() != null) {
      checkParent(end, level);
    }
    boolean countsParents =
        (select.isIncludingParents() || select.getParent() != null) && hasParents(end);
    List<Column> links = path.links();
    Collection<Filter> conditions = table.filter().getSubfilters();
    GroupBySelectedTable first = null;
    GroupBySelectedTable last = table;
    String tableName = name;
    for (int i = 0; i < links.size(); i++) {
      Column link = links.get(i);
      boolean isEnd = end.isReference() && i == links.size() - 1;
      conditions = isEnd ? List.of() : findConditionsOnLink(conditions, link);
      checkSelectPermitted(last.metadata(), last.isBase(), link);
      tableName = tableName + "_" + link.getName();
      boolean groupsOnlyByKey = isEnd && (level == null || countsParents);
      GroupBySelectedTable next =
          createTable(
              tableName,
              last,
              link,
              link.getRefTable(),
              FilterBean.and(List.copyOf(conditions)),
              groupsOnlyByKey);
      if (first == null) {
        first = next;
      } else {
        last.addField(link.getIdentifier(), next);
      }
      last = next;
    }
    if (end.isReference()) {
      if (select.getBreaks() != null) {
        throw new MolgenisException(
            path + ": 'breaks' needs a column with a number, a date or a period");
      }
      // with the parents, the parents CTE applies the level
      if (level != null && !countsParents) {
        setLevel(last, level);
      }
      groupByPrimaryKey(last);
      return new GroupBySelectedPath(first, null, last.labelKey(), countsParents);
    }
    GroupBySelectedDimension dimension = createDimensionAtPathEnd(last, path, select.getBreaks());
    if (first == null) {
      return new GroupBySelectedPath(null, dimension, List.of(dimension.column()), false);
    }
    last.addField(end.getIdentifier(), dimension);
    return new GroupBySelectedPath(first, null, List.of(dimension.column()), false);
  }

  /**
   * The conditions directly under the link. One inside an {@code _and} or {@code _or} can be about
   * another linked row, so it only selects rows of the table before the link.
   */
  private static List<Filter> findConditionsOnLink(Collection<Filter> conditions, Column link) {
    return conditions.stream()
        .filter(condition -> link.getName().equals(condition.getColumn()))
        .flatMap(condition -> condition.getSubfilters().stream())
        .toList();
  }

  private GroupBySelectedDimension createDimensionAtPathEnd(
      GroupBySelectedTable table, GroupByPath path, @Nullable String[] ownBreaks) {
    Column column = path.end();
    if (ownBreaks != null) {
      GroupBreaks breaks = findBreaks(column, ownBreaks);
      checkBreaksPermitted(table.metadata(), table.isBase(), column, breaks);
      return createSelectedDimension(table, column, breaks);
    }
    GroupByFieldType type = GroupByFieldType.of(table.metadata(), table.isBase(), column);
    if (type != GroupByFieldType.VALUE && type != GroupByFieldType.BIN) {
      throw new MolgenisException(path + ": " + refusalAsDimension(column));
    }
    checkSelectPermitted(table.metadata(), table.isBase(), column);
    return createSelectedDimension(table, column);
  }

  /** The label of an ontology term, or else the name of the row. */
  private GroupBySelectedPathDimension.Label createLabelOfPathEnd(
      String name, TableMetadata table) {
    List<Column> keys = table.getPrimaryKeyColumns();
    keys.forEach(key -> checkViewPermitted(table, key));
    keys.stream().filter(Column::isReference).forEach(GroupByPermissions::checkViewLinkPermitted);
    boolean isOntology = table.getTableType() == TableType.ONTOLOGIES;
    Column label = table.getColumn(isOntology ? "label" : "name");
    if (label == null || !label.getColumnType().isStringyType() || keys.equals(List.of(label))) {
      return null;
    }
    checkViewPermitted(table, label);
    return new GroupBySelectedPathDimension.Label(
        table,
        aliases.makeTableAlias(name + "_labels"),
        label.getName(),
        aliases.makeColumnAlias(name + "_label"));
  }

  private static void checkSameEnd(GroupByPath first, GroupByPath other, boolean usesGroupBreaks) {
    Column end = first.end();
    Column otherEnd = other.end();
    boolean isSame =
        end.isReference() && otherEnd.isReference()
            ? isSameTable(end.getRefTable(), otherEnd.getRefTable())
            : typeOfElement(end).equals(typeOfElement(otherEnd));
    if (!isSame) {
      throw new MolgenisException(
          "Paths '%s' and '%s' of one '_by' must end at the same table, or at columns of the same type"
              .formatted(first, other));
    }
    if (usesGroupBreaks && !Arrays.equals(end.getGroupBreaks(), otherEnd.getGroupBreaks())) {
      throw new MolgenisException(
          "Paths '%s' and '%s' of one '_by' must end at columns with the same 'groupBreaks'"
              .formatted(first, other));
    }
  }

  private static boolean isSameTable(TableMetadata table, TableMetadata other) {
    return table.getTableName().equals(other.getTableName())
        && table.getSchemaName().equals(other.getSchemaName());
  }

  private static String typeOfElement(Column column) {
    return column.getColumnType().getBaseType().name().replace("_ARRAY", "");
  }

  private static void checkLevel(Column column, int level) {
    checkHasParents("level", column);
    if (level < 1) {
      throw new MolgenisException("'level' must be 1 or higher, not " + level);
    }
  }

  private static void checkParent(Column column, @Nullable Integer level) {
    checkHasParents("parent", column);
    if (level != null) {
      throw new MolgenisException(
          "One '_by' takes 'parent' or 'level', not both: 'parent' counts one level below a term");
    }
  }

  private static void checkHasParents(String argument, Column column) {
    if (!column.isOntology()) {
      throw new MolgenisException(
          "'%s' needs an ontology. %s is not one".formatted(argument, describe(column)));
    }
    if (!hasParents(column)) {
      throw new MolgenisException(
          "'%s' needs table '%s' to have a parent column"
              .formatted(argument, column.getRefTableName()));
    }
  }

  private static boolean hasParents(Column column) {
    return column.isOntology()
        && column.getRefTable().getColumn(GroupByOntologyLevel.PARENT) != null;
  }

  private static void checkSelectsNoDimension(GroupBySelectedTable table) {
    for (GroupBySelected field : table.fields().values()) {
      if (field instanceof GroupBySelectedDimension
          || field instanceof GroupBySelectedPathDimension
          || field instanceof GroupBySelectedTable) {
        throw new MolgenisException(
            "With 'level', select only labels and aggregates of '" + table.name() + "'");
      }
    }
  }

  private static String describe(Column column) {
    return "Column '" + column.getName() + "' of table '" + column.getTableName() + "'";
  }

  @Nullable
  private GroupBySelected findFieldAt(String path) {
    GroupBySelected field = base;
    for (String fieldName : path.split("\\.")) {
      field = field instanceof GroupBySelectedTable table ? table.fields().get(fieldName) : null;
    }
    return field;
  }

  private GroupBySelected getOrderField(String path) {
    GroupBySelected field = findFieldAt(path);
    if (field instanceof GroupBySelectedPathDimension) {
      throw new MolgenisException(
          "orderby cannot sort '" + path + "', because a '_by' has a fixed order");
    }
    if (field == null
        || field instanceof GroupBySelectedTable
        || field instanceof GroupBySelectedColumnAggregate) {
      throw new MolgenisException(
          "orderby '"
              + path
              + "' is not a count, dimension or label that the grouped count selects");
    }
    return field;
  }

  private static Column getColumn(TableMetadata table, String name) {
    Column column = table.getColumnByNameIncludingSubclasses(name);
    if (column == null) {
      throw new MolgenisException(
          "Column '" + name + "' is unknown in table '" + table.getTableName() + "'");
    }
    return column;
  }

  private static void checkHasPrimaryKey(TableMetadata table) {
    if (table.getPrimaryKeyFields().isEmpty()) {
      throw new MolgenisException(
          "A grouped count needs a primary key on table '" + table.getTableName() + "'");
    }
  }
}
