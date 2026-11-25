package org.molgenis.emx2.fairmapper.extractors;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.rdf4j.model.util.Values;
import org.eclipse.rdf4j.model.vocabulary.DCTERMS;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.sail.SailRepository;
import org.eclipse.rdf4j.sail.memory.MemoryStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.molgenis.emx2.MolgenisException;

class FileRdfExtractorTest {

  @TempDir Path tempDir;

  @Test
  void givenTurtleFile_thenAddsItsTriples() throws IOException {
    Path file = tempDir.resolve("data.ttl");
    Files.writeString(
        file,
        """
        @prefix dcterms: <http://purl.org/dc/terms/> .
        <https://example.com/test> dcterms:title "test" .
        """);
    SailRepository repository = new SailRepository(new MemoryStore());

    new FileRdfExtractor().addRdfToRepository(repository, file.toUri());

    try (RepositoryConnection connection = repository.getConnection()) {
      assertTrue(
          connection.hasStatement(
              Values.iri("https://example.com/test"),
              DCTERMS.TITLE,
              Values.literal("test"),
              false));
    }
  }

  @Test
  void givenMissingFile_thenThrows() {
    URI missing = tempDir.resolve("missing.ttl").toUri();
    SailRepository repository = new SailRepository(new MemoryStore());
    FileRdfExtractor extractor = new FileRdfExtractor();

    assertThrows(MolgenisException.class, () -> extractor.addRdfToRepository(repository, missing));
  }
}
