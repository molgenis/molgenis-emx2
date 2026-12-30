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

  Query cube(SelectColumn columns);

  Query where(Filter... filters);

  Query search(String searchTerms);

  Query query();

  Query agg();

  Query groupBy();

  Query cube();

  /**
   * The options of a filter with their counts: the values that any of these paths reaches, each
   * with the number of rows of this table. All paths must end at the same table, or at the same
   * type. An option has no count when the user may not see it. Select {@code count} to get an error
   * then.
   */
  Query facet(SelectPath... paths);

  List<Row> retrieveRows(Query.Option... options);

  Table getInheritedTable();

  String getIdentifier();
}
