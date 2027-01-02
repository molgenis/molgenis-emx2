package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.name;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.jooq.Name;

/** The names that one grouped count uses in SQL. A table and a column may have the same name. */
class GroupByAliases {

  private static final int MAX_BYTES = 63;

  private final Set<String> usedForTables = new HashSet<>();
  private final Set<String> usedForColumns = new HashSet<>();

  Name makeTableAlias(String name) {
    return makeUnique(name, usedForTables);
  }

  Name makeColumnAlias(String name) {
    return makeUnique(name, usedForColumns);
  }

  private static Name makeUnique(String name, Set<String> used) {
    String result = name;
    for (int number = 2; bytes(result) > MAX_BYTES || !used.add(result); number++) {
      String suffix = "_" + number;
      String start = name;
      while (bytes(start + suffix) > MAX_BYTES) {
        start = start.substring(0, start.length() - 1);
      }
      result = start + suffix;
    }
    return name(result);
  }

  private static int bytes(String name) {
    return name.getBytes(StandardCharsets.UTF_8).length;
  }
}
