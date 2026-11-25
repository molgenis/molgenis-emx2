package org.molgenis.emx2.fairmapper.extractors;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.molgenis.emx2.MolgenisException;

public class FileRdfExtractor implements RdfExtractor {

  @Override
  public void addRdfToRepository(Repository repository, URI rootToAdd) {
    File file = new File(rootToAdd.getPath());
    try (RepositoryConnection connection = repository.getConnection()) {
      connection.add(file);
    } catch (IOException e) {
      throw new MolgenisException("Unable to add RDF from " + rootToAdd, e);
    }
  }
}
