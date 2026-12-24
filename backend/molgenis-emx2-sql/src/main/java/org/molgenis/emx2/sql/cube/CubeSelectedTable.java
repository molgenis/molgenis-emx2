package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.trueCondition;
import static org.jooq.impl.DSL.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.TableMetadata;

final class CubeSelectedTable implements CubeSelected {

  private final Name alias;
  private final CubeSelectedTable parent;
  private final Column parentLinkColumn;
  private final CubeSqlUnpackedArray unpackedArray;
  private final TableMetadata metadata;
  private final Filter filter;
  private final Map<String, CubeSelected> fields = new LinkedHashMap<>();
  private final List<CubeColumn> labelKey = new ArrayList<>();
  private final List<CubeColumn> rowKey = new ArrayList<>();
  private final Map<String, CubeColumn> numberColumns = new LinkedHashMap<>();
  private final CubeAliases aliases;
  private final Name rowCountAlias;
  private final Name shownCountAlias;
  private final CubeColumn linkedRowExistsColumn;
  private CubeOntologyLevel level;

  CubeSelectedTable(
      Name alias,
      @Nullable CubeSelectedTable parent,
      @Nullable Column parentLinkColumn,
      @Nullable CubeSqlUnpackedArray unpackedArray,
      TableMetadata metadata,
      Filter filter,
      CubeAliases aliases) {
    this.alias = requireNonNull(alias);
    this.parent = parent;
    this.parentLinkColumn = parentLinkColumn;
    this.unpackedArray = unpackedArray;
    this.metadata = requireNonNull(metadata);
    this.filter = requireNonNull(filter);
    this.aliases = requireNonNull(aliases);
    this.rowCountAlias = aliases.makeColumnAlias(name() + "_count");
    this.shownCountAlias =
        CubePermissions.hasRoundedCounts(metadata)
            ? aliases.makeColumnAlias(name() + "_count_rounded")
            : rowCountAlias;
    for (Field<?> key : metadata.getPrimaryKeyFields()) {
      rowKey.add(
          new CubeColumn(
              aliases.makeColumnAlias(name() + "_" + key.getName()),
              this,
              sourceField(key.getName())));
    }
    this.linkedRowExistsColumn =
        new CubeColumn(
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

  void setLevel(CubeOntologyLevel level) {
    this.level = level;
  }

  @Nullable
  CubeOntologyLevel level() {
    return level;
  }

  void addField(String jsonFieldName, CubeSelected field) {
    fields.put(jsonFieldName, field);
  }

  void addLabelKey(CubeColumn key) {
    labelKey.add(key);
  }

  /** The dimensions by their path in the answer. A table with labels is one dimension. */
  List<String> dimensionPaths() {
    List<String> result = new ArrayList<>();
    fields.forEach(
        (name, field) -> {
          if (field instanceof CubeSelectedDimension || isLabelled(field)) {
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
    CubeSelected field = fields.get(name);
    if (field instanceof CubeSelectedDimension) {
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

  /** The names in the answer that lead to this table. */
  String path() {
    for (Map.Entry<String, CubeSelected> field : parent.fields.entrySet()) {
      if (field.getValue() == this) {
        return parent.isBase() ? field.getKey() : parent.path() + "." + field.getKey();
      }
    }
    throw new IllegalStateException("Table '" + name() + "' is not selected");
  }

  private void removeLabels() {
    labelKey.clear();
    level = null;
    fields.values().removeIf(CubeSelectedLabel.class::isInstance);
  }

  private static boolean isLabelled(CubeSelected field) {
    return field instanceof CubeSelectedTable linked && !linked.labelKey.isEmpty();
  }

  Name alias() {
    return alias;
  }

  String name() {
    return alias.last();
  }

  CubeSelectedAggregate rowCount(CubeAggregateFunction function) {
    return new CubeSelectedAggregate(rowCountAlias, function, null, shownCountAlias);
  }

  CubeColumn findOrAddNumberColumn(String column) {
    return numberColumns.computeIfAbsent(
        column,
        added ->
            new CubeColumn(
                aliases.makeColumnAlias(name() + "_" + added), this, sourceField(added)));
  }

  /** True, or null without a linked row. */
  CubeColumn linkedRowExistsColumn() {
    return linkedRowExistsColumn;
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

  Map<String, CubeSelected> fields() {
    return fields;
  }

  List<CubeColumn> labelKey() {
    return labelKey;
  }

  List<CubeColumn> rowKey() {
    return rowKey;
  }

  boolean isBase() {
    return parent == null;
  }

  boolean isList() {
    return !isBase() && !parentLinkColumn.isRef() && unpackedArray == null;
  }

  @Nullable
  CubeSqlUnpackedArray unpackedArray() {
    return unpackedArray;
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

  List<CubeColumn> groupingColumns() {
    List<CubeColumn> result = new ArrayList<>(labelKey);
    for (CubeSelected field : fields.values()) {
      if (field instanceof CubeSelectedDimension dimension) {
        result.add(dimension.column());
      } else if (field instanceof CubeSelectedTable linked) {
        result.addAll(linked.groupingColumns());
      }
    }
    if (!result.isEmpty() && !isBase() && (isList() || labelKey.isEmpty())) {
      result.addFirst(linkedRowExistsColumn);
    }
    return result;
  }

  List<CubeColumn> aggregateColumns() {
    List<CubeColumn> result = new ArrayList<>(rowKey);
    result.addAll(numberColumns.values());
    return result;
  }

  Collection<CubeSelectedAggregate> aggregates() {
    Map<Name, CubeSelectedAggregate> result = new LinkedHashMap<>();
    for (CubeSelected field : fields.values()) {
      if (field instanceof CubeSelectedAggregate aggregate) {
        result.put(aggregate.alias(), aggregate);
      } else if (field instanceof CubeSelectedNumberAggregates numbers) {
        numbers
            .aggregatesByJsonFieldName()
            .values()
            .forEach(aggregate -> result.put(aggregate.alias(), aggregate));
      }
    }
    return result.values();
  }

  List<CubeSelectedTable> directLinkedTables() {
    return fields.values().stream()
        .filter(CubeSelectedTable.class::isInstance)
        .map(CubeSelectedTable.class::cast)
        .toList();
  }

  List<CubeSelectedTable> withAllLinkedTables() {
    List<CubeSelectedTable> result = new ArrayList<>(List.of(this));
    directLinkedTables().forEach(linked -> result.addAll(linked.withAllLinkedTables()));
    return result;
  }

  boolean isOnPathTo(CubeSelectedTable table) {
    return withAllLinkedTables().contains(table);
  }

  @Nullable
  CubeSelectedTable findFirstListTableOnPathTo(CubeSelectedTable table) {
    CubeSelectedTable first = null;
    for (CubeSelectedTable current = table; current != this; current = current.parent) {
      if (current.isList()) {
        first = current;
      }
    }
    return first;
  }
}
