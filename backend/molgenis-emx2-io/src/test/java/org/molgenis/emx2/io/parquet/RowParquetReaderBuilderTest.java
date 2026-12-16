package org.molgenis.emx2.io.parquet;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Objects;
import org.apache.parquet.conf.PlainParquetConfiguration;
import org.apache.parquet.io.LocalInputFile;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.MolgenisException;

class RowParquetReaderBuilderTest {

  /**
   * Hadoop's client runtime is left out on purpose to reduce JAR size. This means only uncompressed
   * Parquet files can be read. This test fails once compressed files become readable, so that the
   * limitation is revisited rather than silently lifted.
   */
  @Test
  void givenCompressedFile_whenBuildingReader_thenThrowWithReason() throws URISyntaxException {
    Path file =
        Path.of(
            Objects.requireNonNull(getClass().getResource("/parquet/compressed.parquet")).toURI());
    RowParquetReaderBuilder builder =
        new RowParquetReaderBuilder(new LocalInputFile(file), new PlainParquetConfiguration());

    MolgenisException exception = assertThrows(MolgenisException.class, builder::build);

    assertTrue(exception.getMessage().contains("Compressed parquet files are not supported"));
  }
}
