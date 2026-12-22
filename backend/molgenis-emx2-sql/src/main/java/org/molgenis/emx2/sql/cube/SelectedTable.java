package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.sql.cube.SelectedField.SelectedDimension.Kind.HAS;
import static org.molgenis.emx2.sql.cube.SelectedField.SelectedDimension.Kind.VALUE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.Field;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.TableMetadata;

final class SelectedTable implements SelectedField {

  private final String name;
  private final SelectedTable parent;
  private final Column parentLinkColumn;
  private final TableMetadata metadata;
  private final Filter filter;
  private final Map<String, SelectedField> fields = new LinkedHashMap<>();
  private final List<SelectedDimension> groupKey = new ArrayList<>();
  private final List<SelectedDimension> rowKey = new ArrayList<>();
  private final Map<String, SelectedDimension> aggregateColumns = new LinkedHashMap<>();
  private final String rowCountName;
  private final SelectedDimension hasRows;

  SelectedTable(
      String name,
      SelectedTable parent,
      Column parentLinkColumn,
      TableMetadata metadata,
      Filter filter,
      CubeNames columnAliases) {
    this.name = name;
    this.parent = parent;
    this.parentLinkColumn = parentLinkColumn;
    this.metadata = metadata;
    this.filter = filter;
    this.rowCountName = columnAliases.unique(name + "_count");
    for (Field<?> key : metadata.getPrimaryKeyFields()) {
      rowKey.add(column(columnAliases.unique(name + "_" + key.getName()), key.getName()));
    }
    this.hasRows =
        new SelectedDimension(
            columnAliases.unique("has_" + name), this, name, rowKey.getFirst().column(), HAS);
  }

  private SelectedDimension column(String columnName, String column) {
    return new SelectedDimension(columnName, this, name, column, VALUE);
  }

  void addField(String jsonFieldName, SelectedField field) {
    fields.put(jsonFieldName, field);
  }

  void addGroupKey(String columnName, String column) {
    groupKey.add(column(columnName, column));
  }

  void addAggregateColumn(String columnName, String column) {
    aggregateColumns.put(column, column(columnName, column));
  }

  String name() {
    return name;
  }

  String rowCountName() {
    return rowCountName;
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

  List<SelectedDimension> rowKey() {
    return rowKey;
  }

  SelectedDimension aggregateColumn(String column) {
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
    return !dimensions().isEmpty();
  }

  List<SelectedDimension> dimensions() {
    List<SelectedDimension> result = new ArrayList<>(groupKey);
    for (SelectedField field : fields.values()) {
      if (field instanceof SelectedDimension dimension) {
        result.add(dimension);
      } else if (field instanceof SelectedTable linked) {
        result.addAll(linked.dimensions());
      }
    }
    if (!result.isEmpty() && !isRoot() && (isList() || groupKey.isEmpty())) {
      result.addFirst(hasRows);
    }
    return result;
  }

  SelectedDimension presenceDimension() {
    return isList() || groupKey.isEmpty() ? hasRows : groupKey.getFirst();
  }

  List<SelectedDimension> countedColumns() {
    List<SelectedDimension> result = new ArrayList<>(rowKey);
    result.addAll(aggregateColumns.values());
    return result;
  }

  Collection<SelectedAggregate> aggregates() {
    Map<String, SelectedAggregate> result = new LinkedHashMap<>();
    for (SelectedField field : fields.values()) {
      if (field instanceof SelectedAggregate aggregate) {
        result.put(aggregate.name(), aggregate);
      } else if (field instanceof SelectedAggregateMap aggregateMap) {
        aggregateMap
            .aggregatesByJsonFieldName()
            .values()
            .forEach(aggregate -> result.put(aggregate.name(), aggregate));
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
