package org.molgenis.emx2.fuzz.model;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Map;

/** A table and the rows to write into it. A row maps column names to values, which can be null. */
public record FuzzCase(FuzzTable table, List<Map<String, Object>> rows) {

  public FuzzCase {
    requireNonNull(table);
    rows = List.copyOf(rows);
  }
}
