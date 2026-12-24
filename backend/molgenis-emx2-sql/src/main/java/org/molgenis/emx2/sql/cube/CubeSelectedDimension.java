package org.molgenis.emx2.sql.cube;

import org.jetbrains.annotations.Nullable;
import org.jooq.Table;

/** The elements are the rows that a column with an array of values unnests into. */
record CubeSelectedDimension(
    CubeColumn column,
    String sourceColumn,
    @Nullable CubeGroupBreaks breaks,
    @Nullable Table<?> elements)
    implements CubeSelected {}
