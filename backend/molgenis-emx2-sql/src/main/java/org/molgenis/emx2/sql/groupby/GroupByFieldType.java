package org.molgenis.emx2.sql.groupby;

import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;

/** What a column is when you select it in a grouped count. */
public enum GroupByFieldType {
  /** A column that leads to a linked table. */
  LINK,
  /** A dimension with one group per value. */
  VALUE,
  /** A dimension with one group per bin or per year. */
  BIN,
  /** A value of a linked row. The key of that row makes the groups. */
  LABEL,
  /** A column that a grouped count cannot use. */
  NONE;

  public static GroupByFieldType of(TableMetadata table, boolean isBase, Column column) {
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
    if (GroupByPermissions.isEnumOrBoolean(column)) {
      return VALUE;
    }
    boolean isLinkedOntology = !isBase && table.getTableType() == TableType.ONTOLOGIES;
    if (column.getGroupBreaks() != null && !isLinkedOntology) {
      return BIN;
    }
    if (isBase && type.isNumericType()) {
      return VALUE;
    }
    if (!isBase && (type.isStringyType() || isLinkedOntology)) {
      return LABEL;
    }
    return GroupBreaks.hasBreaks(column) ? BIN : NONE;
  }

  public static boolean hasParents(Column column) {
    return column.isOntology()
        && column.getRefTable().getColumn(GroupByOntologyLevel.PARENT) != null;
  }
}
