package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.Constants.TEXT_SEARCH_COLUMN_NAME;

import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlSchemaMetadata;

/**
 * What the active user may use in a cube. Count and Aggregator have the same rights, but Aggregator
 * sees a count below 10 as 10. Each table is checked with the role in its own schema.
 */
class CubePermissions {

  private CubePermissions() {}

  static boolean seesSmallCountsAsTen(TableMetadata table) {
    return level(table) == AggregateLevel.AGGREGATOR;
  }

  static void checkCanCount(TableMetadata table) {
    if (!level(table).isAtLeast(AggregateLevel.AGGREGATOR)) {
      throw new MolgenisException(
          "A cube needs COUNT or AGGREGATOR on table '" + table.getTableName() + "'");
    }
  }

  static void checkCanView(TableMetadata table) {
    if (!canView(table)) {
      throw new MolgenisException("A cube needs VIEWER on table '" + table.getTableName() + "'");
    }
  }

  /** An enum, a boolean or a bin. */
  static void checkCanGroupBy(SelectedTable table, Column column) {
    if (table.isBase()) {
      checkCanCount(column.getTable());
    } else {
      checkCanView(column.getTable());
    }
  }

  static void checkCanFollow(SelectedTable from, Column link) {
    if (link.isOntology()) {
      checkCanCount(link.getTable());
    } else if (canView(link.getTable())) {
      checkCanCount(link.getRefTable());
    } else if (from.isBase()) {
      checkCanCount(link.getTable());
      checkCanView(link.getRefTable());
    } else {
      checkCanView(link.getTable());
    }
  }

  static void checkCanFilter(TableMetadata table, Filter filter) {
    for (Filter part : filter.getSubfilters()) {
      if (part.getOperator() == Operator.AND || part.getOperator() == Operator.OR) {
        checkCanFilter(table, part);
      } else if (isAboutTheRow(part)) {
        checkCanView(table);
      } else {
        checkCanFilterColumn(table, part);
      }
    }
  }

  private static boolean isAboutTheRow(Filter part) {
    return TEXT_SEARCH_COLUMN_NAME.equals(part.getColumn())
        || (part.getOperator() != null && part.getOperator().getName().equals(part.getColumn()));
  }

  private static void checkCanFilterColumn(TableMetadata table, Filter part) {
    Column column = table.getColumnByNameIncludingSubclasses(part.getColumn());
    if (column == null) {
      throw new MolgenisException(
          "Filter '%s' is not a column of table '%s'. Filter a linked table in the nested form, such as site: { name: ... }"
              .formatted(part.getColumn(), table.getTableName()));
    }
    boolean isNested = !part.getSubfilters().isEmpty();
    if (isNested && (part.getOperator() != null || !column.isReference())) {
      throw new MolgenisException(
          "Filter '%s' of table '%s' cannot hold a nested filter. Only a link without an operator can"
              .formatted(part.getColumn(), table.getTableName()));
    }
    if (!canView(column.getTable())) {
      checkCanCount(column.getTable());
      if (column.isReference()) {
        checkCanView(column.getRefTable());
      } else if (!isEnumOrBoolean(column)) {
        throw new MolgenisException(
            "A filter on column '%s' needs VIEWER on table '%s'"
                .formatted(column.getName(), column.getTableName()));
      }
    }
    if (isNested) {
      checkCanFilter(column.getRefTable(), part);
    }
  }

  static boolean isEnumOrBoolean(Column column) {
    ColumnType type = column.getColumnType();
    return type.isEnum() || type == ColumnType.BOOL || type == ColumnType.BOOL_ARRAY;
  }

  private static boolean canView(TableMetadata table) {
    Schema schema = schemaOf(table);
    return schema != null && PermissionEvaluator.canView(schema, table);
  }

  private static AggregateLevel level(TableMetadata table) {
    Schema schema = schemaOf(table);
    return schema == null
        ? AggregateLevel.NONE
        : PermissionEvaluator.getAggregateLevel(schema, table);
  }

  private static Schema schemaOf(TableMetadata table) {
    return ((SqlSchemaMetadata) table.getSchema()).getDatabase().getSchema(table.getSchemaName());
  }
}
