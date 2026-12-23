package org.molgenis.emx2;

import static java.util.Objects.requireNonNull;

/** Selects rows that a row of {@code table} points to through {@code refColumn}. */
public class ReferencedByFilter extends FilterBean {
  private final String table;
  private final String refColumn;

  ReferencedByFilter(String table, String refColumn, Filter... filters) {
    super((String) null, filters);
    this.table = requireNonNull(table);
    this.refColumn = requireNonNull(refColumn);
  }

  public String getTable() {
    return table;
  }

  public String getRefColumn() {
    return refColumn;
  }
}
