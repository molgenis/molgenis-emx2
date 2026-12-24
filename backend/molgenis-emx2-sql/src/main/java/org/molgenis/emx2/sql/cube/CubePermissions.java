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
 * What the active user may use in a cube. Count, Aggregator and Range have the same rights, but
 * only Count sees exact counts. Exists sees no count, only which groups exist. Each table is
 * checked with the role in its own schema.
 */
public class CubePermissions {

  private CubePermissions() {}

  // REVIEW 0240: was seesRoundedCounts.
  static boolean hasRoundedCounts(TableMetadata table) {
    return !level(table).isAtLeast(AggregateLevel.COUNT);
  }

  public static boolean canUse(TableMetadata table) {
    return level(table).isAtLeast(AggregateLevel.EXISTS);
  }

  public static boolean canCount(TableMetadata table) {
    return level(table).isAtLeast(AggregateLevel.RANGE);
  }

  public static boolean canView(TableMetadata table) {
    Schema schema = schemaOf(table);
    return schema != null && PermissionEvaluator.canView(schema, table);
  }

  static boolean isRowLevelRestricted(TableMetadata table) {
    Schema schema = schemaOf(table);
    return schema == null || PermissionEvaluator.isRowLevelRestricted(schema, table);
  }

  public static boolean canSelect(TableMetadata table, boolean isBase, Column column) {
    CubeFieldType type = CubeFieldType.of(table, isBase, column);
    return type != CubeFieldType.NONE && getRefusalToSelect(isBase, column, type) == null;
  }

  static void checkSelectPermitted(TableMetadata table, boolean isBase, Column column) {
    throwIfRefused(getRefusalToSelect(isBase, column, CubeFieldType.of(table, isBase, column)));
  }

  static void checkUsePermitted(TableMetadata table) {
    throwIfRefused(getRefusalToUse(table));
  }

  static void checkCountPermitted(TableMetadata table) {
    throwIfRefused(
        canCount(table) ? null : "A count needs RANGE on table '" + table.getTableName() + "'");
  }

  static void checkViewPermitted(TableMetadata table) {
    throwIfRefused(getRefusalToView(table));
  }

  private static void throwIfRefused(@Nullable String refusal) {
    if (refusal != null) {
      throw new MolgenisException(refusal);
    }
  }

  @Nullable
  private static String getRefusalToUse(TableMetadata table) {
    return canUse(table)
        ? null
        : "A cube needs EXISTS on table '%s', or RANGE to see a count"
            .formatted(table.getTableName());
  }

  @Nullable
  private static String getRefusalToView(TableMetadata table) {
    return canView(table) ? null : "A cube needs VIEWER on table '" + table.getTableName() + "'";
  }

  @Nullable
  private static String getRefusalToSelect(boolean isBase, Column column, CubeFieldType type) {
    boolean needsNoViewer =
        isEnumOrBoolean(column) || (type == CubeFieldType.BIN && column.getGroupBreaks() != null);
    if (type == CubeFieldType.LINK) {
      return getRefusalToFollow(isBase, column);
    }
    return isBase && needsNoViewer
        ? getRefusalToUse(column.getTable())
        : getRefusalToView(column.getTable());
  }

  /**
   * Following a link needs Viewer on the table that holds it, and Exists on the table it points to.
   * From the base table, Exists is enough with Viewer on the table that the link points to.
   */
  @Nullable
  private static String getRefusalToFollow(boolean isFromBase, Column link) {
    if (link.isOntology()) {
      return getRefusalToUse(link.getTable());
    }
    if (canView(link.getTable())) {
      return getRefusalToUse(link.getRefTable());
    }
    if (isFromBase && canUse(link.getTable())) {
      return getRefusalToView(link.getRefTable());
    }
    return getRefusalToView(link.getTable());
  }

  static void checkFilterPermitted(TableMetadata table, boolean isBase, Filter filter) {
    for (Filter part : filter.getSubfilters()) {
      if (part.getOperator() == Operator.AND || part.getOperator() == Operator.OR) {
        checkFilterPermitted(table, isBase, part);
      } else if (isColumnFilter(part)) {
        checkFilterColumnPermitted(table, isBase, part);
      } else {
        checkSearchPermitted(table);
      }
    }
  }

  // REVIEW 0240: new.
  /** A text search also reads the tables that this table inherits from. */
  static void checkSearchPermitted(TableMetadata table) {
    for (TableMetadata searched = table;
        searched != null;
        searched = searched.getInheritedTable()) {
      checkViewPermitted(searched);
    }
  }

  /**
   * False for a filter on the whole row: an operator in place of a column, or a text search, which
   * ignores the column it is under.
   */
  private static boolean isColumnFilter(Filter part) {
    Operator operator = part.getOperator();
    boolean isOperatorOnRow = operator != null && operator.getName().equals(part.getColumn());
    boolean isTextSearch =
        operator == Operator.TEXT_SEARCH
            || operator == Operator.TRIGRAM_SEARCH
            || TEXT_SEARCH_COLUMN_NAME.equals(part.getColumn());
    return !isOperatorOnRow && !isTextSearch;
  }

  private static void checkFilterColumnPermitted(TableMetadata table, boolean isBase, Filter part) {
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
    if (!isBase) {
      checkViewPermitted(column.getTable());
    }
    if (!canView(column.getTable())) {
      checkUsePermitted(column.getTable());
      if (column.isReference()) {
        checkViewPermitted(column.getRefTable());
      } else if (!isEnumOrBoolean(column)) {
        throw new MolgenisException(
            "A filter on column '%s' needs VIEWER on table '%s'"
                .formatted(column.getName(), column.getTableName()));
      }
    }
    if (isNested) {
      checkFilterPermitted(column.getRefTable(), false, part);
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
