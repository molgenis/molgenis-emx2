package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.field;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.BOOL_ARRAY;
import static org.molgenis.emx2.sql.SqlQuery.UNNEST_0;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.AVG;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.COUNT;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.EXISTS;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.RANGE;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.SUM;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.jooq.Field;
import org.jooq.Name;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedAggregate;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedAggregateMap;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedDimension;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedLabel;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedTotalOver;

class CubeSelection {

  static final String TOTAL_OVER = "_totalOver";

  private static final int MAX_DIMENSIONS_WITH_SUBTOTALS = 3;

  private final CubeNames tableAliases = new CubeNames();
  private final CubeNames columnAliases = new CubeNames();
  private final SelectedTable base;
  private final Query query;
  private final List<String> totalOver;
  private final Map<SelectedField, Order> orderBy = new LinkedHashMap<>();

  CubeSelection(TableMetadata table, Query query) {
    this(table, query, List.of());
  }

  /** The same cube without the dimensions that it adds together. */
  CubeSelection(TableMetadata table, Query query, List<String> totalOver) {
    this.query = requireNonNull(query);
    this.totalOver = requireNonNull(totalOver);
    this.base = toSelectedTable(null, null, table, query.getSelect(), query.getFilter());
    query.getOrderBy().keySet().forEach(this::checkOrderBy);
    totalOver.forEach(base::removeDimension);
    query
        .getOrderBy()
        .forEach(
            (path, order) -> {
              SelectedField field = fieldAt(path);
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

  SelectedTable base() {
    return base;
  }

  String[] searchTerms() {
    return query.getSearchTerms();
  }

  Map<SelectedField, Order> orderBy() {
    return orderBy;
  }

  int limit() {
    return query.getSelect().getLimit();
  }

  int offset() {
    return query.getSelect().getOffset();
  }

  Name uniqueColumnAlias(String name) {
    return columnAliases.unique(name);
  }

  Name uniqueTableAlias(String name) {
    return tableAliases.unique(name);
  }

  private SelectedTable toSelectedTable(
      SelectedTable parent,
      Column parentLinkColumn,
      TableMetadata metadata,
      SelectColumn select,
      Filter filter) {
    checkCanView(metadata);
    checkHasPrimaryKey(metadata);
    checkCanViewFilter(metadata, filter);
    SelectedTable table =
        new SelectedTable(
            tableAliases.unique(pathNameForTable(parent, metadata, select)),
            parent,
            parentLinkColumn,
            metadata,
            filter,
            columnAliases);
    if (select.getSubselect().isEmpty()) {
      throw new MolgenisException(
          "Select at least one field of '" + select.getResultKey() + "' in the cube");
    }
    for (SelectColumn field : select.getSubselect()) {
      table.addField(jsonFieldName(metadata, field), toSelectedField(table, field));
    }
    if (select.getLevel() != null) {
      checkSelectsNoDimension(table);
      Name ancestors = tableAliases.unique(table.name() + "_ancestors");
      table.setLevel(new OntologyLevel(ancestors, metadata, select.getLevel()));
    }
    if (table.fields().values().stream().anyMatch(SelectedLabel.class::isInstance)) {
      groupByPrimaryKey(table);
    }
    return table;
  }

  private static String pathNameForTable(
      SelectedTable parent, TableMetadata metadata, SelectColumn select) {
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

  private void groupByPrimaryKey(SelectedTable table) {
    List<Field<?>> keys = table.metadata().getPrimaryKeyFields();
    for (Field<?> key : keys) {
      String link = table.parentLinkColumn().getName();
      String name = keys.size() == 1 ? link : link + "." + key.getName();
      Field<Object> value = table.sourceField(key.getName());
      if (table.level() != null) {
        value = table.level().ancestorOf(value);
      }
      table.addGroupKey(new CubeColumn(columnAliases.unique(name), table, value));
    }
  }

  private SelectedField toSelectedField(SelectedTable table, SelectColumn select) {
    if (table.isBase() && select.getColumn().equals(TOTAL_OVER)) {
      return new SelectedTotalOver(totalOver);
    }
    return switch (select.getColumn()) {
      case "_count" -> toSelectedAggregate(table, COUNT, null);
      case "_exists" -> toSelectedAggregate(table, EXISTS, null);
      case "_range" -> toSelectedAggregate(table, RANGE, null);
      case "_sum" -> toSelectedAggregateMap(table, SUM, select);
      case "_avg" -> toSelectedAggregateMap(table, AVG, select);
      default -> columnToSelectedField(table, select);
    };
  }

  private SelectedAggregate toSelectedAggregate(
      SelectedTable table, AggregateFunction function, @Nullable CubeColumn column) {
    Name alias =
        column == null
            ? table.rowCountAlias()
            : columnAliases.unique(column.alias().last() + "_" + function.name().toLowerCase());
    return new SelectedAggregate(alias, function, column);
  }

  private SelectedAggregateMap toSelectedAggregateMap(
      SelectedTable table, AggregateFunction function, SelectColumn select) {
    Map<String, SelectedAggregate> result = new LinkedHashMap<>();
    for (SelectColumn selected : select.getSubselect()) {
      Column column = checkAndGetColumn(table.metadata(), selected.getColumn());
      if (!column.getColumnType().isNumericType()) {
        throw new MolgenisException(
            describe(column) + " is not a number, so a cube has no sum or average of it");
      }
      result.put(
          jsonFieldName(table.metadata(), selected),
          toSelectedAggregate(table, function, toNumberColumn(table, column)));
    }
    return new SelectedAggregateMap(result);
  }

  private CubeColumn toNumberColumn(SelectedTable table, Column column) {
    if (table.numberColumn(column.getName()) == null) {
      Name alias = columnAliases.unique(table.name() + "_" + column.getName());
      table.addNumberColumn(
          column.getName(), new CubeColumn(alias, table, table.sourceField(column.getName())));
    }
    return table.numberColumn(column.getName());
  }

  private SelectedField columnToSelectedField(SelectedTable table, SelectColumn select) {
    Column column = checkAndGetColumn(table.metadata(), select.getColumn());
    if (select.getLevel() != null) {
      checkLevel(column, select.getLevel());
    }
    if (column.isReference()) {
      return toSelectedTable(table, column, column.getRefTable(), select, select.getFilter());
    }
    if (!table.isBase() && column.isPrimaryKey()) {
      return toSelectedLabel(table, column);
    }
    ColumnType type = column.getColumnType();
    if (type.isEnum() || type == BOOL || type == BOOL_ARRAY) {
      return toSelectedDimension(table, column);
    }
    if (type.isStringyType() || isOntology(table)) {
      if (table.isBase()) {
        throw new MolgenisException(
            describe(column)
                + " cannot be a dimension. It is a label, which you can select from a linked row");
      }
      return toSelectedLabel(table, column);
    }
    if (CubeBins.hasBins(column)) {
      return toSelectedDimension(table, column);
    }
    String advice = type.isNumericType() ? " without 'cubeBins'" : "";
    throw new MolgenisException(describe(column) + " cannot be a dimension" + advice);
  }

  private SelectedLabel toSelectedLabel(SelectedTable table, Column column) {
    return new SelectedLabel(
        new CubeColumn(
            columnAliases.unique(column.getName()), table, table.sourceField(column.getName())));
  }

  private SelectedDimension toSelectedDimension(SelectedTable table, Column column) {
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
      Name elements = tableAliases.unique(table.name() + "_" + column.getName());
      table.addUnnestedArray(elements, value.as(column.getName()));
      value = field(elements.append(column.getName()));
    }
    return new SelectedDimension(
        new CubeColumn(columnAliases.unique(column.getName()), table, value), bins);
  }

  private static void checkLevel(Column column, int level) {
    if (!column.isOntology()) {
      throw new MolgenisException("'level' needs an ontology. " + describe(column) + " is not one");
    }
    if (level < 1) {
      throw new MolgenisException("'level' must be 1 or higher, not " + level);
    }
    if (column.getRefTable().getColumn(OntologyLevel.PARENT) == null) {
      throw new MolgenisException(
          "'level' needs table '" + column.getRefTableName() + "' to have a parent column");
    }
  }

  private static void checkSelectsNoDimension(SelectedTable table) {
    for (SelectedField field : table.fields().values()) {
      if (field instanceof SelectedDimension || field instanceof SelectedTable) {
        throw new MolgenisException(
            "With 'level', select only labels and aggregates of '" + table.name() + "'");
      }
    }
  }

  private static boolean isOntology(SelectedTable table) {
    return table.metadata().getTableType() == TableType.ONTOLOGIES;
  }

  private static String describe(Column column) {
    return "Column '" + column.getName() + "' of table '" + column.getTableName() + "'";
  }

  @Nullable
  private SelectedField fieldAt(String path) {
    SelectedField field = base;
    for (String fieldName : path.split("\\.")) {
      field = field instanceof SelectedTable table ? table.fields().get(fieldName) : null;
    }
    return field;
  }

  private void checkOrderBy(String path) {
    SelectedField field = fieldAt(path);
    if (field == null
        || field instanceof SelectedTable
        || field instanceof SelectedAggregateMap
        || field instanceof SelectedTotalOver) {
      throw new MolgenisException(
          "orderby '" + path + "' is not a count, dimension or label that the cube selects");
    }
  }

  private static Column checkAndGetColumn(TableMetadata table, String name) {
    Column column = table.getColumnByNameIncludingSubclasses(name);
    if (column == null) {
      throw new MolgenisException(
          "Column '" + name + "' is unknown in table '" + table.getTableName() + "'");
    }
    checkCanView(column.getTable());
    return column;
  }

  private static void checkHasPrimaryKey(TableMetadata table) {
    if (table.getPrimaryKeyFields().isEmpty()) {
      throw new MolgenisException(
          "A cube needs a primary key on table '" + table.getTableName() + "'");
    }
  }

  private static void checkCanViewFilter(TableMetadata table, Filter filter) {
    for (Filter part : filter.getSubfilters()) {
      if (part.getOperator() == Operator.AND || part.getOperator() == Operator.OR) {
        checkCanViewFilter(table, part);
        continue;
      }
      Column column = table.getColumnByNameIncludingSubclasses(part.getColumn());
      if (column != null) {
        checkCanView(column.getTable());
        if (part.getOperator() == null && column.isReference()) {
          checkCanView(column.getRefTable());
          checkCanViewFilter(column.getRefTable(), part);
        }
      }
    }
  }

  private static void checkCanView(TableMetadata table) {
    Schema schema =
        ((SqlSchemaMetadata) table.getSchema()).getDatabase().getSchema(table.getSchemaName());
    if (schema == null || !PermissionEvaluator.canView(schema, table)) {
      throw new MolgenisException("A cube needs VIEWER on table '" + table.getTableName() + "'");
    }
  }
}
