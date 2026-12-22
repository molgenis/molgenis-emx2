package org.molgenis.emx2.sql.cube;

import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.jooq.Field;
import org.jooq.Name;
import org.molgenis.emx2.sql.cube.StepField.AggregateColumn;

sealed interface SelectedField
    permits SelectedTable,
        SelectedField.SelectedDimension,
        SelectedField.SelectedLabel,
        SelectedField.SelectedAggregate,
        SelectedField.SelectedAggregateMap {

  record SelectedDimension(Name alias, SelectedTable table, Field<Object> sourceField)
      implements SelectedField, StepField {}

  record SelectedLabel(Name alias, SelectedTable table, Field<Object> sourceField)
      implements SelectedField {}

  enum AggregateFunction {
    COUNT,
    EXISTS,
    RANGE,
    SUM,
    AVG
  }

  record SelectedAggregate(Name alias, AggregateFunction function, @Nullable AggregateColumn column)
      implements SelectedField {

    boolean isRowCount() {
      return column == null;
    }
  }

  record SelectedAggregateMap(Map<String, SelectedAggregate> aggregatesByJsonFieldName)
      implements SelectedField {}
}
