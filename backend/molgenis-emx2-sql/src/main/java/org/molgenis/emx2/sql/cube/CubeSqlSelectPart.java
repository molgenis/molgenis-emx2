package org.molgenis.emx2.sql.cube;

import org.jetbrains.annotations.Nullable;

/** What a part of the statement reads: the groups, one set of links, or an aggregated table. */
record CubeSqlSelectPart(@Nullable CubeSelectedTable aggregated, boolean isOneSet) {

  static final CubeSqlSelectPart GROUPS = new CubeSqlSelectPart(null, false);
  static final CubeSqlSelectPart ONE_SET = new CubeSqlSelectPart(null, true);
}
