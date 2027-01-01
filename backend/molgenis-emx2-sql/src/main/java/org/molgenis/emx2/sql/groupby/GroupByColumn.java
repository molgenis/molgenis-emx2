package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;

import java.util.ArrayList;
import java.util.List;
import org.jooq.Field;
import org.jooq.Name;

/**
 * A column that several parts of the SQL use. One part calculates it with {@code sourceField}, and
 * the other parts read it by its alias.
 */
record GroupByColumn(Name alias, GroupBySelectedTable table, Field<Object> sourceField) {

  /** For example "groups"."age" and "groups"."sex", where the table can also be a CTE. */
  static List<Field<?>> qualifiedFields(Name tableAlias, List<GroupByColumn> columns) {
    List<Field<?>> result = new ArrayList<>();
    columns.forEach(column -> result.add(field(name(tableAlias, column.alias()))));
    return result;
  }
}
