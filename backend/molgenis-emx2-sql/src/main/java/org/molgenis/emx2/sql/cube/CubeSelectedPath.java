package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.List;
import javax.annotation.Nullable;

/**
 * One path of a {@code _by}. It has a first table when it goes through links, and that table leads
 * to the others. Without links it has a dimension of the table where the {@code _by} sits.
 */
record CubeSelectedPath(
    @Nullable CubeSelectedTable firstTable,
    @Nullable CubeSelectedDimension ownDimension,
    List<CubeColumn> values) {

  CubeSelectedPath {
    requireNonNull(values);
  }

  /** False for a path with a list or an array on it. */
  boolean hasOneValuePerRow() {
    return ownDimension == null
        ? tables().stream().allMatch(CubeSelectedTable::hasOneRowPerParent)
        : ownDimension.elements() == null;
  }

  /** From the first table to the last. */
  List<CubeSelectedTable> tables() {
    return firstTable == null ? List.of() : firstTable.withAllReadTables();
  }
}
