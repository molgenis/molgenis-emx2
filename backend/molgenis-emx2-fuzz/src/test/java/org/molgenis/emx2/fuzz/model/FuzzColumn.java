package org.molgenis.emx2.fuzz.model;

import static java.util.Objects.requireNonNull;

import org.molgenis.emx2.ColumnType;

/** A generated column. A key column is part of the primary key and never null. */
public record FuzzColumn(String name, ColumnType type, boolean key) {

  public FuzzColumn {
    requireNonNull(name);
    requireNonNull(type);
  }
}
