package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.unnest;

import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;

/** An array of refs that the query unnests in the rows of the parent table, without a CTE. */
record GroupBySqlUnnestedArray(Field<Object> array, Name elements) {

  private static final Name ELEMENT = name("element");
  private static final Name POSITION = name("position");

  Table<?> numberedElements() {
    return unnest(array.coerce(Object[].class)).withOrdinality().as(elements, ELEMENT, POSITION);
  }

  /** A row can hold the same element twice, but counts once. */
  Condition isFirstPosition() {
    return position().eq(function("array_position", Object.class, array, element()));
  }

  Condition isLinkedTo(GroupBySelectedTable linked) {
    return linked.rowKey().getFirst().sourceField().eq(element());
  }

  private Field<Object> position() {
    return field(name(elements, POSITION));
  }

  private Field<Object> element() {
    return field(name(elements, ELEMENT));
  }
}
