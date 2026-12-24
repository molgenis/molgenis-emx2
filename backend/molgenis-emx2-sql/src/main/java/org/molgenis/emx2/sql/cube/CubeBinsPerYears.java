package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;

import java.time.LocalDate;
import org.jooq.Field;

/** The number of a bin is the year in which it starts. */
record CubeBinsPerYears(int years, boolean withTime) implements CubeBins {

  @Override
  public Field<Integer> binNumber(Field<?> value) {
    return field(
        "cast(extract(year from {0}) as integer) / {1} * {1}", Integer.class, value, inline(years));
  }

  @Override
  public Object lowerBound(int binNumber) {
    LocalDate start = LocalDate.of(binNumber, 1, 1);
    return withTime ? start.atStartOfDay() : start;
  }

  @Override
  public Object upperBound(int binNumber) {
    return lowerBound(binNumber + years);
  }
}
