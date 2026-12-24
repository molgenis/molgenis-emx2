package org.molgenis.emx2.io;

import org.jetbrains.annotations.NotNull;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.io.readers.CsvTableWriter;

public final class ExcelIOUtil {

  private ExcelIOUtil() {
    // no instances
  }

  public static String toExcelFormat(Row row, String key) {
    String cellValue = CsvTableWriter.toText(row, key);
    if (cellValue != null && cellValue.startsWith("=")) {
      return "'" + cellValue;
    } else {
      return cellValue;
    }
  }

  @NotNull
  public static String fromExcelFormat(String rawValue) {
    String trimmed = rawValue.trim();
    if (trimmed.startsWith("'=")) {
      return trimmed.substring(1);
    } else {
      return trimmed;
    }
  }
}
