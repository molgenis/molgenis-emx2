package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.SQLDataType.INTEGER;

import org.jooq.Field;

/** A bin before the first break, between each two breaks, and after the last one. */
record CubeBinsPerBreak(Object[] boundaries) implements CubeBins {

  @Override
  public Field<Integer> binNumber(Field<?> value) {
    return function("width_bucket", INTEGER, value, inline(boundaries));
  }

  @Override
  public Object lowerBound(int binNumber) {
    return binNumber == 0 ? null : boundaries[binNumber - 1];
  }

  @Override
  public Object upperBound(int binNumber) {
    return binNumber == boundaries.length ? null : boundaries[binNumber];
  }
}
