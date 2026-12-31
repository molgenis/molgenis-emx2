package org.molgenis.emx2.sql.groupby;

/** One thing that the user selects in a grouped count, with one class per kind. */
sealed interface GroupBySelected
    permits GroupBySelectedTable,
        GroupBySelectedDimension,
        GroupBySelectedPathDimension,
        GroupBySelectedLabel,
        GroupBySelectedAggregate,
        GroupBySelectedColumnAggregate {}
