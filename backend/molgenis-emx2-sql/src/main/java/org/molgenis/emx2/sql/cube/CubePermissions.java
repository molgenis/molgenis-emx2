package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.Constants.TEXT_SEARCH_COLUMN_NAME;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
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
public final class CubePermissions {

  private CubePermissions() {}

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

  public static boolean canSearch(TableMetadata table) {
    return getRefusalToSearch(table) == null;
  }

  static boolean isRowLevelRestricted(TableMetadata table) {
    Schema schema = schemaOf(table);
    return schema == null || PermissionEvaluator.isRowLevelRestricted(schema, table);
  }

  public static boolean canSelect(TableMetadata table, boolean isBase, Column column) {
    CubeFieldType type = CubeFieldType.of(table, isBase, column);
    return type != CubeFieldType.NONE && getRefusalToSelect(table, column, type) == null;
  }

  static void checkSelectPermitted(TableMetadata table, boolean isBase, Column column) {
    throwIfRefused(getRefusalToSelect(table, column, CubeFieldType.of(table, isBase, column)));
  }

  static void checkUsePermitted(TableMetadata table) {
    throwIfRefused(getRefusalToUse(table));
  }

  static void checkCountPermitted(TableMetadata table) {
    throwIfRefused(
        canCount(table) ? null : "A count needs RANGE on table '" + table.getTableName() + "'");
  }

  static void checkExactCountPermitted(TableMetadata table) {
    throwIfRefused(
        hasRoundedCounts(table)
            ? "A sum, average, minimum or maximum needs COUNT on table '%s', which the cube uses"
                .formatted(table.getTableName())
            : null);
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

  /**
   * The same for each table: the base table, and a linked table at any depth. A label groups by the
   * key of its row, so it needs Viewer also when it is an enum.
   */
  @Nullable
  private static String getRefusalToSelect(TableMetadata table, Column column, CubeFieldType type) {
    if (type == CubeFieldType.LINK) {
      String refusal = getRefusalToUse(column.getTable());
      return refusal != null ? refusal : getRefusalToUse(column.getRefTable());
    }
    boolean needsNoViewer =
        (type == CubeFieldType.VALUE && isEnumOrBoolean(column))
            || (type == CubeFieldType.BIN && column.getGroupBreaks() != null);
    return needsNoViewer
        ? getRefusalToUse(column.getTable())
        : getRefusalToViewColumn(table, column);
  }

  /** Every role may view an ontology, but not the data table that inherits its columns. */
  @Nullable
  private static String getRefusalToViewColumn(TableMetadata table, Column column) {
    String refusal = getRefusalToView(column.getTable());
    return refusal != null ? refusal : getRefusalToView(table);
  }

  static void checkViewPermitted(TableMetadata table, Column column) {
    throwIfRefused(getRefusalToViewColumn(table, column));
  }

  static void checkFilterPermitted(TableMetadata table, Filter filter) {
    for (Filter part : filter.getSubfilters()) {
      if (isGroup(part)) {
        checkFilterPermitted(table, part);
      } else if (isColumnFilter(part)) {
        checkFilterColumnPermitted(table, part);
      } else {
        checkSearchPermitted(table);
      }
    }
  }

  static void checkSearchPermitted(TableMetadata table) {
    throwIfRefused(getRefusalToSearch(table));
  }

  /** A text search also reads the tables that this table inherits from. */
  @Nullable
  private static String getRefusalToSearch(TableMetadata table) {
    String refusal = getRefusalToView(table);
    TableMetadata inherited = table.getInheritedTable();
    return refusal != null || inherited == null ? refusal : getRefusalToSearch(inherited);
  }

  private static boolean isGroup(Filter part) {
    return part.getOperator() == Operator.AND || part.getOperator() == Operator.OR;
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

  private static void checkFilterColumnPermitted(TableMetadata table, Filter part) {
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
    if (isNested) {
      checkUsePermitted(column.getTable());
      checkUsePermitted(column.getRefTable());
      checkFilterPermitted(column.getRefTable(), part);
      return;
    }
    if (column.isRefback() && part.getOperator() != Operator.IS_NULL) {
      checkViewPermitted(column.getRefTable());
    }
    String refusal = getRefusalToViewColumn(table, column);
    if (refusal != null) {
      checkUsePermitted(column.getTable());
      if (column.isReference()) {
        checkViewPermitted(column.getRefTable());
      } else if (!isEnumOrBoolean(column)) {
        throw new MolgenisException(
            "Filter '%s' is refused. %s".formatted(column.getName(), refusal));
      }
    }
  }

  /** The tables that a filter goes through, with the table that stores each inherited column. */
  static List<TableMetadata> filterTables(TableMetadata table, Filter filter) {
    List<TableMetadata> result = new ArrayList<>();
    for (Filter part : filter.getSubfilters()) {
      if (isGroup(part)) {
        result.addAll(filterTables(table, part));
      } else if (isColumnFilter(part)) {
        Column column = table.getColumnByNameIncludingSubclasses(part.getColumn());
        result.add(column.getTable());
        if (!part.getSubfilters().isEmpty()) {
          result.addAll(linkTables(column));
          result.addAll(filterTables(column.getRefTable(), part));
        } else if (column.isRefback() && canUse(column.getRefTable())) {
          // without a role there, this filter works as in the row query, which gives the rows
          result.addAll(linkTables(column));
        }
      }
    }
    return result;
  }

  /** The tables that a link reads. The table that a refback points to can inherit the column. */
  static List<TableMetadata> linkTables(Column link) {
    TableMetadata storesLink =
        link.isRefback() ? link.getRefBackColumn().getTable() : link.getTable();
    return List.of(link.getTable(), storesLink, link.getRefTable());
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
