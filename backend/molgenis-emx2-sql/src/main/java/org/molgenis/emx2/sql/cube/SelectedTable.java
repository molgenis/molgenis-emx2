package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.Field;
import org.jooq.Name;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.cube.StepField.AggregateColumn;
import org.molgenis.emx2.sql.cube.StepField.HasRowsField;

final class SelectedTable implements SelectedField {

  private final Name alias;
  private final SelectedTable parent;
  private final Column parentLinkColumn;
  private final TableMetadata metadata;
  private final Filter filter;
  private final Map<String, SelectedField> fields = new LinkedHashMap<>();
  private final List<SelectedDimension> groupKey = new ArrayList<>();
  private final List<AggregateColumn> rowKey = new ArrayList<>();
  private final Map<String, AggregateColumn> aggregateColumns = new LinkedHashMap<>();
  private final Map<Name, Field<Object>> unnestedArrays = new LinkedHashMap<>();
  private final Name rowCountAlias;
  private final HasRowsField hasRowsField;

  SelectedTable(
      Name alias,
      SelectedTable parent,
      Column parentLinkColumn,
      TableMetadata metadata,
      Filter filter,
      CubeNames columnAliases) {
    this.alias = alias;
    this.parent = parent;
    this.parentLinkColumn = parentLinkColumn;
    this.metadata = metadata;
    this.filter = filter;
    this.rowCountAlias = columnAliases.unique(name() + "_count");
    for (Field<?> key : metadata.getPrimaryKeyFields()) {
      rowKey.add(
          new AggregateColumn(
              columnAliases.unique(name() + "_" + key.getName()),
              this,
              sourceField(key.getName())));
    }
    this.hasRowsField =
        new HasRowsField(
            columnAliases.unique("has_" + name()),
            this,
            isList() ? inline(true) : field(rowKey.getFirst().sourceField().isNotNull()));
  }

  Field<Object> sourceField(String column) {
    return field(alias.append(column));
  }

  void addField(String jsonFieldName, SelectedField field) {
    fields.put(jsonFieldName, field);
  }

  void addGroupKey(SelectedDimension key) {
    groupKey.add(key);
  }

  void addAggregateColumn(String column, AggregateColumn aggregateColumn) {
    aggregateColumns.put(column, aggregateColumn);
  }

  void addUnnestedArray(Name elements, Field<Object> array) {
    unnestedArrays.put(elements, array);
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

  Map<Name, Field<Object>> unnestedArrays() {
    return unnestedArrays;
  }

  SelectedTable parent() {
    return parent;
  }

  Column parentLinkColumn() {
    return parentLinkColumn;
  }

  TableMetadata metadata() {
    return metadata;
  }

  Filter filter() {
    return filter;
  }

  Map<String, SelectedField> fields() {
    return fields;
  }

  List<SelectedDimension> groupKey() {
    return groupKey;
  }

  List<AggregateColumn> rowKey() {
    return rowKey;
  }

  AggregateColumn aggregateColumn(String column) {
    return aggregateColumns.get(column);
  }

  boolean isRoot() {
    return parent == null;
  }

  boolean isList() {
    return !isRoot() && !parentLinkColumn.isRef();
  }

  boolean hasFilter() {
    return !filter.getSubfilters().isEmpty();
  }

  boolean isRequired() {
    return !parent.isRoot()
        && !hasFilter()
        && parentLinkColumn.isRequired()
        // null for a column of a subclass, which other rows of the parent do not have
        && parent.metadata.getColumn(parentLinkColumn.getName()) != null;
  }

  boolean hasDimensions() {
    return !groupingFields().isEmpty();
  }

  List<StepField> groupingFields() {
    List<StepField> result = new ArrayList<>(groupKey);
    for (SelectedField field : fields.values()) {
      if (field instanceof SelectedDimension dimension) {
        result.add(dimension);
      } else if (field instanceof SelectedTable linked) {
        result.addAll(linked.groupingFields());
      }
    }
    if (!result.isEmpty() && !isRoot() && (isList() || groupKey.isEmpty())) {
      result.addFirst(hasRowsField);
    }
    return result;
  }

  StepField presenceField() {
    return isList() || groupKey.isEmpty() ? hasRowsField : groupKey.getFirst();
  }

  List<AggregateColumn> countedColumns() {
    List<AggregateColumn> result = new ArrayList<>(rowKey);
    result.addAll(aggregateColumns.values());
    return result;
  }

  Collection<SelectedAggregate> aggregates() {
    Map<Name, SelectedAggregate> result = new LinkedHashMap<>();
    for (SelectedField field : fields.values()) {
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

  List<SelectedTable> linkedTables() {
    return fields.values().stream()
        .filter(SelectedTable.class::isInstance)
        .map(SelectedTable.class::cast)
        .toList();
  }

  List<SelectedTable> withLinkedTables() {
    List<SelectedTable> result = new ArrayList<>(List.of(this));
    linkedTables().forEach(linked -> result.addAll(linked.withLinkedTables()));
    return result;
  }

  boolean leadsTo(SelectedTable table) {
    return withLinkedTables().contains(table);
  }

  SelectedTable firstListTowards(SelectedTable table) {
    SelectedTable first = null;
    for (SelectedTable step = table; step != this; step = step.parent) {
      if (step.isList()) {
        first = step;
      }
    }
    return first;
  }
}
