package org.molgenis.emx2.sql.groupby;

import javax.annotation.Nullable;
import org.jooq.Table;

/** The elements are the rows that a column with an array of values unnests into. */
record GroupBySelectedDimension(
    GroupByColumn column,
    String sourceColumn,
    @Nullable GroupBreaks breaks,
    @Nullable Table<?> elements)
    implements GroupBySelected {}
