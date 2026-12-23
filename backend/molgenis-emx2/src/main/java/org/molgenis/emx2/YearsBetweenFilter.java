package org.molgenis.emx2;

import static java.util.Objects.requireNonNull;

import javax.annotation.Nullable;

/** Selects rows whose period, in completed years, is from min to max; null is an open end. */
public class YearsBetweenFilter extends FilterBean {
  private final Integer min;
  private final Integer max;

  YearsBetweenFilter(String column, @Nullable Integer min, @Nullable Integer max) {
    super(requireNonNull(column));
    this.min = min;
    this.max = max;
  }

  @Nullable
  public Integer getMin() {
    return min;
  }

  @Nullable
  public Integer getMax() {
    return max;
  }
}
