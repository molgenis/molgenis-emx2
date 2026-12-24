package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.trueCondition;
import static org.jooq.impl.DSL.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.TableMetadata;

final class CubeSelectedTable implements CubeSelectedField {

  private final Name alias;
  private final CubeSelectedTable parent;
  private final Column parentLinkColumn;
  private final Name elements;
  private final TableMetadata metadata;
  private final Filter filter;
  private final Map<String, CubeSelectedField> fields = new LinkedHashMap<>();
  private final List<CubeColumn> groupKey = new ArrayList<>();
  private final List<CubeColumn> rowKey = new ArrayList<>();
  private final Map<String, CubeColumn> numberColumns = new LinkedHashMap<>();
  private final Map<Name, Field<Object>> unnestedArrays = new LinkedHashMap<>();
  private final Name rowCountAlias;
  private final Name shownCountAlias;
  private final CubeColumn linkedRowExistsColumn;
  private CubeOntologyLevel level;

  /** With an alias for the elements, the rows of the parent unpack the array of refs in place. */
  CubeSelectedTable(
      Name alias,
      @Nullable CubeSelectedTable parent,
      @Nullable Column parentLinkColumn,
      @Nullable Name elements,
      TableMetadata metadata,
      Filter filter,
      CubeAliases columnAliases) {
    this.alias = requireNonNull(alias);
    this.parent = parent;
    this.parentLinkColumn = parentLinkColumn;
    this.elements = elements;
    this.metadata = requireNonNull(metadata);
    this.filter = requireNonNull(filter);
    this.rowCountAlias = columnAliases.makeUniqueAlias(name() + "_count");
    this.shownCountAlias =
        CubePermissions.hasRoundedCounts(metadata)
            ? columnAliases.makeUniqueAlias(name() + "_count_rounded")
            : rowCountAlias;
    for (Field<?> key : metadata.getPrimaryKeyFields()) {
      rowKey.add(
          new CubeColumn(
              columnAliases.makeUniqueAlias(name() + "_" + key.getName()),
              this,
              sourceField(key.getName())));
    }
    this.linkedRowExistsColumn =
        new CubeColumn(
            columnAliases.makeUniqueAlias("has_" + name()),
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

  void setLevel(CubeOntologyLevel level) {
    this.level = level;
  }

  @Nullable
  CubeOntologyLevel level() {
    return level;
  }

  void addField(String jsonFieldName, CubeSelectedField field) {
    fields.put(jsonFieldName, field);
  }

  void addGroupKey(CubeColumn key) {
    groupKey.add(key);
  }

  void addNumberColumn(String column, CubeColumn numberColumn) {
    numberColumns.put(column, numberColumn);
  }

  void addUnnestedArray(Name elements, Field<Object> element) {
    unnestedArrays.put(elements, element);
  }

  /** The dimensions by their path in the answer. A table with labels is one dimension. */
  List<String> dimensionPaths() {
    List<String> result = new ArrayList<>();
    fields.forEach(
        (name, field) -> {
          if (field instanceof SelectedDimension || isLabelled(field)) {
            result.add(name);
          }
          if (field instanceof CubeSelectedTable linked) {
            linked.dimensionPaths().forEach(path -> result.add(name + "." + path));
          }
        });
    return result;
  }

  void removeDimension(String path) {
    int dot = path.indexOf('.');
    String name = dot < 0 ? path : path.substring(0, dot);
    CubeSelectedField field = fields.get(name);
    if (field instanceof SelectedDimension dimension) {
      unnestedArrays.remove(elementsOf(dimension));
      fields.remove(name);
    } else if (field instanceof CubeSelectedTable linked) {
      if (dot < 0) {
        linked.removeLabels();
      } else {
        linked.removeDimension(path.substring(dot + 1));
      }
      if (linked.fields.isEmpty()) {
        fields.remove(name);
      }
    }
  }

  boolean isUnnestedArray(SelectedDimension dimension) {
    return unnestedArrays.containsKey(elementsOf(dimension));
  }

  private static Name elementsOf(SelectedDimension dimension) {
    return dimension.column().sourceField().getQualifiedName().qualifier();
  }

  /** The names in the answer that lead to this table. */
  String path() {
    for (Map.Entry<String, CubeSelectedField> field : parent.fields.entrySet()) {
      if (field.getValue() == this) {
        return parent.isBase() ? field.getKey() : parent.path() + "." + field.getKey();
      }
    }
    throw new IllegalStateException("Table '" + name() + "' is not selected");
  }

  private void removeLabels() {
    groupKey.clear();
    level = null;
    fields.values().removeIf(SelectedLabel.class::isInstance);
  }

  private static boolean isLabelled(CubeSelectedField field) {
    return field instanceof CubeSelectedTable linked && !linked.groupKey.isEmpty();
  }

  Name alias() {
    return alias;
  }

  String name() {
    return alias.last();
  }

  Name rowCountAlias() {
    return rowCountAlias;
  }

  Name shownCountAlias() {
    return shownCountAlias;
  }

  /** True, or null without a linked row. */
  CubeColumn linkedRowExistsColumn() {
    return linkedRowExistsColumn;
  }

  Map<Name, Field<Object>> unnestedArrays() {
    return unnestedArrays;
  }

  @Nullable
  CubeSelectedTable parent() {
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

  Map<String, CubeSelectedField> fields() {
    return fields;
  }

  List<CubeColumn> groupKey() {
    return groupKey;
  }

  List<CubeColumn> rowKey() {
    return rowKey;
  }

  @Nullable
  CubeColumn numberColumn(String column) {
    return numberColumns.get(column);
  }

  boolean isBase() {
    return parent == null;
  }

  boolean isList() {
    return !isBase() && !parentLinkColumn.isRef() && !isUnpackedInPlace();
  }

  boolean isUnpackedInPlace() {
    return elements != null;
  }

  /** The elements of the array of refs, with their position in the array. */
  Table<?> numberedElements() {
    return table("unnest({0}) with ordinality as {1}(element, position)", refArray(), elements);
  }

  /** A row can hold the same element twice, but counts once. */
  Condition isFirstPosition() {
    return condition(
        "{0} = array_position({1}, {2})",
        field(elements.append("position")), refArray(), field(elements.append("element")));
  }

  Condition isLinkedToElement() {
    return rowKey.getFirst().sourceField().eq(field(elements.append("element")));
  }

  private Field<Object> refArray() {
    return parent.sourceField(parentLinkColumn.getReferences().getFirst().getColumnName());
  }

  boolean isListOverRef() {
    return isList() && parentLinkColumn.isRefback() && parentLinkColumn.getRefBackColumn().isRef();
  }

  // REVIEW 0240: was parentKeyFields. The columns of this list that hold the key of the parent.
  List<Field<?>> linkToParentFields() {
    List<Field<?>> result = new ArrayList<>();
    for (CubeColumn key : parent.rowKey) {
      for (Reference reference : parentLinkColumn.getRefBackColumn().getReferences()) {
        if (reference.getReferencedColumnName().equals(key.sourceField().getName())) {
          result.add(sourceField(reference.getColumnName()));
        }
      }
    }
    return result;
  }

  /**
   * The columns that the groups and the aggregates need. Labels come later, from the full table.
   */
  Set<String> columnsToRead() {
    Set<String> result = new LinkedHashSet<>(numberColumns.keySet());
    rowKey.forEach(key -> result.add(key.sourceField().getName()));
    if (isList() && parentLinkColumn.isRefback()) {
      addLinkColumns(result, parentLinkColumn.getRefBackColumn());
    }
    for (CubeSelectedField field : fields.values()) {
      if (field instanceof SelectedDimension dimension) {
        result.add(dimension.sourceColumn());
      } else if (field instanceof CubeSelectedTable linked
          && !linked.parentLinkColumn.isRefback()) {
        addLinkColumns(result, linked.parentLinkColumn);
      }
    }
    return result;
  }

  private static void addLinkColumns(Set<String> columns, Column link) {
    link.getReferences().forEach(reference -> columns.add(reference.getColumnName()));
  }

  /** True when no two base rows can share a row of this table. The model alone decides it. */
  boolean hasOneBaseRow() {
    return isBase() || (isListOverRef() && parent.hasOneBaseRow());
  }

  boolean hasFilter() {
    return !filter.getSubfilters().isEmpty();
  }

  // REVIEW 0240: was needsInnerJoin. True when each parent row has a linked row.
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

  List<CubeColumn> groupingColumns() {
    List<CubeColumn> result = new ArrayList<>(groupKey);
    for (CubeSelectedField field : fields.values()) {
      if (field instanceof SelectedDimension dimension) {
        result.add(dimension.column());
      } else if (field instanceof CubeSelectedTable linked) {
        result.addAll(linked.groupingColumns());
      }
    }
    if (!result.isEmpty() && !isBase() && (isList() || groupKey.isEmpty())) {
      result.addFirst(linkedRowExistsColumn);
    }
    return result;
  }

  /** Null in a group without a linked row. */
  CubeColumn columnOfLinkedRow() {
    return isList() || groupKey.isEmpty() ? linkedRowExistsColumn : groupKey.getFirst();
  }

  List<CubeColumn> aggregateColumns() {
    List<CubeColumn> result = new ArrayList<>(rowKey);
    result.addAll(numberColumns.values());
    return result;
  }

  Collection<SelectedAggregate> aggregates() {
    Map<Name, SelectedAggregate> result = new LinkedHashMap<>();
    for (CubeSelectedField field : fields.values()) {
      if (field instanceof SelectedAggregate aggregate) {
        result.put(aggregate.alias(), aggregate);
      } else if (field instanceof SelectedAggregateMap aggregateMap) {
        aggregateMap
            .aggregatesByJsonFieldName()
            .values()
            .forEach(aggregate -> result.put(aggregate.alias(), aggregate));
      }
    }
    return result.values();
  }

  List<CubeSelectedTable> linkedTables() {
    return fields.values().stream()
        .filter(CubeSelectedTable.class::isInstance)
        .map(CubeSelectedTable.class::cast)
        .toList();
  }

  List<CubeSelectedTable> withLinkedTables() {
    List<CubeSelectedTable> result = new ArrayList<>(List.of(this));
    linkedTables().forEach(linked -> result.addAll(linked.withLinkedTables()));
    return result;
  }

  boolean isOnPathTo(CubeSelectedTable table) {
    return withLinkedTables().contains(table);
  }

  @Nullable
  CubeSelectedTable firstListTableOnPathTo(CubeSelectedTable table) {
    CubeSelectedTable first = null;
    for (CubeSelectedTable current = table; current != this; current = current.parent) {
      if (current.isList()) {
        first = current;
      }
    }
    return first;
  }
}
