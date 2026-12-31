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

  /** Sets the time limit in seconds of a grouped count; any other query has a fixed limit. */
  default Query timeout(int seconds) {
    throw new MolgenisException("A time limit can only be set on a grouped count");
  }

  Query orderBy(Map<String, Order> values);

  Query orderBy(String column);

  Query orderBy(String column, Order order);

  List<Row> retrieveRows(Option... options);

  default void streamRows(Consumer<Row> consumer, Option... options) {
    retrieveRows(options).forEach(consumer);
  }

  String retrieveJSON();

  Filter getFilter();

  SelectColumn getSelect();

  String[] getSearchTerms();

  Map<String, Order> getOrderBy();
}
