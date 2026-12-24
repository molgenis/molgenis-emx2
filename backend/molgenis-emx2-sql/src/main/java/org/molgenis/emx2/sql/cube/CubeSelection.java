package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.field;
import static org.molgenis.emx2.sql.SqlQuery.UNNEST_0;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkCountPermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkFilterPermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkSearchPermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkSelectPermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkUsePermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkViewPermitted;
import static org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction.AVG;
import static org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction.COUNT;
import static org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction.EXISTS;
import static org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction.MAX;
import static org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction.MIN;
import static org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction.RANGE;
import static org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction.SUM;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.jooq.Field;
import org.jooq.Name;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.cube.CubeSelectedField.AggregateFunction;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedAggregate;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedAggregateMap;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedDimension;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedLabel;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedTotalOver;

class CubeSelection {

  static final String TOTAL_OVER = "_totalOver";

  private static final int MAX_DIMENSIONS_WITH_SUBTOTALS = 3;

  private final CubeAliases tableAliases = new CubeAliases();
  private final CubeAliases columnAliases = new CubeAliases();
  private final CubeSelectedTable base;
  private final Query query;
  private final List<String> totalOver;
  private final Map<CubeSelectedField, Order> orderBy = new LinkedHashMap<>();

  CubeSelection(TableMetadata table, Query query) {
    this(table, query, List.of());
  }

  /** The same cube without the dimensions that it adds together. */
  CubeSelection(TableMetadata table, Query query, List<String> totalOver) {
    this.query = requireNonNull(query);
    this.totalOver = requireNonNull(totalOver);
    if (query.getSearchTerms().length > 0) {
      checkSearchPermitted(table);
    }
    this.base = toSelectedTable(null, null, table, query.getSelect(), query.getFilter());
    query.getOrderBy().keySet().forEach(this::checkOrderBy);
    totalOver.forEach(base::removeDimension);
    query
        .getOrderBy()
        .forEach(
            (path, order) -> {
              CubeSelectedField field = fieldAt(path);
              if (field != null) {
                orderBy.put(field, order);
              }
            });
  }

  /** The dimensions to add together per subtotal, with the overall total last. */
  List<List<String>> subtotals() {
    if (base.fields().values().stream().noneMatch(SelectedTotalOver.class::isInstance)) {
      return List.of();
    }
    List<String> dimensions = base.dimensionPaths();
    checkCanHaveSubtotals(dimensions.size());
    List<List<String>> result = new ArrayList<>(List.of(List.of()));
    for (String dimension : dimensions) {
      List<List<String>> longer = new ArrayList<>();
      for (List<String> combination : result) {
        longer.add(combination);
        List<String> withDimension = new ArrayList<>(combination);
        withDimension.add(dimension);
        longer.add(withDimension);
      }
      result = longer;
    }
    return result.subList(1, result.size());
  }

  private void checkCanHaveSubtotals(int dimensions) {
    if (dimensions > MAX_DIMENSIONS_WITH_SUBTOTALS) {
      throw new MolgenisException(
          "A cube with '%s' takes at most %d dimensions, not %d"
              .formatted(TOTAL_OVER, MAX_DIMENSIONS_WITH_SUBTOTALS, dimensions));
    }
    if (limit() > 0 || offset() > 0) {
      throw new MolgenisException(
          "A cube with '%s' takes no limit or offset, because subtotals would take the places of groups"
              .formatted(TOTAL_OVER));
    }
  }

  CubeSelectedTable base() {
    return base;
  }

  String[] searchTerms() {
    return query.getSearchTerms();
  }

  Map<CubeSelectedField, Order> orderBy() {
    return orderBy;
  }

  int limit() {
    return query.getSelect().getLimit();
  }

  int offset() {
    return query.getSelect().getOffset();
  }

  // REVIEW 0240: was uniqueColumnAlias. It changes state: each call takes an alias.
  Name makeUniqueColumnAlias(String name) {
    return columnAliases.makeUniqueAlias(name);
  }

  // REVIEW 0240: was uniqueTableAlias. It changes state: each call takes an alias.
  Name makeUniqueTableAlias(String name) {
    return tableAliases.makeUniqueAlias(name);
  }

  private CubeSelectedTable toSelectedTable(
      CubeSelectedTable parent,
      Column parentLinkColumn,
      TableMetadata metadata,
      SelectColumn select,
      Filter filter) {
    checkUsePermitted(metadata);
    checkHasPrimaryKey(metadata);
    checkFilterPermitted(metadata, parent == null, filter);
    Name alias = tableAliases.makeUniqueAlias(pathNameForTable(parent, metadata, select));
    Name elements =
        canUnpackInPlace(parent, parentLinkColumn, select, filter)
            ? tableAliases.makeUniqueAlias(alias.last() + "_elements")
            : null;
    CubeSelectedTable table =
        new CubeSelectedTable(
            alias, parent, parentLinkColumn, elements, metadata, filter, columnAliases);
    if (select.getSubselect().isEmpty()) {
      throw new MolgenisException(
          "Select at least one field of '" + select.getResultKey() + "' in the cube");
    }
    for (SelectColumn field : select.getSubselect()) {
      table.addField(jsonFieldName(metadata, field), toSelectedField(table, field));
    }
    if (select.getLevel() != null) {
      checkSelectsNoDimension(table);
      Name ancestors = tableAliases.makeUniqueAlias(table.name() + "_ancestors");
      table.setLevel(new CubeOntologyLevel(ancestors, metadata, select.getLevel()));
    }
    if (table.fields().values().stream().anyMatch(SelectedLabel.class::isInstance)) {
      groupByPrimaryKey(table);
    }
    return table;
  }

  /**
   * An array of refs needs no CTE when each element that the user sees gives its own group: labels
   * group by the key of the linked row. A hidden or filtered element would give an empty group.
   */
  private static boolean canUnpackInPlace(
      @Nullable CubeSelectedTable parent,
      @Nullable Column link,
      SelectColumn select,
      Filter filter) {
    if (parent == null || !link.isRefArray() || link.getReferences().size() > 1) {
      return false;
    }
    TableMetadata linked = link.getRefTable();
    boolean selectsOnlyLabelsAndAggregates =
        select.getSubselect().stream()
            .map(field -> linked.getColumnByNameIncludingSubclasses(field.getColumn()))
            .allMatch(
                column ->
                    column == null
                        || CubeFieldType.of(linked, false, column) == CubeFieldType.LABEL);
    return selectsOnlyLabelsAndAggregates
        && select.getLevel() == null
        && filter.getSubfilters().isEmpty()
        && (parent.isBase() || parent.isList())
        && !CubePermissions.isRowLevelRestricted(linked);
  }

  private static String pathNameForTable(
      CubeSelectedTable parent, TableMetadata metadata, SelectColumn select) {
    if (parent == null) {
      return metadata.getTableName();
    }
    return parent.isBase() ? select.getResultKey() : parent.name() + "_" + select.getResultKey();
  }

  private static String jsonFieldName(TableMetadata table, SelectColumn select) {
    if (select.getAlias() != null) {
      return select.getAlias();
    }
    Column column = table.getColumnByNameIncludingSubclasses(select.getColumn());
    return column == null ? select.getColumn() : column.getIdentifier();
  }

  private void groupByPrimaryKey(CubeSelectedTable table) {
    List<Field<?>> keys = table.metadata().getPrimaryKeyFields();
    for (Field<?> key : keys) {
      String link = table.parentLinkColumn().getName();
      String name = keys.size() == 1 ? link : link + "." + key.getName();
      Field<Object> value = table.sourceField(key.getName());
      if (table.level() != null) {
        value = table.level().ancestorOf(value);
      }
      table.addGroupKey(new CubeColumn(columnAliases.makeUniqueAlias(name), table, value));
    }
  }

  private CubeSelectedField toSelectedField(CubeSelectedTable table, SelectColumn select) {
    if (table.isBase() && select.getColumn().equals(TOTAL_OVER)) {
      return new SelectedTotalOver(totalOver);
    }
    return switch (select.getColumn()) {
      case "_exists" -> toSelectedAggregate(table, EXISTS, null);
      case "_count" -> toSelectedCount(table, COUNT);
      case "_range" -> toSelectedCount(table, RANGE);
      case "_sum" -> toSelectedAggregateMap(table, SUM, select);
      case "_avg" -> toSelectedAggregateMap(table, AVG, select);
      case "_min" -> toSelectedAggregateMap(table, MIN, select);
      case "_max" -> toSelectedAggregateMap(table, MAX, select);
      default -> columnToSelectedField(table, select);
    };
  }

  private SelectedAggregate toSelectedCount(CubeSelectedTable table, AggregateFunction function) {
    checkCountPermitted(table.metadata());
    return toSelectedAggregate(table, function, null);
  }

  private SelectedAggregate toSelectedAggregate(
      CubeSelectedTable table, AggregateFunction function, @Nullable CubeColumn column) {
    Name alias =
        column == null
            ? table.rowCountAlias()
            : columnAliases.makeUniqueAlias(
                column.alias().last() + "_" + function.name().toLowerCase());
    return new SelectedAggregate(
        alias, function, column, column == null ? table.shownCountAlias() : alias);
  }

  private SelectedAggregateMap toSelectedAggregateMap(
      CubeSelectedTable table, AggregateFunction function, SelectColumn select) {
    Map<String, SelectedAggregate> result = new LinkedHashMap<>();
    for (SelectColumn selected : select.getSubselect()) {
      Column column = getColumn(table.metadata(), selected.getColumn());
      checkViewPermitted(column.getTable());
      if (!column.getColumnType().isNumericType()) {
        throw new MolgenisException(
            describe(column)
                + " is not a number, so a cube has no %s of it".formatted(select.getColumn()));
      }
      result.put(
          jsonFieldName(table.metadata(), selected),
          toSelectedAggregate(table, function, toNumberColumn(table, column)));
    }
    return new SelectedAggregateMap(result);
  }

  private CubeColumn toNumberColumn(CubeSelectedTable table, Column column) {
    if (table.numberColumn(column.getName()) == null) {
      Name alias = columnAliases.makeUniqueAlias(table.name() + "_" + column.getName());
      table.addNumberColumn(
          column.getName(), new CubeColumn(alias, table, table.sourceField(column.getName())));
    }
    return table.numberColumn(column.getName());
  }

  private CubeSelectedField columnToSelectedField(CubeSelectedTable table, SelectColumn select) {
    Column column = getColumn(table.metadata(), select.getColumn());
    if (select.getLevel() != null) {
      checkLevel(column, select.getLevel());
    }
    checkSelectPermitted(table.metadata(), table.isBase(), column);
    return switch (CubeFieldType.of(table.metadata(), table.isBase(), column)) {
      case LINK -> toSelectedTable(table, column, column.getRefTable(), select, select.getFilter());
      case VALUE, BIN -> toSelectedDimension(table, column);
      case LABEL -> toSelectedLabel(table, column);
      case NONE -> {
        String advice = column.getColumnType().isNumericType() ? " without 'groupBreaks'" : "";
        throw new MolgenisException(describe(column) + " cannot be a dimension" + advice);
      }
    };
  }

  private SelectedLabel toSelectedLabel(CubeSelectedTable table, Column column) {
    return new SelectedLabel(
        new CubeColumn(
            columnAliases.makeUniqueAlias(column.getName()),
            table,
            table.sourceField(column.getName())));
  }

  private SelectedDimension toSelectedDimension(CubeSelectedTable table, Column column) {
    boolean isArray = column.getColumnType().isArray();
    CubeBins bins = CubeBins.hasBins(column) ? CubeBins.of(column) : null;
    Field<Object> value = table.sourceField(column.getName());
    if (isArray) {
      value = field(UNNEST_0, Object.class, value);
    }
    if (bins != null) {
      value = bins.binNumber(value).coerce(Object.class);
    }
    if (isArray) {
      Name elements = tableAliases.makeUniqueAlias(table.name() + "_" + column.getName());
      table.addUnnestedArray(elements, value.as(column.getName()));
      value = field(elements.append(column.getName()));
    }
    return new SelectedDimension(
        new CubeColumn(columnAliases.makeUniqueAlias(column.getName()), table, value),
        column.getName(),
        bins);
  }

  private static void checkLevel(Column column, int level) {
    if (!column.isOntology()) {
      throw new MolgenisException("'level' needs an ontology. " + describe(column) + " is not one");
    }
    if (level < 1) {
      throw new MolgenisException("'level' must be 1 or higher, not " + level);
    }
    if (column.getRefTable().getColumn(CubeOntologyLevel.PARENT) == null) {
      throw new MolgenisException(
          "'level' needs table '" + column.getRefTableName() + "' to have a parent column");
    }
  }

  private static void checkSelectsNoDimension(CubeSelectedTable table) {
    for (CubeSelectedField field : table.fields().values()) {
      if (field instanceof SelectedDimension || field instanceof CubeSelectedTable) {
        throw new MolgenisException(
            "With 'level', select only labels and aggregates of '" + table.name() + "'");
      }
    }
  }

  private static String describe(Column column) {
    return "Column '" + column.getName() + "' of table '" + column.getTableName() + "'";
  }

  @Nullable
  private CubeSelectedField fieldAt(String path) {
    CubeSelectedField field = base;
    for (String fieldName : path.split("\\.")) {
      field = field instanceof CubeSelectedTable table ? table.fields().get(fieldName) : null;
    }
    return field;
  }

  private void checkOrderBy(String path) {
    CubeSelectedField field = fieldAt(path);
    if (field == null
        || field instanceof CubeSelectedTable
        || field instanceof SelectedAggregateMap
        || field instanceof SelectedTotalOver) {
      throw new MolgenisException(
          "orderby '" + path + "' is not a count, dimension or label that the cube selects");
    }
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
          "A cube needs a primary key on table '" + table.getTableName() + "'");
    }
  }
}
