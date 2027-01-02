package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.trueCondition;
import static org.jooq.impl.DSL.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nullable;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.TableMetadata;

final class GroupBySelectedTable implements GroupBySelected {

  private final Name alias;
  private final GroupBySelectedTable parent;
  private final Column parentLinkColumn;
  private final GroupBySqlUnnestedArray unnestedArray;
  private final TableMetadata metadata;
  private final Filter filter;
  private final Map<String, GroupBySelected> fields = new LinkedHashMap<>();
  private final List<GroupByColumn> labelKey = new ArrayList<>();
  private final List<GroupByColumn> rowKey = new ArrayList<>();
  private final Map<String, GroupByColumn> numberColumns = new LinkedHashMap<>();
  private final GroupByAliases aliases;
  private final Name rowCountAlias;
  private final GroupByColumn linkedRowExistsColumn;
  private GroupByOntologyLevel level;

  GroupBySelectedTable(
      Name alias,
      @Nullable GroupBySelectedTable parent,
      @Nullable Column parentLinkColumn,
      @Nullable GroupBySqlUnnestedArray unnestedArray,
      TableMetadata metadata,
      Filter filter,
      GroupByAliases aliases) {
    this.alias = requireNonNull(alias);
    this.parent = parent;
    this.parentLinkColumn = parentLinkColumn;
    this.unnestedArray = unnestedArray;
    this.metadata = requireNonNull(metadata);
    this.filter = requireNonNull(filter);
    this.aliases = requireNonNull(aliases);
    this.rowCountAlias = aliases.makeColumnAlias(name() + "_count");
    for (Field<?> key : metadata.getPrimaryKeyFields()) {
      rowKey.add(
          new GroupByColumn(
              aliases.makeColumnAlias(name() + "_" + key.getName()),
              this,
              sourceField(key.getName())));
    }
    this.linkedRowExistsColumn =
        new GroupByColumn(
            aliases.makeColumnAlias("has_" + name()),
            this,
            when(linkedRowExists(), inline(true)).coerce(Object.class));
  }

  /**
   * The CTE of a list table holds only linked rows. A ref table is joined, so its key can be null.
   */
  private Condition linkedRowExists() {
    return isList() ? trueCondition() : rowKey.getFirst().sourceField().isNotNull();
  }

  Field<Object> sourceField(String column) {
    return field(alias.append(column));
  }

  void setLevel(GroupByOntologyLevel level) {
    this.level = level;
  }

  @Nullable
  GroupByOntologyLevel level() {
    return level;
  }

  void addField(String name, GroupBySelected field) {
    fields.put(name, field);
  }

  void addLabelKey(GroupByColumn key) {
    labelKey.add(key);
  }

  /** The names in the answer, or in the path of a {@code _by}, that lead to this table. */
  String path() {
    String name =
        parent.fields.entrySet().stream()
            .filter(field -> field.getValue() == this)
            .map(Map.Entry::getKey)
            .findFirst()
            .orElse(parentLinkColumn.getIdentifier());
    return parent.isBase() ? name : parent.path() + "." + name;
  }

  Name alias() {
    return alias;
  }

  String name() {
    return alias.last();
  }

  GroupBySelectedAggregate rowCount(GroupByAggregateFunction function) {
    return new GroupBySelectedAggregate(rowCountAlias, function, null, rowCountAlias);
  }

  boolean hasRowCount() {
    return fields.values().stream()
        .anyMatch(
            field ->
                field instanceof GroupBySelectedAggregate aggregate
                    && aggregate.function() != GroupByAggregateFunction.EXISTS);
  }

  /** From here on, the user sees each count of this table rounded up to tens. */
  void roundRowCounts() {
    Name rounded = aliases.makeColumnAlias(name() + "_count_rounded");
    fields.replaceAll(
        (name, field) ->
            field instanceof GroupBySelectedAggregate aggregate
                ? new GroupBySelectedAggregate(rowCountAlias, aggregate.function(), null, rounded)
                : field);
  }

  boolean hasNumbers() {
    return fields.values().stream().anyMatch(GroupBySelectedColumnAggregate.class::isInstance);
  }

  /**
   * The tables that this one reads for its groups and its filter, itself first. An inherited column
   * counts for the table that stores it, which can be in another schema.
   */
  List<TableMetadata> usedTables() {
    List<TableMetadata> result = new ArrayList<>(List.of(metadata));
    if (!isBase()) {
      result.addAll(GroupByPermissions.linkTables(parentLinkColumn));
    }
    for (GroupBySelected field : fields.values()) {
      if (field instanceof GroupBySelectedDimension dimension) {
        result.add(tableOf(dimension));
      }
    }
    ownDimensionsOfPaths().forEach(dimension -> result.add(tableOf(dimension)));
    result.addAll(GroupByPermissions.filterTables(metadata, filter));
    return result;
  }

  private TableMetadata tableOf(GroupBySelectedDimension dimension) {
    return metadata.getColumnByNameIncludingSubclasses(dimension.sourceColumn()).getTable();
  }

  GroupByColumn findOrAddNumberColumn(String column) {
    return numberColumns.computeIfAbsent(
        column,
        added ->
            new GroupByColumn(
                aliases.makeColumnAlias(name() + "_" + added), this, sourceField(added)));
  }

  /** True, or null without a linked row. */
  GroupByColumn linkedRowExistsColumn() {
    return linkedRowExistsColumn;
  }

  @Nullable
  GroupBySelectedTable parent() {
    return parent;
  }

  @Nullable
  Column parentLinkColumn() {
    return parentLinkColumn;
  }

  TableMetadata metadata() {
    return metadata;
  }

  Filter filter() {
    return filter;
  }

  Map<String, GroupBySelected> fields() {
    return fields;
  }

  List<GroupByColumn> labelKey() {
    return labelKey;
  }

  List<GroupByColumn> rowKey() {
    return rowKey;
  }

  boolean isBase() {
    return parent == null;
  }

  boolean isList() {
    return !isBase() && !parentLinkColumn.isRef() && unnestedArray == null;
  }

  /** True for a ref table, unless it groups by an array of values. */
  boolean hasOneRowPerParent() {
    return !isList()
        && unnestedArray == null
        && fields.values().stream()
            .noneMatch(
                field ->
                    field instanceof GroupBySelectedDimension dimension
                        && dimension.elements() != null);
  }

  @Nullable
  GroupBySqlUnnestedArray unnestedArray() {
    return unnestedArray;
  }

  boolean isRefbackOfSingleRef() {
    return isList() && parentLinkColumn.isRefback() && parentLinkColumn.getRefBackColumn().isRef();
  }

  /** True when no two base rows can share a row of this table. The model alone decides it. */
  boolean belongsToOneBaseRow() {
    return isBase() || (isRefbackOfSingleRef() && parent.belongsToOneBaseRow());
  }

  boolean hasFilter() {
    return !filter.getSubfilters().isEmpty();
  }

  /** True when each parent row has a linked row. */
  boolean isRequiredByItsParent() {
    return !parent.isBase()
        && !hasFilter()
        && parentLinkColumn.isRef()
        && parentLinkColumn.isRequired()
        // null for a column of a subclass, which other rows of the parent do not have
        && parent.metadata.getColumn(parentLinkColumn.getName()) != null;
  }

  boolean hasDimensions() {
    return !groupingColumns().isEmpty();
  }

  List<GroupByColumn> groupingColumns() {
    List<GroupByColumn> result = new ArrayList<>(labelKey);
    for (GroupBySelected field : fields.values()) {
      if (field instanceof GroupBySelectedDimension dimension) {
        result.add(dimension.column());
      } else if (field instanceof GroupBySelectedPathDimension dimension) {
        result.addAll(dimension.columns());
      } else if (field instanceof GroupBySelectedTable linked) {
        result.addAll(linked.groupingColumns());
      }
    }
    if (!result.isEmpty() && !isBase() && (isList() || labelKey.isEmpty())) {
      result.addFirst(linkedRowExistsColumn);
    }
    return result;
  }

  List<GroupByColumn> aggregateColumns() {
    List<GroupByColumn> result = new ArrayList<>(rowKey);
    result.addAll(numberColumns.values());
    return result;
  }

  Collection<GroupBySelectedAggregate> aggregates() {
    Map<Name, GroupBySelectedAggregate> result = new LinkedHashMap<>();
    for (GroupBySelected field : fields.values()) {
      if (field instanceof GroupBySelectedAggregate aggregate) {
        result.put(aggregate.alias(), aggregate);
      } else if (field instanceof GroupBySelectedColumnAggregate numbers) {
        numbers
            .aggregatesByName()
            .values()
            .forEach(aggregate -> result.put(aggregate.alias(), aggregate));
      }
    }
    return result.values();
  }

  List<GroupBySelectedTable> directLinkedTables() {
    return fields.values().stream()
        .filter(GroupBySelectedTable.class::isInstance)
        .map(GroupBySelectedTable.class::cast)
        .toList();
  }

  List<GroupBySelectedPathDimension> pathDimensions() {
    return fields.values().stream()
        .filter(GroupBySelectedPathDimension.class::isInstance)
        .map(GroupBySelectedPathDimension.class::cast)
        .toList();
  }

  /** The dimensions of {@code _by} on a column of this table itself. */
  List<GroupBySelectedDimension> ownDimensionsOfPaths() {
    return pathDimensions().stream()
        .flatMap(dimension -> dimension.paths().stream())
        .map(GroupBySelectedPath::ownDimension)
        .filter(Objects::nonNull)
        .toList();
  }

  /** The linked tables, and the first table on each path of a {@code _by}. */
  List<GroupBySelectedTable> directReadTables() {
    List<GroupBySelectedTable> result = new ArrayList<>(directLinkedTables());
    pathDimensions().stream()
        .flatMap(dimension -> dimension.paths().stream())
        .map(GroupBySelectedPath::firstTable)
        .filter(Objects::nonNull)
        .forEach(result::add);
    return result;
  }

  /** All that the query reads, with the tables on a path that the answer does not show. */
  List<GroupBySelectedTable> withAllReadTables() {
    List<GroupBySelectedTable> result = new ArrayList<>(List.of(this));
    directReadTables().forEach(read -> result.addAll(read.withAllReadTables()));
    return result;
  }

  List<GroupBySelectedTable> withAllLinkedTables() {
    List<GroupBySelectedTable> result = new ArrayList<>(List.of(this));
    directLinkedTables().forEach(linked -> result.addAll(linked.withAllLinkedTables()));
    return result;
  }

  boolean isOnPathTo(GroupBySelectedTable table) {
    return withAllLinkedTables().contains(table);
  }

  @Nullable
  GroupBySelectedTable findFirstListTableOnPathTo(GroupBySelectedTable table) {
    GroupBySelectedTable first = null;
    for (GroupBySelectedTable current = table; current != this; current = current.parent) {
      if (current.isList()) {
        first = current;
      }
    }
    return first;
  }
}
