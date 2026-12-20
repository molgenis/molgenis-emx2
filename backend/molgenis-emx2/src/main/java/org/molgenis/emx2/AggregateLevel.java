package org.molgenis.emx2;

/**
 * Represents the effective aggregate access tier for a user on a given table. Ordered from least to
 * most permissive — each level implies all lower levels. COUNT is the highest level and implies
 * full access (view, count, aggregate).
 */
public enum AggregateLevel {
  NONE,
  EXISTS,
  RANGE,
  AGGREGATOR,
  COUNT;

  /** The smallest count that an AGGREGATOR sees. */
  public static final int AGGREGATE_COUNT_THRESHOLD = 10;

  /** The step in which a RANGE sees counts. */
  public static final int AGGREGATE_RANGE_STEPSIZE = 10;

  /** The count as this level shows it, the same rounding that SQL counts get. */
  public int round(int count) {
    return switch (this) {
      case COUNT -> count;
      case AGGREGATOR -> Math.max(count, AGGREGATE_COUNT_THRESHOLD);
      case RANGE ->
          (int) Math.ceil((double) count / AGGREGATE_RANGE_STEPSIZE) * AGGREGATE_RANGE_STEPSIZE;
      default -> throw new MolgenisException("Need permission >= RANGE to perform count queries");
    };
  }

  public static AggregateLevel weakest(Iterable<AggregateLevel> levels) {
    AggregateLevel weakest = COUNT;
    for (AggregateLevel level : levels) {
      if (!level.isAtLeast(weakest)) {
        weakest = level;
      }
    }
    return weakest;
  }

  public boolean isAtLeast(AggregateLevel other) {
    return this.ordinal() >= other.ordinal();
  }
}
