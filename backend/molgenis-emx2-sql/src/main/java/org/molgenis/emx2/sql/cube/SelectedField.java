package org.molgenis.emx2.sql.cube;

import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.jooq.Name;

sealed interface SelectedField
    permits SelectedTable,
        SelectedField.SelectedDimension,
        SelectedField.SelectedLabel,
        SelectedField.SelectedAggregate,
        SelectedField.SelectedAggregateMap {

  record SelectedDimension(CubeColumn column, @Nullable CubeBins bins) implements SelectedField {}

  record SelectedLabel(CubeColumn column) implements SelectedField {}

  enum AggregateFunction {
    COUNT,
    EXISTS,
    RANGE,
    SUM,
    AVG
  }

  record SelectedAggregate(Name alias, AggregateFunction function, @Nullable CubeColumn column)
      implements SelectedField {

    boolean isRowCount() {
      return column == null;
    }
  }

  record SelectedAggregateMap(Map<String, SelectedAggregate> aggregatesByJsonFieldName)
      implements SelectedField {}
}
