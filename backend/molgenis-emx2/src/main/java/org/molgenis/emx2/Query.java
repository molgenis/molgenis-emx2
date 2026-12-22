package org.molgenis.emx2;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public interface Query {
  enum Option {
    INCLUDE_FILE_CONTENTS,
    EXCLUDE_MG_COLUMNS
  }

  Query select(SelectColumn... columns);

  Query where(Filter... filters);

  Query search(String... terms);

  Query limit(int limit);

  Query offset(int offset);

  Query orderBy(Map<String, Order> values);

  Query orderBy(String column);

  Query orderBy(String column, Order order);

  List<Row> retrieveRows(Option... options);

  default void streamRows(Consumer<Row> consumer, Option... options) {
    retrieveRows(options).forEach(consumer);
  }

  String retrieveJSON();

  /**
   * Distinct rows of the queried table under the filter, rounded to the lowest of {@code atMost}
   * and what the role of the caller allows. Refused below {@link AggregateLevel#RANGE}.
   */
  int countDistinct(AggregateLevel atMost);

  /** Like {@link #countDistinct}, per value at the end of the path of {@code group}. */
  Map<String, Integer> countDistinctPer(CountGroup group, AggregateLevel atMost);

  Filter getFilter();

  SelectColumn getSelect();

  String[] getSearchTerms();

  Map<String, Order> getOrderBy();
}
