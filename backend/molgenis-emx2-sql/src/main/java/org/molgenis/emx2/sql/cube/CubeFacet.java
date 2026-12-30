package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Map;
import org.jooq.Record;
import org.molgenis.emx2.SelectPath;
import org.molgenis.emx2.sql.SqlTableMetadata;

/**
 * The options of a filter with their counts: a cube with one {@code _by}, where an ontology term
 * also counts for its ancestors. Options without rows are not in the answer.
 */
public class CubeFacet extends Cube {

  private static final String FACET = "_facet";

  private final List<SelectPath> paths;

  public CubeFacet(SqlTableMetadata table, SelectPath... paths) {
    super(table, FACET);
    this.paths = List.of(requireNonNull(paths));
  }

  @Override
  CubeSelection createSelection() {
    return new CubeSelection(table(), this, paths);
  }

  @Override
  Map<String, Object> rowToJson(CubeSelection selection, Record row) {
    return CubeJson.facetOptionToJson(selection.base(), row);
  }
}
