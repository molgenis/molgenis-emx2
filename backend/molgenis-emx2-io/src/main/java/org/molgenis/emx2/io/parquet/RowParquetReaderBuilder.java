package org.molgenis.emx2.io.parquet;

import java.io.IOException;
import org.apache.parquet.ParquetReadOptions;
import org.apache.parquet.conf.ParquetConfiguration;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.apache.parquet.hadoop.ParquetReader;
import org.apache.parquet.hadoop.api.ReadSupport;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;
import org.apache.parquet.io.InputFile;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;

public class RowParquetReaderBuilder extends ParquetReader.Builder<Row> {

  private final InputFile file;
  private final ParquetConfiguration configuration;

  public RowParquetReaderBuilder(InputFile file, ParquetConfiguration configuration) {
    super(file, configuration);
    this.file = file;
    this.configuration = configuration;
  }

  @Override
  protected ReadSupport<Row> getReadSupport() {
    return new RowReadSupport();
  }

  @Override
  public ParquetReader<Row> build() throws IOException {
    requireUncompressed();
    return super.build();
  }

  /**
   * Hadoop's client runtime is left out to keep the JAR small, so compressed files can't be read.
   * Reading one would fail with a {@link NoClassDefFoundError} without a message.
   */
  private void requireUncompressed() throws IOException {
    ParquetReadOptions options = ParquetReadOptions.builder(configuration).build();
    try (ParquetFileReader reader = ParquetFileReader.open(file, options)) {
      boolean compressed =
          reader.getFooter().getBlocks().stream()
              .flatMap(block -> block.getColumns().stream())
              .anyMatch(column -> column.getCodec() != CompressionCodecName.UNCOMPRESSED);
      if (compressed) {
        throw new MolgenisException(
            "Compressed parquet files are not supported. Write the file without compression, for"
                + " example with compression=None in pandas or COMPRESSION 'uncompressed' in"
                + " DuckDB");
      }
    }
  }
}
