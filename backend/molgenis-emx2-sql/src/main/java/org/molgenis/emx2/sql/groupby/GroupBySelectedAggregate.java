package org.molgenis.emx2.sql.groupby;

import javax.annotation.Nullable;
import org.jooq.Name;

/** The shown alias differs from the alias when the user sees the count rounded up to tens. */
record GroupBySelectedAggregate(
    Name alias, GroupByAggregateFunction function, @Nullable GroupByColumn column, Name shownAlias)
    implements GroupBySelected {

  boolean isRowCount() {
    return column == null;
  }

  boolean isShownRounded() {
    return !shownAlias.equals(alias);
  }
}
