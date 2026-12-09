package org.molgenis.emx2.rdf.generators;

import java.lang.reflect.InvocationTargetException;
import org.molgenis.emx2.rdf.config.RdfConfig;
import org.molgenis.emx2.rdf.writers.RdfWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public enum RdfApiGeneratorFactory {
  EMX2(Emx2RdfGenerator.class),
  SEMANTIC(SemanticRdfGenerator.class);

  private static Logger logger = LoggerFactory.getLogger(RdfApiGeneratorFactory.class);

  private final Class<? extends RdfApiGenerator> rdfGenerator;

  RdfApiGeneratorFactory(Class<? extends RdfApiGenerator> rdfGenerator) {
    this.rdfGenerator = rdfGenerator;
  }

  public RdfApiGenerator create(RdfConfig config, RdfWriter writer, String baseUrl) {
    try {
      return rdfGenerator
          .getConstructor(RdfConfig.class, RdfWriter.class, String.class)
          .newInstance(config, writer, baseUrl);
    } catch (InstantiationException
        | IllegalAccessException
        | InvocationTargetException
        | NoSuchMethodException e) {
      // Any exceptions thrown should purely be due to bugs in this specific code.
      String errMsg = "Failed to set up the correct RdfApiGenerator: ";
      logger.error(errMsg, e);
      throw new RuntimeException(errMsg + e);
    }
  }
}
