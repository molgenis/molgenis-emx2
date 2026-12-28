package org.molgenis.emx2.io.readers;

import java.io.IOException;
import java.io.Writer;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.utils.TypeUtils;
import org.simpleflatmapper.csv.CsvWriter;

public final class CsvTableWriter {

  private CsvTableWriter() {
    // hide constructor
  }

  public static void write(
      Iterable<Row> rows, List<String> columnNames, Writer writer, Character seperator)
      throws IOException {
    CsvWriter<Map> csvWriter = createCsvWriter(columnNames, writer, seperator);
    for (Row r : rows) {
      csvWriter.append(toValueMap(r));
    }
  }

  public static Consumer<Row> newRowWriter(
      List<String> columnNames, Writer writer, Character seperator) throws IOException {
    CsvWriter<Map> csvWriter = createCsvWriter(columnNames, writer, seperator);
    return row -> {
      try {
        csvWriter.append(toValueMap(row));
      } catch (IOException ioe) {
        throw new MolgenisException("Writing csv row failed", ioe);
      }
    };
  }

  private static CsvWriter<Map> createCsvWriter(
      List<String> columnNames, Writer writer, Character seperator) throws IOException {
    CsvWriter.CsvWriterDSL<Map> writerDsl =
        CsvWriter.from(Map.class).columns(columnNames.toArray(new String[0]));
    return writerDsl.separator(seperator).endOfLine("\n").to(writer);
  }

  private static Map<String, String> toValueMap(Row r) {
    // fromReader all values into strings first
    Map<String, String> values = new LinkedHashMap<>();
    for (String columnName : r.getColumnNames()) {
      // We remove all prefixing _ characters of column names because SFM csv writer has a bug
      // that prevents values with a key that start with a _ are skipped. Because of the ordering,
      // they appear under the correct header column.
      values.put(columnName.replaceFirst("^_+", ""), toText(r, columnName));
    }
    return values;
  }

  public static String toText(Row row, String columnName) {
    Object value = row.getValueMap().get(columnName);
    if (value instanceof Object[] array) {
      value = Arrays.stream(array).map(CsvTableWriter::dateTimeAsText).toArray();
    }
    return TypeUtils.toString(dateTimeAsText(value));
  }

  private static Object dateTimeAsText(Object value) {
    if (value instanceof Timestamp || value instanceof LocalDateTime) {
      return DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(TypeUtils.toDateTime(value));
    }
    return value;
  }
}
