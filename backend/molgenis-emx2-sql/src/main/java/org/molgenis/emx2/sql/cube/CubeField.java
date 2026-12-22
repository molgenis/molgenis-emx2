package org.molgenis.emx2.sql.cube;

import java.util.Map;

sealed interface CubeField
    permits CubeTable,
        CubeField.Dimension,
        CubeField.Label,
        CubeField.Measure,
        CubeField.MeasuredColumns {

  record Dimension(String name, CubeTable table, String alias, String column, Kind kind)
      implements CubeField {

    enum Kind {
      HAS,
      VALUE,
      ELEMENT
    }
  }

  record Label(String name, CubeTable table, String column) implements CubeField {}

  record Measure(String name, Function function, String column) implements CubeField {

    enum Function {
      COUNT,
      EXISTS,
      RANGE,
      SUM,
      AVG
    }

    boolean isRowCount() {
      return column == null;
    }
  }

  record MeasuredColumns(Map<String, Measure> columns) implements CubeField {}
}
