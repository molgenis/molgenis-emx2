package org.molgenis.emx2.sql.cube;

import java.util.Map;

/** What a query can select in a cube. */
sealed interface CubeField
    permits CubeTable,
        CubeField.Dimension,
        CubeField.Label,
        CubeField.Measure,
        CubeField.MeasuredColumns {

  /**
   * A value the cube groups by.
   *
   * @param name its column in the SQL of the cube
   * @param table the table that holds the value
   * @param alias the SQL alias to read it from: the table, or the elements of its array
   * @param column the column to read
   */
  record Dimension(String name, CubeTable table, String alias, String column, Kind kind)
      implements CubeField {

    enum Kind {
      /** Whether the group has a row of the table. */
      HAS,
      VALUE,
      /** One element of an array column. */
      ELEMENT
    }
  }

  /** A value of a linked row, shown but not grouped by. */
  record Label(String name, CubeTable table, String column) implements CubeField {}

  /**
   * A number per group.
   *
   * @param column the summed column, or null for a count of rows
   */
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

  /** The columns selected below {@code _sum} or {@code _avg}. */
  record MeasuredColumns(Map<String, Measure> columns) implements CubeField {}
}
