package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.val;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.jooq.impl.SQLDataType;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;

/**
 * Rewrites the filter of a cube so the database reads stored columns and constant arrays. A term
 * expansion is read once, where the filter calls a volatile function that keeps Postgres from
 * turning the surrounding EXISTS into a semijoin. A filter on the key of a ref is applied to the
 * stored foreign key, where a lookup in the referenced table hides the key's statistics.
 */
final class SqlCubeFilter {
  private static final String EXPAND_TERMS =
      "\"MOLGENIS\".get_terms_including_children({0},{1},{2})";
  private static final int MAX_BOUND_VALUES = 10_000;

  private final DSLContext jooq;
  private final Database database;
  private final Map<List<Object>, String[]> expansions = new HashMap<>();

  SqlCubeFilter(DSLContext jooq, Database database) {
    this.jooq = jooq;
    this.database = database;
  }

  Filter resolve(TableMetadata table, Filter filter) {
    if (filter == null) {
      return null;
    }
    if (filter.getColumn() == null) {
      return copy(filter, resolveAll(table, filter));
    }
    if (filter.getOperator() != null) {
      return resolveLeaf(table, filter);
    }
    return resolveNested(table, filter);
  }

  private List<Filter> resolveAll(TableMetadata table, Filter filter) {
    return filter.getSubfilters().stream().map(sub -> resolve(table, sub)).toList();
  }

  private static Filter copy(Filter filter, List<Filter> subfilters) {
    Filter copy =
        filter.getOperator() == null
            ? new FilterBean(filter.getColumn())
            : new FilterBean(filter.getOperator());
    return copy.addSubfilters(subfilters.toArray(Filter[]::new));
  }

  private Filter resolveLeaf(TableMetadata table, Filter filter) {
    if (isRangeBelowViewer(table, filter)) {
      Operator halfOpen =
          filter.getOperator() == Operator.BETWEEN
              ? Operator.BETWEEN_HALF_OPEN
              : Operator.NOT_BETWEEN_HALF_OPEN;
      return new FilterBean(filter.getColumn(), halfOpen, filter.getValues());
    }
    if (filter.getOperator() != Operator.MATCH_ANY_INCLUDING_CHILDREN) {
      return filter;
    }
    Column column = table.getColumnByNameIncludingSubclasses(filter.getColumn());
    if (column == null || !column.isOntology() || column.getReferences().size() != 1) {
      return filter;
    }
    String[] terms = expand(column, filter.getValues());
    if (!column.isArray() && terms.length > MAX_BOUND_VALUES) {
      return filter;
    }
    return new FilterBean(column.getName(), Operator.MATCH_ANY, (Object[]) terms);
  }

  private boolean isRangeBelowViewer(TableMetadata table, Filter filter) {
    if (filter.getOperator() != Operator.BETWEEN && filter.getOperator() != Operator.NOT_BETWEEN) {
      return false;
    }
    Column column = table.getColumnByNameIncludingSubclasses(filter.getColumn());
    return column != null
        && CubeBins.of(column) != null
        && CubeGrant.levelOf(database, table) != CubeGrant.Level.VIEWER;
  }

  private String[] expand(Column column, Object[] values) {
    String[] names = Arrays.stream(values).map(String::valueOf).toArray(String[]::new);
    List<Object> key = List.of(column.getRefSchemaName(), column.getRefTableName(), List.of(names));
    return expansions.computeIfAbsent(
        key,
        ignored ->
            jooq.select(
                    field(
                        EXPAND_TERMS,
                        SQLDataType.VARCHAR.getArrayDataType(),
                        val(column.getRefSchemaName()),
                        val(column.getRefTableName()),
                        val(names)))
                .fetchOne(0, String[].class));
  }

  private Filter resolveNested(TableMetadata table, Filter filter) {
    Column column = table.getColumnByNameIncludingSubclasses(filter.getColumn());
    if (column == null || !column.isReference()) {
      return filter;
    }
    List<Filter> subfilters = resolveAll(column.getRefTable(), filter);
    Filter onKey = onForeignKey(column, subfilters);
    return onKey != null ? onKey : copy(filter, subfilters);
  }

  /**
   * A filter that only names the key of the referenced row holds the same rows as the filter on the
   * foreign key itself, unless the user sees only some rows of the referenced table.
   */
  private Filter onForeignKey(Column column, List<Filter> subfilters) {
    if (!column.isRef() || column.getReferences().size() != 1 || subfilters.size() != 1) {
      return null;
    }
    Filter key = subfilters.get(0);
    Reference reference = column.getReferences().get(0);
    boolean namesKey =
        reference.getReferencedColumnName().equals(key.getColumn())
            && key.getSubfilters().isEmpty()
            && (key.getOperator() == Operator.EQUALS || key.getOperator() == Operator.MATCH_ANY)
            && key.getValues().length > 0;
    if (!namesKey || isRowLevelRestricted(column.getRefTable())) {
      return null;
    }
    return new FilterBean(column.getName(), Operator.MATCH_ANY, key.getValues());
  }

  private boolean isRowLevelRestricted(TableMetadata table) {
    Schema own = database.getSchema(table.getSchemaName());
    return own == null || PermissionEvaluator.isRowLevelRestricted(own, table);
  }
}
