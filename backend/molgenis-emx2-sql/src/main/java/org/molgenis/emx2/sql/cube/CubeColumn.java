package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;

import org.jooq.Field;
import org.jooq.Name;

record CubeColumn(Name alias, SelectedTable table, Field<Object> sourceField) {

  Field<Object> fieldFrom(Name tableAlias) {
    return field(tableAlias.append(alias));
  }

  boolean isHasRows() {
    return equals(table.hasRowsColumn());
  }
}
