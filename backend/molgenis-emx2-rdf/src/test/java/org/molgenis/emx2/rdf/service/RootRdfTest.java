package org.molgenis.emx2.rdf.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.rdf.InMemoryRDFHandler;

class RootRdfTest extends RdfServiceTestRunner {
  @Test
  void testRootRdfWithoutSchemas() {
    InMemoryRDFHandler handler = assertDoesNotThrow(() -> parseRootRdf(List.of()));
    assertFalse(
        handler.getResources().isEmpty(), "Triples describing root should still be generated");
  }
}
