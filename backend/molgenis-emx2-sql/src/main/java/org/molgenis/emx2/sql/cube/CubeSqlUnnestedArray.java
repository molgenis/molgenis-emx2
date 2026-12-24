package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;

/** An array of refs that the query unnests in the rows of the parent table, without a CTE. */
record CubeSqlUnnestedArray(Field<Object> array, Name elements) {

  Table<?> numberedElements() {
    return table("unnest({0}) with ordinality as {1}(element, position)", array, elements);
  }

  /** A row can hold the same element twice, but counts once. */
  Condition isFirstPosition() {
    return condition("{0} = array_position({1}, {2})", position(), array, element());
  }

  Condition isLinkedTo(CubeSelectedTable linked) {
    return linked.rowKey().getFirst().sourceField().eq(element());
  }

  private Field<Object> position() {
    return field(elements.append("position"));
  }

  private Field<Object> element() {
    return field(elements.append("element"));
  }
}
