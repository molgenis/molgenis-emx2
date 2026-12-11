package org.molgenis.emx2.io.parquet;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit;

/**
 * EMX2 date times have no zone, so they are written as Parquet timestamps that are not adjusted to
 * UTC: the number of microseconds between 1970-01-01T00:00 and the date-time, both read as local
 * time. Reading a value back gives the written date-time, whatever zone the reader runs in.
 */
final class ParquetTimestamp {

  private static final LogicalTypeAnnotation LOGICAL_TYPE =
      LogicalTypeAnnotation.timestampType(false, TimeUnit.MICROS);
  private static final LocalDateTime EPOCH = LocalDateTime.of(1970, 1, 1, 0, 0);

  private ParquetTimestamp() {
    // Hide public constructor
  }

  static LogicalTypeAnnotation logicalType() {
    return LOGICAL_TYPE;
  }

  static long toMicros(LocalDateTime dateTime) {
    return ChronoUnit.MICROS.between(EPOCH, dateTime);
  }

  static LocalDateTime toLocalDateTime(long micros) {
    return EPOCH.plus(micros, ChronoUnit.MICROS);
  }
}
