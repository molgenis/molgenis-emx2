package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.BOOL_ARRAY;
import static org.molgenis.emx2.sql.cube.CubeField.Dimension.Kind.ELEMENT;
import static org.molgenis.emx2.sql.cube.CubeField.Dimension.Kind.VALUE;
import static org.molgenis.emx2.sql.cube.CubeField.Measure.Function.AVG;
import static org.molgenis.emx2.sql.cube.CubeField.Measure.Function.COUNT;
import static org.molgenis.emx2.sql.cube.CubeField.Measure.Function.EXISTS;
import static org.molgenis.emx2.sql.cube.CubeField.Measure.Function.RANGE;
import static org.molgenis.emx2.sql.cube.CubeField.Measure.Function.SUM;
import static org.molgenis.emx2.utils.TypeUtils.convertToCamelCase;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.Field;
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
import org.molgenis.emx2.sql.cube.CubeField.Dimension;
import org.molgenis.emx2.sql.cube.CubeField.Label;
import org.molgenis.emx2.sql.cube.CubeField.Measure;
import org.molgenis.emx2.sql.cube.CubeField.MeasuredColumns;

/** The checked request of a cube: its root, and what the query selects from it. */
class CubeSelection {

  private final CubeNames aliases = new CubeNames();
  private final CubeNames columns = new CubeNames();
  private final CubeTable root;
  private final Query query;
  private final Map<CubeField, Order> orderBy = new LinkedHashMap<>();

  CubeSelection(TableMetadata table, Query query) {
    this.query = query;
    this.root = readTable(null, null, table, query.getSelect(), query.getFilter());
    query.getOrderBy().forEach((path, order) -> orderBy.put(selectedField(path), order));
  }

  CubeTable root() {
    return root;
  }

  String[] searchTerms() {
    return query.getSearchTerms();
  }

  Map<CubeField, Order> orderBy() {
    return orderBy;
  }

  int limit() {
    return query.getSelect().getLimit();
  }

  int offset() {
    return query.getSelect().getOffset();
  }

  /** A table alias that no other table in the SQL of the cube has. */
  String uniqueAlias(String name) {
    return aliases.unique(name);
  }

  private CubeTable readTable(
      CubeTable parent, Column link, TableMetadata metadata, SelectColumn select, Filter filter) {
    checkCanView(metadata);
    checkFilter(metadata, filter);
    CubeTable table =
        new CubeTable(
            aliases.unique(pathOf(parent, metadata, select)),
            parent,
            link,
            metadata,
            filter,
            columns);
    if (select.getSubselect().isEmpty()) {
      throw new MolgenisException(
          "Select at least one field of '" + select.getResultKey() + "' in the cube");
    }
    for (SelectColumn field : select.getSubselect()) {
      table.addField(resultKey(field), readField(table, field));
    }
    if (table.fields().values().stream().anyMatch(Label.class::isInstance)) {
      addGroupKey(table);
    }
    if (!table.isRoot() && !table.measures().isEmpty()) {
      throw new MolgenisException("A cube does not measure linked tables yet");
    }
    return table;
  }

  private static String pathOf(CubeTable parent, TableMetadata metadata, SelectColumn select) {
    if (parent == null) {
      return metadata.getTableName();
    }
    return parent.isRoot() ? select.getResultKey() : parent.name() + "_" + select.getResultKey();
  }

  private static String resultKey(SelectColumn select) {
    return select.getAlias() == null ? convertToCamelCase(select.getColumn()) : select.getAlias();
  }

  private void addGroupKey(CubeTable table) {
    List<Field<?>> keys = table.metadata().getPrimaryKeyFields();
    for (Field<?> key : keys) {
      String link = table.link().getName();
      String name = keys.size() == 1 ? link : link + "." + key.getName();
      table.addGroupKey(columns.unique(name), key.getName());
    }
  }

  private CubeField readField(CubeTable table, SelectColumn select) {
    return switch (select.getColumn()) {
      case "_count" -> rowCount(table, COUNT);
      case "_exists" -> rowCount(table, EXISTS);
      case "_range" -> rowCount(table, RANGE);
      case "_sum" -> measuredColumns(table, SUM, select);
      case "_avg" -> measuredColumns(table, AVG, select);
      default -> readColumn(table, select);
    };
  }

  private static Measure rowCount(CubeTable table, Measure.Function function) {
    return new Measure(table.rowCountName(), function, null);
  }

  private MeasuredColumns measuredColumns(
      CubeTable table, Measure.Function function, SelectColumn select) {
    Map<String, Measure> result = new LinkedHashMap<>();
    for (SelectColumn selected : select.getSubselect()) {
      Column column = checkedColumn(table.metadata(), selected.getColumn());
      if (!column.getColumnType().isNumericType()) {
        throw new MolgenisException(
            describe(column) + " is not a number, so a cube has no sum or average of it");
      }
      String path = table.name() + "_" + column.getName();
      String name = columns.unique(path + "_" + function.name().toLowerCase());
      result.put(resultKey(selected), new Measure(name, function, column.getName()));
    }
    return new MeasuredColumns(result);
  }

  private CubeField readColumn(CubeTable table, SelectColumn select) {
    Column column = checkedColumn(table.metadata(), select.getColumn());
    if (select.getLevel() != null) {
      throw new MolgenisException("A cube does not support 'level' yet");
    }
    if (column.isReference()) {
      if (!column.isRef()) {
        throw new MolgenisException("A cube does not follow lists yet");
      }
      return readTable(table, column, column.getRefTable(), select, select.getFilter());
    }
    if (!table.isRoot() && column.isPrimaryKey()) {
      return label(table, column);
    }
    ColumnType type = column.getColumnType();
    if (type.isEnum() || type == BOOL || type == BOOL_ARRAY) {
      return type.isArray()
          ? dimension(table, column, aliases.unique(table.name() + "_" + column.getName()), ELEMENT)
          : dimension(table, column, table.name(), VALUE);
    }
    if (type.isStringyType() || isOntology(table)) {
      if (table.isRoot()) {
        throw new MolgenisException(
            describe(column)
                + " cannot be a dimension. It is a label, which you can select from a linked row");
      }
      return label(table, column);
    }
    throw new MolgenisException(describe(column) + " cannot be a dimension");
  }

  private Label label(CubeTable table, Column column) {
    return new Label(columns.unique(column.getName()), table, column.getName());
  }

  private Dimension dimension(CubeTable table, Column column, String alias, Dimension.Kind kind) {
    return new Dimension(columns.unique(column.getName()), table, alias, column.getName(), kind);
  }

  private static boolean isOntology(CubeTable table) {
    return table.metadata().getTableType() == TableType.ONTOLOGIES;
  }

  private static String describe(Column column) {
    return "Column '" + column.getName() + "' of table '" + column.getTableName() + "'";
  }

  /** Finds what the query selects at a path such as {@code samples.type.name}. */
  private CubeField selectedField(String path) {
    CubeField field = root;
    for (String step : path.split("\\.")) {
      field = field instanceof CubeTable table ? table.fields().get(step) : null;
    }
    if (field == null || field instanceof CubeTable || field instanceof MeasuredColumns) {
      throw new MolgenisException(
          "orderby '" + path + "' is not a count, dimension or label that the cube selects");
    }
    return field;
  }

  private static Column checkedColumn(TableMetadata table, String name) {
    Column column = table.getColumnByNameIncludingSubclasses(name);
    if (column == null) {
      throw new MolgenisException(
          "Column '" + name + "' is unknown in table '" + table.getTableName() + "'");
    }
    checkCanView(column.getTable());
    return column;
  }

  private static void checkFilter(TableMetadata table, Filter filter) {
    for (Filter part : filter.getSubfilters()) {
      if (part.getOperator() == Operator.AND || part.getOperator() == Operator.OR) {
        checkFilter(table, part);
        continue;
      }
      Column column = table.getColumnByNameIncludingSubclasses(part.getColumn());
      if (column != null) {
        checkCanView(column.getTable());
        if (part.getOperator() == null && column.isReference()) {
          checkCanView(column.getRefTable());
          checkFilter(column.getRefTable(), part);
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
