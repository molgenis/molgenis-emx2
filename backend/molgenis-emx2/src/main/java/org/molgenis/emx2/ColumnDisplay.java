package org.molgenis.emx2;

import java.util.Arrays;
import java.util.Locale;

public enum ColumnDisplay {
  TITLE,
  SUBTITLE,
  DESCRIPTION,
  LOGO,
  DETAIL,
  HIDDEN,
  TABLE,
  CARDS,
  LIST,
  LINKS,
  BULLETS;

  public boolean isLayout() {
    return ordinal() >= TABLE.ordinal();
  }

  public static ColumnDisplay parse(String value, String tableName, String columnName) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new MolgenisException(
          "Unknown display '"
              + value
              + "' on column '"
              + columnName
              + "' of table '"
              + tableName
              + "'; use one of "
              + Arrays.toString(values()));
    }
  }
}
