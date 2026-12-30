package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;

import java.util.List;
import javax.annotation.Nullable;

/**
 * One path of a {@code _by}. It has a first table when it goes through links, and that table leads
 * to the others. Without links it has a dimension of the table where the {@code _by} sits.
 */
record GroupBySelectedPath(
    @Nullable GroupBySelectedTable firstTable,
    @Nullable GroupBySelectedDimension ownDimension,
    List<GroupByColumn> values,
    boolean countsParents) {

  GroupBySelectedPath {
    requireNonNull(values);
  }

  /** False for a path with a list or an array on it. */
  boolean hasOneValuePerRow() {
    return ownDimension == null
        ? tables().stream().allMatch(GroupBySelectedTable::hasOneRowPerParent)
        : ownDimension.elements() == null;
  }

  /** From the first table to the last. */
  List<GroupBySelectedTable> tables() {
    return firstTable == null ? List.of() : firstTable.withAllReadTables();
  }
}
