package org.molgenis.emx2.rdf.generators;

import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.rdf.PrimaryKey;
import org.molgenis.emx2.rdf.RdfMapData;
import org.molgenis.emx2.rdf.writers.RdfWriter;
import org.molgenis.emx2.sql.row.resolvers.ResolveComputedValue;

public abstract class RdfRowsGenerator extends RdfGenerator implements RdfApiGenerator {

  public RdfRowsGenerator(RdfWriter writer, String baseURL) {
    super(writer, baseURL);
  }

  protected void processDataRowTable(final Table table, final IRI subject) {
    table
        .getMetadata()
        .getSemanticsIriStream()
        .forEach(object -> getWriter().processTriple(subject, RDF.TYPE, object));
  }

  protected void processRows(RdfMapData rdfMapData, Table table) {
    processRows(rdfMapData, table, null);
  }

  protected void processRows(RdfMapData rdfMapData, Table table, @Nullable PrimaryKey primaryKey) {
    switch (table.getMetadata().getTableType()) {
      case ONTOLOGIES -> processRows(ontologyRowConsumer(rdfMapData, table), table, primaryKey);
      case DATA -> processRows(dataRowConsumer(rdfMapData, table), table, primaryKey);
      case MODULE -> {
        // a module has no rows of its own, and its columns are not in the RDF export
      }
      default -> throw new MolgenisException("Cannot convert unsupported TableType to RDF");
    }
  }

  protected Consumer<Row> ontologyRowConsumer(RdfMapData rdfMapData, Table table) {
    return row -> {
      List<Column> columns = table.getMetadata().getColumns();
      ResolveComputedValue.apply(table.getSchema().getDatabase(), columns, List.of(row));
      ontologyRowToRdf(rdfMapData, table, row);
    };
  }

  protected Consumer<Row> dataRowConsumer(RdfMapData rdfMapData, Table table) {
    return row -> {
      List<Column> columns = table.getMetadata().getColumns();
      ResolveComputedValue.apply(table.getSchema().getDatabase(), columns, List.of(row));
      dataRowToRdf(rdfMapData, table, row);
    };
  }

  protected abstract void ontologyRowToRdf(RdfMapData rdfMapData, Table table, Row row);

  protected abstract void dataRowToRdf(RdfMapData rdfMapData, Table table, Row row);
}
