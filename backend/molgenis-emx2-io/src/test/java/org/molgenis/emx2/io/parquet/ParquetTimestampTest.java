package org.molgenis.emx2.io.parquet;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.time.Month;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit;
import org.junit.jupiter.api.Test;

class ParquetTimestampTest {

  @Test
  void givenLogicalType_thenTimestampIsLocalInMicroseconds() {
    assertEquals(
        LogicalTypeAnnotation.timestampType(false, TimeUnit.MICROS),
        ParquetTimestamp.logicalType());
  }

  @Test
  void givenDateTime_whenConvertingToMicros_thenMicrosSinceEpochAreReturned() {
    LocalDateTime dateTime = LocalDateTime.of(2026, Month.NOVEMBER, 23, 6, 30, 15, 123_456_000);

    assertEquals(1_795_415_415_123_456L, ParquetTimestamp.toMicros(dateTime));
  }

  @Test
  void givenMicros_whenConvertingToLocalDateTime_thenDateTimeIsReturned() {
    assertEquals(
        LocalDateTime.of(2026, Month.NOVEMBER, 23, 6, 30, 15, 123_456_000),
        ParquetTimestamp.toLocalDateTime(1_795_415_415_123_456L));
  }
}
