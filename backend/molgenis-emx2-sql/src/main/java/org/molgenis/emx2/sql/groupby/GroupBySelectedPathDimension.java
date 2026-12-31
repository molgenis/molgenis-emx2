package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.jooq.Name;
import org.molgenis.emx2.TableMetadata;

/**
 * A {@code _by}: one dimension along one or more paths. The CTE {@code pairs} holds each pair of a
 * row and a value that any path reaches. It is null for one path with one value per row, because
 * the query then joins the tables on that path.
 */
record GroupBySelectedPathDimension(
    @Nullable Name pairs,
    @Nullable NamedGroups namedGroups,
    List<GroupByColumn> columns,
    List<GroupBySelectedPath> paths,
    @Nullable GroupBreaks breaks,
    @Nullable Label label,
    @Nullable GroupByOntologyLevel parents,
    Map<String, Name> termFields)
    implements GroupBySelected {

  /** The text of the row where the paths end, when that is not the key itself. */
  record Label(TableMetadata metadata, Name table, String column, Name alias) {
    Label {
      requireNonNull(metadata);
      requireNonNull(table);
      requireNonNull(column);
      requireNonNull(alias);
    }
  }

  /** A term field without a column answers null, because the value is not an ontology term. */
  GroupBySelectedPathDimension {
    requireNonNull(columns);
    requireNonNull(paths);
    requireNonNull(termFields);
  }

  /** True when only the children of one term count, so other rows have no group. */
  boolean leavesOutRowsWithoutValue() {
    return parents != null && parents.childrenOf() != null;
  }

  /** The columns of the value, after the number of the named group. */
  List<GroupByColumn> valueColumns() {
    return namedGroups == null ? columns : columns.subList(1, columns.size());
  }
}
