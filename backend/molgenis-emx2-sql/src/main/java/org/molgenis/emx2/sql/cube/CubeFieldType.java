package org.molgenis.emx2.sql.cube;

import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;

/** What a column is when you select it in a cube. */
public enum CubeFieldType {
  /** A column that leads to a linked table. */
  LINK,
  /** A dimension with one group per value. */
  VALUE,
  /** A dimension with one group per bin or per year. */
  BIN,
  /** A value of a linked row. The key of that row makes the groups. */
  LABEL,
  /** A column that a cube cannot use. */
  NONE;

  public static CubeFieldType of(TableMetadata table, boolean isBase, Column column) {
    ColumnType type = column.getColumnType();
    if (column.isReference()) {
      return LINK;
    }
    if (type == ColumnType.FILE || column.isHeading()) {
      return NONE;
    }
    if (!isBase && column.isPrimaryKey()) {
      return LABEL;
    }
    if (CubePermissions.isEnumOrBoolean(column)) {
      return VALUE;
    }
    boolean isLinkedOntology = !isBase && table.getTableType() == TableType.ONTOLOGIES;
    if (column.getGroupBreaks() != null && !isLinkedOntology) {
      return BIN;
    }
    if (isBase && (type.isStringyType() || type.isNumericType())) {
      return VALUE;
    }
    if (type.isStringyType() || isLinkedOntology) {
      return LABEL;
    }
    return CubeGroupBreaks.hasBreaks(column) ? BIN : NONE;
  }
}
