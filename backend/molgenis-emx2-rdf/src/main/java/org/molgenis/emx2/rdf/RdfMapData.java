package org.molgenis.emx2.rdf;

import static java.util.Objects.requireNonNull;
import static org.molgenis.emx2.rdf.RdfUtils.formatBaseURL;

import org.molgenis.emx2.rdf.config.RdfConfig;
import org.molgenis.emx2.rdf.mappers.OntologyIriMapper;

public class RdfMapData {
  private final String baseURL;
  private final OntologyIriMapper ontologyIriMapper;
  private final RdfConfig config;

  public RdfMapData(RdfConfig config, String baseURL, OntologyIriMapper ontologyIriMapper) {
    this.config = requireNonNull(config);
    this.baseURL = formatBaseURL(baseURL);
    this.ontologyIriMapper = requireNonNull(ontologyIriMapper);
  }

  public RdfConfig getConfig() {
    return config;
  }

  public String getBaseURL() {
    return baseURL;
  }

  public OntologyIriMapper getOntologyIriMapper() {
    return ontologyIriMapper;
  }
}
