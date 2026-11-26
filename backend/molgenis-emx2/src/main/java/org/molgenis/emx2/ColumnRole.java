package org.molgenis.emx2;

import java.util.Arrays;
import java.util.Locale;

public enum ColumnRole {
  TITLE,
  SUBTITLE,
  DESCRIPTION,
  LOGO,
  DETAIL,
  INTERNAL;

  public static ColumnRole parse(String value, String tableName, String columnName) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new MolgenisException(
          "Unknown role '"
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
