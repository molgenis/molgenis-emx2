package org.molgenis.emx2.sql.groupby;

import static org.molgenis.emx2.Constants.TEXT_SEARCH_COLUMN_NAME;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.PermissionDeniedException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlSchemaMetadata;

/**
 * What the active user may see of a link, and use in a filter through a link. Each table is checked
 * with the role in its own schema.
 */
public final class GroupByPermissions {

  private GroupByPermissions() {}

  public static boolean canUse(TableMetadata table) {
    return level(table).isAtLeast(AggregateLevel.EXISTS);
  }

  public static boolean canView(TableMetadata table) {
    Schema schema = schemaOf(table);
    return schema != null && PermissionEvaluator.canView(schema, table);
  }

  static void checkUsePermitted(TableMetadata table) {
    throwIfRefused(getRefusalToUse(table));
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
