package org.molgenis.emx2.fairmapper.postprocessing;

import java.util.List;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.fairmapper.client.GraphqlClient;
import org.molgenis.emx2.fairmapper.postprocessing.ontologies.ResolveOntologyPostProcessor;
import org.molgenis.emx2.io.tablestore.InMemoryTableStore;

public class DCATPostProcessor implements PostProcessor {

  private final List<PostProcessor> postProcessors;

  public DCATPostProcessor(GraphqlClient client, SchemaMetadata schema) {
    TableMetadata variables = schema.getTableMetadata("Variables");
    this.postProcessors =
        List.of(
            // Base id field off of acronym or name
            new CoalesceFieldPostProcessor("Collections", "id", false, "acronym", "name"),
            new CoalesceFieldPostProcessor("Catalogues", "id", false, "acronym", "name"),
            new CoalesceFieldPostProcessor("Organisations", "id", false, "organisation name"),

            // Replace dateTime with datetime to match with our catalogue enum
            new ReplaceColumnValuePostProcessor(
                variables, variables.getColumn("format"), "dateTime", "datetime"),

            // Set type of collections to a hardcoded value
            new ResolveStaticFieldPostProcessor(
                "Collections", "type", "http://semanticscience.org/resource/SIO_001067"),
            new ResolveStaticFieldPostProcessor(
                "Catalogues", "type", "http://semanticscience.org/resource/SIO_001067"),

            // Resolve semantic uri of ontologies to their designated names
            new ResolveOntologyPostProcessor(schema, client),
            ResolveMissingPkPostProcessor.lenientMode(schema),

            // Drop rows left with an incomplete primary key (e.g. unused Organisations that
            // were never resolved as a reference by another table)
            new DropMissingPkRowPostProcessor(schema, List.of("Organisations")),
            new EmailPostProcessor(schema),
            new DeduplicatingPostProcessor(schema));
  }

  @Override
  public void process(InMemoryTableStore tableStore) {
    for (PostProcessor postProcessor : postProcessors) {
      postProcessor.process(tableStore);
    }
  }
}
