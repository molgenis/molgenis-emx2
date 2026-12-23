package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;

import java.util.ArrayList;
import java.util.List;
import org.jooq.Field;
import org.jooq.Name;

record CubeColumn(Name alias, SelectedTable table, Field<Object> sourceField) {

  Field<Object> fieldFrom(Name tableAlias) {
    return field(tableAlias.append(alias));
  }

  static List<Field<?>> fieldsFrom(Name tableAlias, List<CubeColumn> columns) {
    List<Field<?>> result = new ArrayList<>();
    columns.forEach(column -> result.add(column.fieldFrom(tableAlias)));
    return result;
  }

  boolean isHasRows() {
    return equals(table.hasRowsColumn());
  }
}
