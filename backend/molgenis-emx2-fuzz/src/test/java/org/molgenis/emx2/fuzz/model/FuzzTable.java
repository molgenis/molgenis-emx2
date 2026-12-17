package org.molgenis.emx2.fuzz.model;

import static java.util.Objects.requireNonNull;

import java.util.List;

public record FuzzTable(String name, List<FuzzColumn> columns) {

  public FuzzTable {
    requireNonNull(name);
    columns = List.copyOf(columns);
  }

  public FuzzColumn keyColumn() {
    return columns.stream().filter(FuzzColumn::key).findFirst().orElseThrow();
  }
}
