package org.molgenis.emx2;

import static java.util.Objects.requireNonNull;

/**
 * A path from a table to a column, for a dimension of a grouped count: the names of the links with
 * a dot between them, and last the column with the values. The filter limits the rows of those
 * links.
 */
public record SelectPath(String path, Filter filter) {

  public SelectPath {
    requireNonNull(path);
    requireNonNull(filter);
  }

  public static SelectPath path(String path, Filter... filters) {
    return new SelectPath(path, FilterBean.and(filters));
  }
}
