package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.BOOL_ARRAY;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.AVG;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.COUNT;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.EXISTS;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.RANGE;
import static org.molgenis.emx2.sql.cube.SelectedField.AggregateFunction.SUM;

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
import org.molgenis.emx2.sql.cube.StepField.AggregateColumn;

class CubeSelection {

  private final CubeNames tableAliases = new CubeNames();
  private final CubeNames columnAliases = new CubeNames();
  private final SelectedTable root;
  private final Query query;
  private final Map<SelectedField, Order> orderBy = new LinkedHashMap<>();

  CubeSelection(TableMetadata table, Query query) {
    this.query = query;
    this.root = toSelectedTable(null, null, table, query.getSelect(), query.getFilter());
    query.getOrderBy().forEach((path, order) -> orderBy.put(orderByField(path), order));
  }

  SelectedTable root() {
    return root;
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
    return parent.isRoot() ? select.getResultKey() : parent.name() + "_" + select.getResultKey();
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
      table.addGroupKey(
          new SelectedDimension(
              columnAliases.unique(name), table, table.sourceField(key.getName())));
    }
  }

  private SelectedField toSelectedField(SelectedTable table, SelectColumn select) {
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
      SelectedTable table, AggregateFunction function, @Nullable AggregateColumn column) {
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
          toSelectedAggregate(table, function, toAggregateColumn(table, column)));
    }
    return new SelectedAggregateMap(result);
  }

  private AggregateColumn toAggregateColumn(SelectedTable table, Column column) {
    if (table.aggregateColumn(column.getName()) == null) {
      Name alias = columnAliases.unique(table.name() + "_" + column.getName());
      table.addAggregateColumn(
          column.getName(), new AggregateColumn(alias, table, table.sourceField(column.getName())));
    }
    return table.aggregateColumn(column.getName());
  }

  private SelectedField columnToSelectedField(SelectedTable table, SelectColumn select) {
    Column column = checkAndGetColumn(table.metadata(), select.getColumn());
    if (select.getLevel() != null) {
      throw new MolgenisException("A cube does not support 'level' yet");
    }
    if (column.isReference()) {
      return toSelectedTable(table, column, column.getRefTable(), select, select.getFilter());
    }
    if (!table.isRoot() && column.isPrimaryKey()) {
      return toSelectedLabel(table, column);
    }
    ColumnType type = column.getColumnType();
    if (type.isEnum() || type == BOOL || type == BOOL_ARRAY) {
      return toSelectedDimension(table, column);
    }
    if (type.isStringyType() || isOntology(table)) {
      if (table.isRoot()) {
        throw new MolgenisException(
            describe(column)
                + " cannot be a dimension. It is a label, which you can select from a linked row");
      }
      return toSelectedLabel(table, column);
    }
    throw new MolgenisException(describe(column) + " cannot be a dimension");
  }

  private SelectedLabel toSelectedLabel(SelectedTable table, Column column) {
    return new SelectedLabel(
        columnAliases.unique(column.getName()), table, table.sourceField(column.getName()));
  }

  private SelectedDimension toSelectedDimension(SelectedTable table, Column column) {
    Field<Object> sourceField = table.sourceField(column.getName());
    if (column.getColumnType().isArray()) {
      Name elements = tableAliases.unique(table.name() + "_" + column.getName());
      table.addUnnestedArray(elements, sourceField);
      sourceField = field(elements.append(column.getName()));
    }
    return new SelectedDimension(columnAliases.unique(column.getName()), table, sourceField);
  }

  private static boolean isOntology(SelectedTable table) {
    return table.metadata().getTableType() == TableType.ONTOLOGIES;
  }

  private static String describe(Column column) {
    return "Column '" + column.getName() + "' of table '" + column.getTableName() + "'";
  }

  private SelectedField orderByField(String path) {
    SelectedField field = root;
    for (String step : path.split("\\.")) {
      field = field instanceof SelectedTable table ? table.fields().get(step) : null;
    }
    if (field == null || field instanceof SelectedTable || field instanceof SelectedAggregateMap) {
      throw new MolgenisException(
          "orderby '" + path + "' is not a count, dimension or label that the cube selects");
    }
    return field;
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
