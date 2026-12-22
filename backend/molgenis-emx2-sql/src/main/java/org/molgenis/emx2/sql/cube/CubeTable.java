package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.sql.cube.CubeField.Dimension.Kind.HAS;
import static org.molgenis.emx2.sql.cube.CubeField.Dimension.Kind.VALUE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.Field;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.TableMetadata;

final class CubeTable implements CubeField {

  private final String name;
  private final CubeTable parent;
  private final Column link;
  private final TableMetadata metadata;
  private final Filter filter;
  private final Map<String, CubeField> fields = new LinkedHashMap<>();
  private final List<Dimension> groupKey = new ArrayList<>();
  private final List<Dimension> rowKey = new ArrayList<>();
  private final Map<String, Dimension> measuredColumns = new LinkedHashMap<>();
  private final String rowCountName;
  private final Dimension has;

  CubeTable(
      String name,
      CubeTable parent,
      Column link,
      TableMetadata metadata,
      Filter filter,
      CubeNames columns) {
    this.name = name;
    this.parent = parent;
    this.link = link;
    this.metadata = metadata;
    this.filter = filter;
    this.rowCountName = columns.unique(name + "_count");
    for (Field<?> key : metadata.getPrimaryKeyFields()) {
      rowKey.add(column(columns.unique(name + "_" + key.getName()), key.getName()));
    }
    this.has =
        new Dimension(columns.unique("has_" + name), this, name, rowKey.getFirst().column(), HAS);
  }

  private Dimension column(String columnName, String column) {
    return new Dimension(columnName, this, name, column, VALUE);
  }

  void addField(String resultKey, CubeField field) {
    fields.put(resultKey, field);
  }

  void addGroupKey(String columnName, String column) {
    groupKey.add(column(columnName, column));
  }

  void addMeasuredColumn(String columnName, String column) {
    measuredColumns.put(column, column(columnName, column));
  }

  String name() {
    return name;
  }

  String rowCountName() {
    return rowCountName;
  }

  CubeTable parent() {
    return parent;
  }

  Column link() {
    return link;
  }

  TableMetadata metadata() {
    return metadata;
  }

  Filter filter() {
    return filter;
  }

  Map<String, CubeField> fields() {
    return fields;
  }

  List<Dimension> groupKey() {
    return groupKey;
  }

  List<Dimension> rowKey() {
    return rowKey;
  }

  Dimension measuredColumn(String column) {
    return measuredColumns.get(column);
  }

  boolean isRoot() {
    return parent == null;
  }

  boolean isList() {
    return !isRoot() && !link.isRef();
  }

  boolean hasFilter() {
    return !filter.getSubfilters().isEmpty();
  }

  boolean isRequired() {
    return !parent.isRoot()
        && !hasFilter()
        && link.isRequired()
        // null for a column of a subclass, which other rows of the parent do not have
        && parent.metadata.getColumn(link.getName()) != null;
  }

  boolean hasDimensions() {
    return !dimensions().isEmpty();
  }

  List<Dimension> dimensions() {
    List<Dimension> result = new ArrayList<>(groupKey);
    for (CubeField field : fields.values()) {
      if (field instanceof Dimension dimension) {
        result.add(dimension);
      } else if (field instanceof CubeTable linked) {
        result.addAll(linked.dimensions());
      }
    }
    if (!result.isEmpty() && !isRoot() && (isList() || groupKey.isEmpty())) {
      result.addFirst(has);
    }
    return result;
  }

  Dimension presence() {
    return isList() || groupKey.isEmpty() ? has : groupKey.getFirst();
  }

  List<Dimension> countedColumns() {
    List<Dimension> result = new ArrayList<>(rowKey);
    result.addAll(measuredColumns.values());
    return result;
  }

  Collection<Measure> measures() {
    Map<String, Measure> result = new LinkedHashMap<>();
    for (CubeField field : fields.values()) {
      if (field instanceof Measure measure) {
        result.put(measure.name(), measure);
      } else if (field instanceof MeasuredColumns measured) {
        measured.columns().values().forEach(measure -> result.put(measure.name(), measure));
      }
    }
    return result.values();
  }

  List<CubeTable> links() {
    return fields.values().stream()
        .filter(CubeTable.class::isInstance)
        .map(CubeTable.class::cast)
        .toList();
  }

  List<CubeTable> withLinkedTables() {
    List<CubeTable> result = new ArrayList<>(List.of(this));
    links().forEach(linked -> result.addAll(linked.withLinkedTables()));
    return result;
  }

  boolean leadsTo(CubeTable table) {
    return withLinkedTables().contains(table);
  }

  CubeTable firstListTowards(CubeTable table) {
    CubeTable first = null;
    for (CubeTable step = table; step != this; step = step.parent) {
      if (step.isList()) {
        first = step;
      }
    }
    return first;
  }
}
