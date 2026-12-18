package org.molgenis.emx2.rdf;

import java.io.IOException;
import java.io.OutputStream;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.rdf.config.RdfConfig;
import org.molgenis.emx2.rdf.config.RdfConfigReader;
import org.molgenis.emx2.rdf.generators.RdfApiGenerator;
import org.molgenis.emx2.rdf.shacl.ShaclSet;
import org.molgenis.emx2.rdf.writers.RdfOutputStreamWriter;
import org.molgenis.emx2.rdf.writers.ShaclResultWriter;

public class RdfSchemaValidationService implements RdfService<RdfApiGenerator> {
  private final RdfConfig config;
  private final RdfOutputStreamWriter writer;
  private final RdfApiGenerator generator;

  public RdfSchemaValidationService(
      String baseUrl, Schema schema, RDFFormat format, OutputStream out, ShaclSet shaclSet)
      throws IOException {
    this.config = RdfConfigReader.read(schema);
    this.writer = new ShaclResultWriter(out, format, shaclSet);
    this.generator = config.getRdfApiGeneratorFactory().create(config, writer, baseUrl);
  }

  @Override
  public RdfApiGenerator getGenerator() {
    return generator;
  }

  @Override
  public void close() {
    writer.close();
  }
}
