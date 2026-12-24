package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.SQLDataType.INTEGER;

import org.jooq.Field;

/** A bin before the first break, between each two breaks, and after the last one. */
record CubeGroupBreaksByValue(Object[] breaks) implements CubeGroupBreaks {

  @Override
  public Field<Integer> binNumber(Field<?> value) {
    return function("width_bucket", INTEGER, value, inline(breaks));
  }

  @Override
  public Object lowerBound(int binNumber) {
    return binNumber == 0 ? null : breaks[binNumber - 1];
  }

  @Override
  public Object upperBound(int binNumber) {
    return binNumber == breaks.length ? null : breaks[binNumber];
  }
}
