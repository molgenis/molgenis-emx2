package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.unnest;

import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;

/** An array of refs that the query unnests in the rows of the parent table, without a CTE. */
record CubeSqlUnnestedArray(Field<Object> array, Name elements) {

  private static final Name ELEMENT = name("element");
  private static final Name POSITION = name("position");

  Table<?> numberedElements() {
    return unnest(array.coerce(Object[].class)).withOrdinality().as(elements, ELEMENT, POSITION);
  }

  /** A row can hold the same element twice, but counts once. */
  Condition isFirstPosition() {
    return position().eq(function("array_position", Object.class, array, element()));
  }

  Condition isLinkedTo(CubeSelectedTable linked) {
    return linked.rowKey().getFirst().sourceField().eq(element());
  }

  private Field<Object> position() {
    return field(elements.append(POSITION));
  }

  private Field<Object> element() {
    return field(elements.append(ELEMENT));
  }
}
