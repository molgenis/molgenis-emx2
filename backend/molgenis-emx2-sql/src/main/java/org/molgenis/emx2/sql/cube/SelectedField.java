package org.molgenis.emx2.sql.cube;

import java.util.Map;

sealed interface SelectedField
    permits SelectedTable,
        SelectedField.SelectedDimension,
        SelectedField.SelectedLabel,
        SelectedField.SelectedAggregate,
        SelectedField.SelectedAggregateMap {

  record SelectedDimension(String name, SelectedTable table, String alias, String column, Kind kind)
      implements SelectedField {

    enum Kind {
      HAS,
      VALUE,
      ELEMENT
    }
  }

  record SelectedLabel(String name, SelectedTable table, String column) implements SelectedField {}

  enum AggregateFunction {
    COUNT,
    EXISTS,
    RANGE,
    SUM,
    AVG
  }

  record SelectedAggregate(String name, AggregateFunction function, String column)
      implements SelectedField {

    boolean isRowCount() {
      return column == null;
    }
  }

  record SelectedAggregateMap(Map<String, SelectedAggregate> aggregatesByJsonFieldName)
      implements SelectedField {}
}
