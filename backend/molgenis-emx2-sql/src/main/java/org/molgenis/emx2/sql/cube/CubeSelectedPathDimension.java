package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.List;
import javax.annotation.Nullable;
import org.jooq.Name;
import org.molgenis.emx2.TableMetadata;

/**
 * A {@code _by}: one dimension along one or more paths. The CTE {@code pairs} holds each pair of a
 * row and a value that any path reaches, or that every path reaches. It is null for one path with
 * one value per row, because the query then joins the tables on that path.
 */
record CubeSelectedPathDimension(
    @Nullable Name pairs,
    @Nullable CubeNamedGroups namedGroups,
    List<CubeColumn> columns,
    List<CubeSelectedPath> paths,
    boolean needsEveryPath,
    @Nullable CubeGroupBreaks breaks,
    @Nullable Label label,
    @Nullable CubeTermAncestors ancestors)
    implements CubeSelected {

  /** The text of the row where the paths end, when that is not the key itself. */
  record Label(TableMetadata metadata, Name table, String column, Name alias) {
    Label {
      requireNonNull(metadata);
      requireNonNull(table);
      requireNonNull(column);
      requireNonNull(alias);
    }
  }

  CubeSelectedPathDimension {
    requireNonNull(columns);
    requireNonNull(paths);
  }

  /** The columns of the value, after the number of the named group. */
  List<CubeColumn> valueColumns() {
    return namedGroups == null ? columns : columns.subList(1, columns.size());
  }
}
