package org.molgenis.emx2.io.parquet;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit;

/**
 * EMX2 date times have no zone, so they are written as Parquet timestamps that are not adjusted to
 * UTC: the number of microseconds between 1970-01-01T00:00 and the date-time, both read as local
 * time. Reading a value back gives the written date-time, whatever zone the reader runs in.
 *
 * <p>To count the microseconds, the date-time is read as if it were in UTC. This does not say the
 * value is in UTC: UTC has no daylight saving time, so every day has exactly 86400 seconds, which
 * is how the Parquet spec counts local timestamps. The system default zone would shift date-times
 * around daylight saving changes, and would make the written value depend on the server's zone.
 */
final class ParquetTimestamp {

  private static final LogicalTypeAnnotation LOGICAL_TYPE =
      LogicalTypeAnnotation.timestampType(false, TimeUnit.MICROS);

  private ParquetTimestamp() {
    // Hide public constructor
  }

  static LogicalTypeAnnotation logicalType() {
    return LOGICAL_TYPE;
  }

  static long toMicros(LocalDateTime dateTime) {
    return ChronoUnit.MICROS.between(Instant.EPOCH, dateTime.toInstant(ZoneOffset.UTC));
  }

  static LocalDateTime toLocalDateTime(long micros) {
    return LocalDateTime.ofInstant(Instant.EPOCH.plus(micros, ChronoUnit.MICROS), ZoneOffset.UTC);
  }
}
