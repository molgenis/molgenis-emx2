package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.extract;
import static org.jooq.impl.SQLDataType.INTEGER;

import java.time.Period;
import javax.annotation.Nullable;
import org.jooq.DatePart;
import org.jooq.Field;

/** Bins for a period, which counts in the whole years of its years and months, without its days. */
final class CubeGroupBreaksByWholeYears implements CubeGroupBreaks {

  private final CubeGroupBreaksByValue years;

  CubeGroupBreaksByWholeYears(Object[] years) {
    this.years = new CubeGroupBreaksByValue(requireNonNull(years));
  }

  @Override
  public Field<Integer> binNumber(Field<?> value) {
    return years.binNumber(wholeYears(value));
  }

  static Field<Integer> wholeYears(Field<?> period) {
    return extract(period, DatePart.YEAR).cast(INTEGER);
  }

  @Override
  public boolean isBreak(Object value) {
    return years.isBreak(value);
  }

  @Override
  public boolean mergesBinsOf(CubeGroupBreaks other) {
    return years.mergesBinsOf(other);
  }

  @Override
  public Integer findBinNumber(@Nullable Object lowerBound, @Nullable Object upperBound) {
    return years.findBinNumber(lowerBound, upperBound);
  }

  @Override
  public Object lowerBound(int binNumber) {
    return toPeriod(years.lowerBound(binNumber));
  }

  @Override
  public Object upperBound(int binNumber) {
    return toPeriod(years.upperBound(binNumber));
  }

  @Nullable
  private static Period toPeriod(@Nullable Object years) {
    return years == null ? null : Period.ofYears((Integer) years);
  }
}
