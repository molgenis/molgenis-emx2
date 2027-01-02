package org.molgenis.emx2.sql.groupby;

import javax.annotation.Nullable;

/** What a part of the statement reads: the groups, one set of links, or an aggregated table. */
record GroupBySqlSelectPart(@Nullable GroupBySelectedTable aggregated, boolean isOneSet) {

  static final GroupBySqlSelectPart GROUPS = new GroupBySqlSelectPart(null, false);
  static final GroupBySqlSelectPart ONE_SET = new GroupBySqlSelectPart(null, true);
}
