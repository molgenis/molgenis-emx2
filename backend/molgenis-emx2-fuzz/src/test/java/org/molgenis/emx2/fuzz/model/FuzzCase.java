package org.molgenis.emx2.fuzz.model;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Map;

/**
 * One generated input: a table and the rows to write into it. Each row maps a column name to its
 * value; a value can be null.
 */
public record FuzzCase(FuzzTable table, List<Map<String, Object>> rows) {

  public FuzzCase {
    requireNonNull(table);
    rows = List.copyOf(rows);
  }
}
