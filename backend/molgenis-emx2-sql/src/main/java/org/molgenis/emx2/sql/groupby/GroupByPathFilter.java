package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.FilterBean;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;

/**
 * Splits the filter of a path into one filter for each table behind a link. Example: for the path
 * {@code samples.dataset}, the filter {@code samples: {type: ...}} limits the samples.
 */
final class GroupByPathFilter {

  private static final Set<Operator> ON_ONTOLOGY_TERMS =
      Set.of(
          Operator.MATCH_ANY_INCLUDING_CHILDREN,
          Operator.MATCH_ANY_INCLUDING_PARENTS,
          Operator.SEARCH_INCLUDING_PARENTS);

  private final GroupByPath path;
  private final List<Filter> filterPerLink = new ArrayList<>();

  private GroupByPathFilter(GroupByPath path) {
    this.path = requireNonNull(path);
    path.links().forEach(link -> filterPerLink.add(new FilterBean(Operator.AND)));
  }

  static List<Filter> split(GroupByPath path, Filter filter) {
    GroupByPathFilter result = new GroupByPathFilter(path);
    result.add(0, filter);
    return result.filterPerLink;
  }

  /** Adds a filter on the table after this number of links. */
  private void add(int links, @Nullable Filter part) {
    if (part == null || (isGroup(part) && part.getSubfilters().isEmpty())) {
      return;
    }
    Filter behindNextLink = findFilterBehindNextLink(links, part);
    if (behindNextLink != null) {
      add(links + 1, behindNextLink);
    } else if (part.getOperator() == Operator.AND) {
      part.getSubfilters().forEach(nested -> add(links, nested));
    } else if (containsNextLink(links, part) && !isStoredBeforeNextLink(links, part)) {
      add(links + 1, moveBehindNextLink(links, part));
    } else if (links == 0) {
      throw new MolgenisException(
          "The filter of path '%s' cannot hold '%s', because that selects rows of table '%s'. Use the filter of that table instead"
              .formatted(path, firstKey(links, part), path.start().getTableName()));
    } else {
      filterPerLink.get(links - 1).addSubfilters(part);
    }
  }

  private static boolean isGroup(Filter part) {
    return part.getOperator() == Operator.AND || part.getOperator() == Operator.OR;
  }

  /**
   * The part as a filter on the table behind the next link, or null when it is not on that link.
   */
  @Nullable
  private Filter findFilterBehindNextLink(int links, Filter part) {
    if (links == path.links().size()
        || !path.links().get(links).getName().equals(part.getColumn())) {
      return null;
    }
    if (part.getOperator() == null) {
      return FilterBean.and(List.copyOf(part.getSubfilters()));
    }
    return ON_ONTOLOGY_TERMS.contains(part.getOperator())
        ? FilterBean.f(part.getOperator(), part.getValues())
        : null;
  }

  private boolean containsNextLink(int links, @Nullable Filter part) {
    return part != null
        && (findFilterBehindNextLink(links, part) != null
            || (isGroup(part)
                && part.getSubfilters().stream()
                    .anyMatch(nested -> containsNextLink(links, nested))));
  }

  /**
   * True for an OR on the columns of one table that includes the key of the next row, such as two
   * parts of a composite key. The table before the link stores that key.
   */
  private boolean isStoredBeforeNextLink(int links, Filter part) {
    Column next = path.links().get(links);
    return links > 0
        && next.isRef()
        && !isOnlyOnNextLink(links, part)
        && GroupByPermissions.isStoredIn(path.tableAfter(links), part);
  }

  private boolean isOnlyOnNextLink(int links, Filter part) {
    return isGroup(part)
        ? part.getSubfilters().stream().allMatch(nested -> isOnlyOnNextLink(links, nested))
        : findFilterBehindNextLink(links, part) != null;
  }

  /** One OR cannot limit two tables, so each alternative must be on the next link. */
  private Filter moveBehindNextLink(int links, Filter part) {
    Filter behindNextLink = findFilterBehindNextLink(links, part);
    if (behindNextLink != null) {
      return behindNextLink;
    }
    if (!isGroup(part)) {
      throw new MolgenisException(
          "The filter of path '%s' has an '_or' across different steps: '%s' and '%s'"
              .formatted(path, path.links().get(links).getIdentifier(), firstKey(links, part)));
    }
    List<Filter> nested =
        part.getSubfilters().stream().map(filter -> moveBehindNextLink(links, filter)).toList();
    return part.getOperator() == Operator.OR ? FilterBean.or(nested) : FilterBean.and(nested);
  }

  private String firstKey(int links, Filter part) {
    Filter first = part;
    while (isGroup(first) && !first.getSubfilters().isEmpty()) {
      first = first.getSubfilters().iterator().next();
    }
    Column column = path.tableAfter(links).getColumnByNameIncludingSubclasses(first.getColumn());
    return column == null ? first.getColumn() : column.getIdentifier();
  }
}
