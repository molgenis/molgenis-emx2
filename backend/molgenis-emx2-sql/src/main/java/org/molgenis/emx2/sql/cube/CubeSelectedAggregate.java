package org.molgenis.emx2.sql.cube;

import org.jetbrains.annotations.Nullable;
import org.jooq.Name;

/** The shown alias differs from the alias when the user sees the count rounded up to tens. */
record CubeSelectedAggregate(
    Name alias, CubeAggregateFunction function, @Nullable CubeColumn column, Name shownAlias)
    implements CubeSelected {

  boolean isRowCount() {
    return column == null;
  }

  boolean isShownRounded() {
    return !shownAlias.equals(alias);
  }
}
