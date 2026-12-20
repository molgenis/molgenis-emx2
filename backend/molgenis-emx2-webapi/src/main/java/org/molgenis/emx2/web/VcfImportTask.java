package org.molgenis.emx2.web;

import static java.util.Objects.requireNonNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.IntConsumer;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.tasks.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Loads one spooled VCF file in the background, with the lines read as progress. */
final class VcfImportTask extends Task {

  private static final Logger logger = LoggerFactory.getLogger(VcfImportTask.class);

  private final Schema schema;
  private final Path file;
  private final String assemblyParameter;
  private final String experimentParameter;

  VcfImportTask(Schema schema, Path file, String assemblyParameter, String experimentParameter) {
    super("Load VCF file into " + requireNonNull(schema).getName());
    this.schema = schema;
    this.file = requireNonNull(file);
    this.assemblyParameter = assemblyParameter;
    this.experimentParameter = experimentParameter;
  }

  /** One transaction: a refusal anywhere in the file leaves nothing loaded. */
  static VcfImport.Result load(
      Schema schema,
      VcfInput input,
      String assemblyParameter,
      String experimentParameter,
      IntConsumer progress) {
    VcfImport.Result[] result = new VcfImport.Result[1];
    schema.tx(
        db ->
            result[0] =
                VcfImport.load(
                    db.getSchema(schema.getName()),
                    input,
                    assemblyParameter,
                    experimentParameter,
                    progress));
    return result[0];
  }

  @Override
  public void run() {
    start();
    try (VcfInput input = VcfInput.open(Files.newInputStream(file))) {
      VcfImport.Result result =
          load(schema, input, assemblyParameter, experimentParameter, this::setProgress);
      complete(result.message());
    } catch (IOException | RuntimeException e) {
      setError(e.getMessage() == null ? e.toString() : e.getMessage());
    } finally {
      deleteFile();
    }
  }

  private void deleteFile() {
    try {
      Files.deleteIfExists(file);
    } catch (IOException e) {
      logger.warn("Could not delete {}: {}", file, e.getMessage());
    }
  }
}
