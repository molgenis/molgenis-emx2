package org.molgenis.emx2.sql.cube;

/** One thing that the user selects in a cube, with one class per kind. */
sealed interface CubeSelected
    permits CubeSelectedTable,
        CubeSelectedDimension,
        CubeSelectedLabel,
        CubeSelectedAggregate,
        CubeSelectedNumberAggregates,
        CubeSelectedTotalOver {}
