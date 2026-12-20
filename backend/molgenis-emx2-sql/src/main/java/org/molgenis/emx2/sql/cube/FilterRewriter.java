package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.val;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jooq.DSLContext;
import org.jooq.impl.SQLDataType;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlQuery;

/**
 * Rewrites the filter of a cube so the database reads stored columns and constant arrays. A term
 * expansion is read once, where the filter calls a volatile function that keeps Postgres from
 * turning the surrounding EXISTS into a semijoin. A filter on the key of a ref is applied to the
 * stored foreign key, where a lookup in the referenced table hides the key's statistics.
 */
final class FilterRewriter {
  private static final int MAX_BOUND_VALUES = 10_000;
  private static final Set<Operator> RANGES = Set.of(Operator.BETWEEN, Operator.NOT_BETWEEN);
  private static final Set<Operator> SEARCHES =
      Set.of(Operator.TEXT_SEARCH, Operator.TRIGRAM_SEARCH);

  /** Below Viewer an operator is refused unless it is listed here for the kind of its column. */
  private static final Set<Operator> VALUE_OPERATORS =
      Set.of(
          Operator.EQUALS,
          Operator.NOT_EQUALS,
          Operator.IS_NULL,
          Operator.MATCH_ANY,
          Operator.MATCH_ALL);

  private static final Set<Operator> ONTOLOGY_OPERATORS =
      Set.of(
          Operator.EQUALS,
          Operator.NOT_EQUALS,
          Operator.IS_NULL,
          Operator.MATCH_ANY,
          Operator.MATCH_ALL,
          Operator.MATCH_ANY_INCLUDING_CHILDREN,
          Operator.MATCH_ANY_INCLUDING_PARENTS,
          Operator.MATCH_PATH);

  private static final Set<Operator> BIN_OPERATORS =
      Set.of(Operator.BETWEEN, Operator.NOT_BETWEEN, Operator.IS_NULL);

  private final DSLContext jooq;
  private final Map<List<Object>, String[]> expansions = new HashMap<>();

  FilterRewriter(DSLContext jooq) {
    this.jooq = jooq;
  }

  /**
   * Checks and rewrites a filter at a node. A filter may name what the selection at that node may
   * name, so below the root it follows the same permissions down the links as the selection does.
   */
  Filter resolve(Filter filter, Permissions permissions) {
    if (filter == null) {
      return null;
    }
    if (filter.getColumn() == null || isGroup(filter.getOperator())) {
      return copy(filter, resolveAll(filter, permissions));
    }
    if (filter.getOperator() != null) {
      if (!filter.getSubfilters().isEmpty()) {
        throw new MolgenisException(
            "Cube failed: filter on "
                + filter.getColumn()
                + " has an operator and also subfilters. Write a link as a nested filter, for"
                + " example site { name }");
      }
      return resolveLeaf(filter, permissions);
    }
    return resolveNested(filter, permissions);
  }

  private static boolean isGroup(Operator operator) {
    return operator == Operator.AND || operator == Operator.OR;
  }

  private List<Filter> resolveAll(Filter filter, Permissions permissions) {
    return filter.getSubfilters().stream().map(sub -> resolve(sub, permissions)).toList();
  }

  private static Filter copy(Filter filter, List<Filter> subfilters) {
    Filter copy =
        filter.getOperator() == null
            ? new FilterBean(filter.getColumn())
            : new FilterBean(filter.getOperator());
    return copy.addSubfilters(subfilters.toArray(Filter[]::new));
  }

  private Filter resolveLeaf(Filter filter, Permissions permissions) {
    Column column = permissions.column(filter.getColumn());
    if (SEARCHES.contains(filter.getOperator())) {
      permissions.readsSearch();
    }
    if (column == null && !isNamedByOperator(filter)) {
      throw noColumn(permissions.table(), filter.getColumn());
    }
    boolean link = isLink(column);
    Permissions target = link ? permissions.child(column) : null;
    if (link && target == null) {
      throw noLevel(column);
    }
    if (!permissions.isViewer()) {
      if (!allows(column, filter.getOperator(), permissions, target)) {
        throw refused(
            permissions.table(), filter.getColumn(), target == null ? permissions : target);
      }
      if (isRange(column, filter.getOperator())) {
        checkBoundaries(permissions.table(), column, filter.getValues());
        return halfOpen(filter);
      }
    }
    if (filter.getOperator() != Operator.MATCH_ANY_INCLUDING_CHILDREN) {
      return filter;
    }
    if (column == null || !column.isOntology() || column.getReferences().size() != 1) {
      return filter;
    }
    String[] terms = expand(column, filter.getValues());
    if (!column.isArray() && terms.length > MAX_BOUND_VALUES) {
      return filter;
    }
    return new FilterBean(column.getName(), Operator.MATCH_ANY, (Object[]) terms);
  }

  /** The search column and the filters that name an operator, not a column of the table. */
  private static boolean isNamedByOperator(Filter filter) {
    return Constants.TEXT_SEARCH_COLUMN_NAME.equals(filter.getColumn())
        || filter.getOperator() != null
            && filter.getOperator().getName().equals(filter.getColumn());
  }

  private static boolean isLink(Column column) {
    return column != null && SqlCubeQuery.kindOf(column) == SqlCubeQuery.Kind.LINK;
  }

  private static boolean isRange(Column column, Operator operator) {
    return column != null
        && !Permissions.isOntology(column.getTable())
        && SqlCubeQuery.kindOf(column).isBin()
        && RANGES.contains(operator);
  }

  private static Filter halfOpen(Filter filter) {
    Operator halfOpen =
        filter.getOperator() == Operator.BETWEEN
            ? Operator.BETWEEN_HALF_OPEN
            : Operator.NOT_BETWEEN_HALF_OPEN;
    return new FilterBean(filter.getColumn(), halfOpen, filter.getValues());
  }

  /**
   * Below Viewer a filter is allowed only by this list; what it does not name is refused. An open
   * node, an ontology or a lookup, takes any operator on its own columns.
   */
  private static boolean allows(
      Column column, Operator operator, Permissions permissions, Permissions target) {
    if (column == null) {
      return permissions.isOpen();
    }
    if (!isLink(column) && permissions.isOpen(column)) {
      return true;
    }
    return switch (permissions.kindAt(column)) {
      case LINK -> {
        if (!target.isOpen()) {
          yield operator == Operator.IS_NULL;
        }
        yield Permissions.isOntology(column.getRefTable())
            ? ONTOLOGY_OPERATORS.contains(operator)
            : VALUE_OPERATORS.contains(operator);
      }
      case VALUE -> VALUE_OPERATORS.contains(operator);
      case BIN_DATE, BIN_DATETIME, BIN_NUMBER -> BIN_OPERATORS.contains(operator);
      default -> false;
    };
  }

  private static void checkBoundaries(TableMetadata table, Column column, Object[] values) {
    Bins bins = Bins.of(column);
    for (int i = 0; i + 1 < values.length; i += 2) {
      boolean single =
          values[i] != null
              && values[i + 1] != null
              && String.valueOf(values[i]).equals(String.valueOf(values[i + 1]));
      for (int j = i; j <= i + 1; j++) {
        if (single || (values[j] != null && !bins.isBoundary(values[j]))) {
          throw new MolgenisException(
              "Cube failed: below Viewer a range filter on "
                  + column.getName()
                  + " of table "
                  + table.getTableName()
                  + " must start and end on a bin boundary, or be open, and must hold more than one"
                  + " value. The range is half-open like a bin: from is included, to is not."
                  + " Allowed boundaries: "
                  + bins.describeBoundaries());
        }
      }
    }
  }

  private static MolgenisException noLevel(Column link) {
    return new LevelRefusal(
        "Cube failed: filter on "
            + link.getName()
            + " leads to table "
            + link.getRefTableName()
            + ", where you may not ask whether it has rows");
  }

  private static MolgenisException noColumn(TableMetadata table, String name) {
    return new MolgenisException(
        "Cube failed: filter on "
            + name
            + " of table "
            + table.getTableName()
            + " names no column of that table. To filter on a column of a linked table, use the"
            + " nested form, for example site { name }");
  }

  private static MolgenisException refused(
      TableMetadata table, String what, Permissions permissions) {
    return new LevelRefusal(
        "Cube failed: filter on "
            + what
            + " of table "
            + table.getTableName()
            + " needs Viewer permission. Below Viewer a filter may only name an ontology, a lookup you"
            + " can view, an enum, a boolean, a range of a binned column, or is_null on a link"
            + permissions.whyClosed());
  }

  private String[] expand(Column column, Object[] values) {
    String[] names = Arrays.stream(values).map(String::valueOf).toArray(String[]::new);
    List<Object> key = List.of(column.getRefSchemaName(), column.getRefTableName(), List.of(names));
    return expansions.computeIfAbsent(
        key,
        ignored ->
            jooq.select(
                    field(
                        SqlQuery.EXPAND_TERMS,
                        SQLDataType.VARCHAR.getArrayDataType(),
                        val(column.getRefSchemaName()),
                        val(column.getRefTableName()),
                        val(names)))
                .fetchOne(0, String[].class));
  }

  private Filter resolveNested(Filter filter, Permissions permissions) {
    Column column = permissions.column(filter.getColumn());
    if (column == null) {
      throw noColumn(permissions.table(), filter.getColumn());
    }
    if (!column.isReference()) {
      throw new MolgenisException(
          "Cube failed: filter on "
              + column.getName()
              + " of table "
              + permissions.table().getTableName()
              + " is nested, but "
              + column.getName()
              + " is no link. Give it an operator, for example "
              + column.getName()
              + " { equals: ... }");
    }
    Permissions child = permissions.child(column);
    if (child == null) {
      throw noLevel(column);
    }
    if (permissions.isIdentity(column)) {
      throw refused(permissions.table(), filter.getColumn(), permissions);
    }
    List<Filter> subfilters = resolveAll(filter, child);
    Filter onKey = onForeignKey(column, subfilters, child);
    return onKey != null ? onKey : copy(filter, subfilters);
  }

  /**
   * A filter that only names the key of the referenced row holds the same rows as the filter on the
   * foreign key itself, unless the user sees only some rows of the referenced table.
   */
  private Filter onForeignKey(Column column, List<Filter> subfilters, Permissions referenced) {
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
    if (!namesKey || referenced.isRowLevelRestricted()) {
      return null;
    }
    return new FilterBean(column.getName(), Operator.MATCH_ANY, key.getValues());
  }
}
