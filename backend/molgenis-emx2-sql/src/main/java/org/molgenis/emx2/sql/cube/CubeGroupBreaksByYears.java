package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.extract;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.SQLDataType.INTEGER;

import java.time.LocalDate;
import org.jooq.DatePart;
import org.jooq.Field;

/** The number of a bin is the year in which it starts. */
record CubeGroupBreaksByYears(int years, boolean withTime) implements CubeGroupBreaks {

  @Override
  public Field<Integer> binNumber(Field<?> value) {
    return extract(value, DatePart.YEAR).cast(INTEGER).div(inline(years)).mul(inline(years));
  }

  @Override
  public String label(int binNumber) {
    return years == 1 ? String.valueOf(binNumber) : CubeGroupBreaks.super.label(binNumber);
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
