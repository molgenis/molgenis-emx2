package org.molgenis.emx2.sql.cube;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.jooq.Name;

sealed interface SelectedField
    permits SelectedTable,
        SelectedField.SelectedDimension,
        SelectedField.SelectedLabel,
        SelectedField.SelectedAggregate,
        SelectedField.SelectedAggregateMap,
        SelectedField.SelectedTotalOver {

  record SelectedDimension(CubeColumn column, String sourceColumn, @Nullable CubeBins bins)
      implements SelectedField {}

  record SelectedLabel(CubeColumn column) implements SelectedField {}

  enum AggregateFunction {
    COUNT,
    EXISTS,
    RANGE,
    SUM,
    AVG,
    MIN,
    MAX
  }

  /** The shown alias differs from the alias when the user sees the count rounded up to tens. */
  record SelectedAggregate(
      Name alias, AggregateFunction function, @Nullable CubeColumn column, Name shownAlias)
      implements SelectedField {

    boolean isRowCount() {
      return column == null;
    }

    boolean isShownRounded() {
      return !shownAlias.equals(alias);
    }
  }

  record SelectedAggregateMap(Map<String, SelectedAggregate> aggregatesByJsonFieldName)
      implements SelectedField {}

  /** The dimensions that a subtotal adds together. A cube that gives the groups has none. */
  record SelectedTotalOver(List<String> dimensions) implements SelectedField {}
}
