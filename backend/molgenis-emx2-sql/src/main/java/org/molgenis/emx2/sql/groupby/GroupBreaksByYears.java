package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.extract;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.SQLDataType.INTEGER;

import java.time.LocalDate;
import java.time.temporal.ChronoField;
import java.time.temporal.Temporal;
import javax.annotation.Nullable;
import org.jooq.DatePart;
import org.jooq.Field;

/** The number of a bin is the year in which it starts. */
record GroupBreaksByYears(int years, boolean withTime) implements GroupBreaks {

  @Override
  public Field<Integer> binNumber(Field<?> value) {
    return extract(value, DatePart.YEAR).cast(INTEGER).div(inline(years)).mul(inline(years));
  }

  @Override
  public boolean isBreak(Object value) {
    int year = ((Temporal) value).get(ChronoField.YEAR);
    return year % years == 0 && value.equals(lowerBound(year));
  }

  @Override
  public boolean mergesBinsOf(GroupBreaks other) {
    return other instanceof GroupBreaksByYears byYears && years % byYears.years() == 0;
  }

  @Override
  public Integer findBinNumber(@Nullable Object lowerBound, @Nullable Object upperBound) {
    if (lowerBound == null || !isBreak(lowerBound)) {
      return null;
    }
    int number = ((Temporal) lowerBound).get(ChronoField.YEAR);
    return upperBound(number).equals(upperBound) ? number : null;
  }

  @Override
  public String label(int binNumber) {
    return years == 1 ? String.valueOf(binNumber) : GroupBreaks.super.label(binNumber);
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
