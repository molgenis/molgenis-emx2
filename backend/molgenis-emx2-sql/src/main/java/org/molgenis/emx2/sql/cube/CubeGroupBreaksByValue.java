package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.SQLDataType.INTEGER;

import java.util.Arrays;
import org.jooq.Field;

/** A bin before the first break, between each two breaks, and after the last one. */
final class CubeGroupBreaksByValue implements CubeGroupBreaks {

  private final Object[] breaks;

  CubeGroupBreaksByValue(Object[] breaks) {
    this.breaks = requireNonNull(breaks);
  }

  @Override
  public Field<Integer> binNumber(Field<?> value) {
    return function("width_bucket", INTEGER, value, inline(breaks));
  }

  @Override
  public boolean isBreak(Object value) {
    return Arrays.asList(breaks).contains(value);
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
