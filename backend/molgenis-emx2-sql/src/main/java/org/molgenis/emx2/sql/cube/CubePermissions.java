package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.Constants.TEXT_SEARCH_COLUMN_NAME;

import org.jetbrains.annotations.Nullable;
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
public class CubePermissions {

  private CubePermissions() {}

  static boolean seesSmallCountsAsTen(TableMetadata table) {
    return level(table) == AggregateLevel.AGGREGATOR;
  }

  public static boolean canCount(TableMetadata table) {
    return level(table).isAtLeast(AggregateLevel.AGGREGATOR);
  }

  public static boolean canView(TableMetadata table) {
    Schema schema = schemaOf(table);
    return schema != null && PermissionEvaluator.canView(schema, table);
  }

  public static boolean canSelect(TableMetadata table, boolean isBase, Column column) {
    CubeFieldType type = CubeFieldType.of(table, isBase, column);
    return type != CubeFieldType.NONE && refusalToSelect(isBase, column, type) == null;
  }

  static void checkCanSelect(TableMetadata table, boolean isBase, Column column) {
    check(refusalToSelect(isBase, column, CubeFieldType.of(table, isBase, column)));
  }

  static void checkCanCount(TableMetadata table) {
    check(refusalToCount(table));
  }

  static void checkCanView(TableMetadata table) {
    check(refusalToView(table));
  }

  private static void check(@Nullable String refusal) {
    if (refusal != null) {
      throw new MolgenisException(refusal);
    }
  }

  @Nullable
  private static String refusalToCount(TableMetadata table) {
    return canCount(table)
        ? null
        : "A cube needs COUNT or AGGREGATOR on table '" + table.getTableName() + "'";
  }

  @Nullable
  private static String refusalToView(TableMetadata table) {
    return canView(table) ? null : "A cube needs VIEWER on table '" + table.getTableName() + "'";
  }

  @Nullable
  private static String refusalToSelect(boolean isBase, Column column, CubeFieldType type) {
    boolean isEnoughToCount =
        type == CubeFieldType.VALUE || type == CubeFieldType.BIN && column.getCubeBins() != null;
    if (type == CubeFieldType.LINK) {
      return refusalToFollow(isBase, column);
    }
    return isBase && isEnoughToCount
        ? refusalToCount(column.getTable())
        : refusalToView(column.getTable());
  }

  @Nullable
  private static String refusalToFollow(boolean isFromBase, Column link) {
    if (link.isOntology()) {
      return refusalToCount(link.getTable());
    }
    if (canView(link.getTable())) {
      return refusalToCount(link.getRefTable());
    }
    if (isFromBase && canCount(link.getTable())) {
      return refusalToView(link.getRefTable());
    }
    return refusalToView(link.getTable());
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
