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

/** A table that the cube reads: the root, or a table behind a link. */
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

  /**
   * @param name its path in the cube, which is also its SQL alias
   * @param parent null for the root
   * @param link the column of the parent that leads here, null for the root
   */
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

  /** Makes the cube group by a key column of this table. */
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

  /** The key columns, when the cube groups by the rows of this table. */
  List<Dimension> groupKey() {
    return groupKey;
  }

  /** The key columns that identify one row, for a count or for the step below. */
  List<Dimension> rowKey() {
    return rowKey;
  }

  Dimension measuredColumn(String column) {
    return measuredColumns.get(column);
  }

  boolean isRoot() {
    return parent == null;
  }

  /** Whether one row of the parent can lead to many rows here. */
  boolean isList() {
    return !isRoot() && !link.isRef();
  }

  boolean hasFilter() {
    return !filter.getSubfilters().isEmpty();
  }

  /** Whether a parent row without a row here does not count. A subclass column is optional. */
  boolean isRequired() {
    return !parent.isRoot()
        && !hasFilter()
        && link.isRequired()
        && parent.metadata.getColumn(link.getName()) != null;
  }

  boolean hasDimensions() {
    return !dimensions().isEmpty();
  }

  /** The values this table and the tables behind it are grouped by, in the order of selection. */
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

  /** The dimension that is null or false in a group without a row of this table. */
  Dimension presence() {
    return isList() || groupKey.isEmpty() ? has : groupKey.getFirst();
  }

  /** The columns that a count of this table reads per row. */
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

  /** This table and every table behind it. */
  List<CubeTable> withLinkedTables() {
    List<CubeTable> result = new ArrayList<>(List.of(this));
    links().forEach(linked -> result.addAll(linked.withLinkedTables()));
    return result;
  }

  boolean leadsTo(CubeTable table) {
    return withLinkedTables().contains(table);
  }

  /** The first list on the way to the table, or null when no list lies between. */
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
