package org.molgenis.emx2.sql.groupby;

import static org.molgenis.emx2.Constants.TEXT_SEARCH_COLUMN_NAME;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.PermissionDeniedException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlSchemaMetadata;

/**
 * What the active user may use in a grouped count, and in a filter through a link of any query.
 * Count, Aggregator and Range have the same rights, but only Count sees exact counts. Exists sees
 * no count, only which groups exist. Each table is checked with the role in its own schema.
 */
public final class GroupByPermissions {

  private GroupByPermissions() {}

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
    GroupByFieldType type = GroupByFieldType.of(table, isBase, column);
    return type != GroupByFieldType.NONE && getRefusalToSelect(table, column, type) == null;
  }

  static void checkSelectPermitted(TableMetadata table, boolean isBase, Column column) {
    throwIfRefused(getRefusalToSelect(table, column, GroupByFieldType.of(table, isBase, column)));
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
            ? "A sum, average, minimum or maximum needs COUNT on table '%s', which the query uses"
                .formatted(table.getTableName())
            : null);
  }

  static void checkViewPermitted(TableMetadata table) {
    throwIfRefused(getRefusalToView(table));
  }

  private static void throwIfRefused(@Nullable String refusal) {
    if (refusal != null) {
      throw new PermissionDeniedException(refusal);
    }
  }

  @Nullable
  private static String getRefusalToUse(TableMetadata table) {
    return canUse(table)
        ? null
        : "This query needs EXISTS on table '%s', or RANGE to see a count"
            .formatted(table.getTableName());
  }

  @Nullable
  private static String getRefusalToView(TableMetadata table) {
    return canView(table)
        ? null
        : "This query needs VIEWER on table '" + table.getTableName() + "'";
  }

  /**
   * The same for each table: the base table, and a linked table at any depth. A label groups by the
   * key of its row, so it needs Viewer also when it is an enum.
   */
  @Nullable
  private static String getRefusalToSelect(
      TableMetadata table, Column column, GroupByFieldType type) {
    if (type == GroupByFieldType.LINK) {
      String refusal = getRefusalToUse(column.getTable());
      return refusal != null ? refusal : getRefusalToUse(column.getRefTable());
    }
    boolean needsNoViewer =
        (type == GroupByFieldType.VALUE && isEnumOrBoolean(column))
            || (type == GroupByFieldType.BIN && column.getGroupBreaks() != null);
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

  /** A query for rows shows, searches and filters a link only when the user may view it. */
  public static boolean canViewLink(Column link) {
    return PermissionEvaluator.canViewLink(databaseOf(link.getTable()), link);
  }

  public static void checkViewLinkPermitted(Column link) {
    throwIfRefused(
        canViewLink(link)
            ? null
            : "Link '%s' needs VIEWER on table '%s', and on each table in the key of that table"
                .formatted(link.getName(), link.getRefTableName()));
  }

  public static void checkRowFilterPermitted(TableMetadata table, @Nullable Filter filter) {
    for (Filter part : withoutGroups(filter)) {
      Column column = table.getColumnByNameIncludingSubclasses(part.getColumn());
      if (!isSearchOfAllColumns(part)) {
        checkStoredNamePermitted(table, part.getColumn());
      }
      if (column != null && column.isReference()) {
        if (part.getOperator() != null) {
          checkViewLinkPermitted(column);
        }
        checkViewPermitted(column.getRefTable());
        checkRowFilterPermitted(column.getRefTable(), part);
      }
    }
  }

  /** A name that is no column can be a part of a key, such as visit.nr, or the text of all keys. */
  public static void checkStoredNamePermitted(TableMetadata table, String name) {
    if (table.getColumnByNameIncludingSubclasses(name) == null) {
      table.getColumnsIncludingSubclasses().stream()
          .filter(Column::isReference)
          .filter(link -> TEXT_SEARCH_COLUMN_NAME.equals(name) || isKeyPart(link, name))
          .forEach(GroupByPermissions::checkViewLinkPermitted);
    }
  }

  /** Such a search leaves out the keys that the user may not see. */
  private static boolean isSearchOfAllColumns(Filter part) {
    return TEXT_SEARCH_COLUMN_NAME.equals(part.getColumn()) && isSearch(part);
  }

  private static boolean isKeyPart(Column link, String name) {
    return link.getReferences().stream().anyMatch(part -> part.getColumnName().equals(name));
  }

  /** For _agg: a filter through a link needs any role on the linked table. */
  public static void checkAggregateFilterPermitted(TableMetadata table, @Nullable Filter filter) {
    for (LinkFilter part : filtersThroughLinks(table, filter)) {
      checkUsePermitted(part.link().getRefTable());
      checkAggregateFilterPermitted(part.link().getRefTable(), part.filter());
    }
  }

  private record LinkFilter(@Nullable Column link, Filter filter) {}

  private static List<LinkFilter> filtersThroughLinks(
      TableMetadata table, @Nullable Filter filter) {
    List<LinkFilter> result = new ArrayList<>();
    for (Filter part : withoutGroups(filter)) {
      Column column = table.getColumnByNameIncludingSubclasses(part.getColumn());
      if (column != null && isOnColumn(table, part) && isThroughLink(column, part)) {
        result.add(new LinkFilter(column, part));
      }
    }
    return result;
  }

  /** The parts of a filter, with the parts of each AND and OR in its place. */
  private static List<Filter> withoutGroups(@Nullable Filter filter) {
    List<Filter> result = new ArrayList<>();
    if (filter == null) {
      return result;
    }
    for (Filter part : filter.getSubfilters()) {
      if (part != null
          && (part.getOperator() == Operator.AND || part.getOperator() == Operator.OR)) {
        result.addAll(withoutGroups(part));
      } else if (part != null) {
        result.add(part);
      }
    }
    return result;
  }

  /** True when the filter needs no other table than this one. */
  static boolean isStoredIn(TableMetadata table, Filter filter) {
    return withoutGroups(filter).stream()
        .map(
            part ->
                new LinkFilter(table.getColumnByNameIncludingSubclasses(part.getColumn()), part))
        .noneMatch(part -> part.link() != null && isThroughLink(part.link(), part.filter()));
  }

  /** False for a filter on the key of a ref, because the table that holds the ref stores it. */
  private static boolean isThroughLink(Column column, Filter part) {
    boolean isNested = !part.getSubfilters().isEmpty();
    return column.isRefback()
        || (column.isReference() && isNested && !isFilterOnKey(column.getRefTable(), part));
  }

  private static boolean isFilterOnKey(TableMetadata table, Filter filter) {
    return withoutGroups(filter).stream()
        .allMatch(
            part -> !isTextSearch(part) && isOnColumn(table, part) && isPartOfKey(table, part));
  }

  private static boolean isPartOfKey(TableMetadata table, Filter part) {
    Column column = table.getColumnByNameIncludingSubclasses(part.getColumn());
    return column != null && column.isPrimaryKey() && !isThroughLink(column, part);
  }

  private static void checkLinkFilterPermitted(Column link, Filter part) {
    checkUsePermitted(link.getRefTable());
    if (!part.getSubfilters().isEmpty()) {
      checkFilterPermitted(link.getRefTable(), part);
    } else if (part.getOperator() != Operator.IS_NULL) {
      checkViewLinkPermitted(link);
    }
  }

  static void checkFilterPermitted(TableMetadata table, Filter filter) {
    for (Filter part : withoutGroups(filter)) {
      if (isOnRow(part)) {
        checkSearchPermitted(table);
      }
      if (TEXT_SEARCH_COLUMN_NAME.equals(part.getColumn()) && !isSearch(part)) {
        checkStoredNamePermitted(table, part.getColumn());
      }
      if (isOnColumn(table, part)) {
        checkFilterColumnPermitted(table, part);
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

  /** An operator in place of a column, or a text search, which ignores the column it is under. */
  private static boolean isOnRow(Filter part) {
    return isTextSearch(part) || isNamedAsItsOperator(part);
  }

  /**
   * A column can have the name of an operator. Then the query reads that column. A search with a
   * nested filter ignores the search or the nested filter, depending on the query.
   */
  private static boolean isOnColumn(TableMetadata table, Filter part) {
    if (isTextSearch(part)) {
      return !part.getSubfilters().isEmpty();
    }
    return !isNamedAsItsOperator(part)
        || table.getColumnByNameIncludingSubclasses(part.getColumn()) != null;
  }

  private static boolean isNamedAsItsOperator(Filter part) {
    return part.getOperator() != null && part.getOperator().getName().equals(part.getColumn());
  }

  private static boolean isTextSearch(Filter part) {
    return isSearch(part) || TEXT_SEARCH_COLUMN_NAME.equals(part.getColumn());
  }

  private static boolean isSearch(Filter part) {
    return part.getOperator() == Operator.TEXT_SEARCH
        || part.getOperator() == Operator.TRIGRAM_SEARCH;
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
    if (column.isReference()) {
      checkUsePermitted(column.getTable());
      checkLinkFilterPermitted(column, part);
    }
    if (isNested) {
      return;
    }
    String refusal = getRefusalToViewColumn(table, column);
    if (refusal != null) {
      checkUsePermitted(column.getTable());
      if (column.isReference()) {
        checkViewLinkPermitted(column);
      } else if (!isEnumOrBoolean(column) && !isFilterOnGroupBreaks(column, part)) {
        throw new PermissionDeniedException(
            "Filter '%s' is refused. %s%s"
                .formatted(column.getName(), refusal, adviceForBins(column)));
      }
    }
  }

  /** Without Viewer, a user can merge the bins of the model, and not split them. */
  static void checkBreaksPermitted(
      TableMetadata table, boolean isBase, Column column, GroupBreaks breaks) {
    String refusal = getRefusalToViewColumn(table, column);
    if (refusal == null) {
      return;
    }
    checkUsePermitted(column.getTable());
    boolean hasGroupBreaks =
        column.getGroupBreaks() != null
            && GroupByFieldType.of(table, isBase, column) == GroupByFieldType.BIN;
    if (!hasGroupBreaks || !breaks.mergesBinsOf(GroupBreaks.of(column))) {
      throw new PermissionDeniedException(
          "The 'breaks' of '%s' are refused. %s%s"
              .formatted(
                  column.getName(),
                  refusal,
                  hasGroupBreaks
                      ? ", or breaks that are also 'groupBreaks': "
                          + String.join(",", column.getGroupBreaks())
                      : ""));
    }
  }

  /** Such a filter shows no more than the bins that this user sees in a grouped count. */
  private static boolean isFilterOnGroupBreaks(Column column, Filter part) {
    if (part.getOperator() != Operator.IN_BIN || column.getGroupBreaks() == null) {
      return false;
    }
    GroupBreaks breaks = GroupBreaks.of(column);
    return Arrays.stream(part.getValues())
        .map(name -> GroupByBin.of(column, String.valueOf(name)))
        .flatMap(bin -> Stream.of(bin.lowerBound(), bin.upperBound()))
        .allMatch(bound -> bound == null || breaks.isBreak(bound));
  }

  private static String adviceForBins(Column column) {
    return column.getGroupBreaks() == null
        ? ""
        : ", or 'in_bin' with ends that fit 'groupBreaks' "
            + String.join(",", column.getGroupBreaks());
  }

  private static boolean readsLinkedTable(Column column, Filter part) {
    return column.isRefback() || (column.isReference() && !part.getSubfilters().isEmpty());
  }

  /** The tables that a filter goes through, with the table that stores each inherited column. */
  static List<TableMetadata> filterTables(TableMetadata table, Filter filter) {
    List<TableMetadata> result = new ArrayList<>();
    for (Filter part : withoutGroups(filter)) {
      if (isOnColumn(table, part)) {
        Column column = table.getColumnByNameIncludingSubclasses(part.getColumn());
        result.add(column.getTable());
        if (readsLinkedTable(column, part)) {
          result.addAll(linkTables(column));
          result.addAll(filterTables(column.getRefTable(), part));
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
    return databaseOf(table).getSchema(table.getSchemaName());
  }

  private static Database databaseOf(TableMetadata table) {
    return ((SqlSchemaMetadata) table.getSchema()).getDatabase();
  }
}
