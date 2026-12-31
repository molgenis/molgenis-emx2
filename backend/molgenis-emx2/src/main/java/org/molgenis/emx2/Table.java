package org.molgenis.emx2;

import java.util.Arrays;
import java.util.List;

public interface Table {

  String getName();

  TableMetadata getMetadata();

  Schema getSchema();

  int insert(Row... row);

  int insert(Iterable<Row> rows);

  int update(Row... row);

  int update(Iterable<Row> rows); // wish list: update based on secondary key.

  int save(Row... row);

  int save(Iterable<Row> rows);

  default int delete(Row... rows) {
    return delete(Arrays.asList(rows));
  }

  default int delete(Iterable<Row> rows) {
    return delete(rows, false);
  }

  int delete(Iterable<Row> rows, boolean strict);

  void truncate();

  Query select(SelectColumn... columns);

  Query agg(SelectColumn columns);

  Query groupBy(SelectColumn columns);

  Query where(Filter... filters);

  Query search(String searchTerms);

  Query query();

  Query agg();

  Query groupBy();

  /**
   * Counts matching rows per ontology term, for use as filter options. The selected leaf columns
   * are the paths to count; they must all refer to the same ontology.
   */
  Query facet();

  List<Row> retrieveRows(Query.Option... options);

  Table getInheritedTable();

  String getIdentifier();
}
