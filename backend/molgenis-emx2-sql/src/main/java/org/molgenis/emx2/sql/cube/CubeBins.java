package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;
import org.jooq.Field;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.utils.TypeUtils;

/**
 * Maps the numbers or dates of a column to bins, as its {@code cubeBins} describes. A date without
 * {@code cubeBins} has a bin per year.
 */
public sealed interface CubeBins {

  Pattern PERIOD = Pattern.compile("([1-9]\\d{0,3}) years?");

  /** The number of the bin that holds the value. A higher value never has a lower number. */
  Field<Integer> binNumber(Field<?> value);

  Object lowerBound(int binNumber);

  Object upperBound(int binNumber);

  default Map<String, Object> toRange(int binNumber) {
    Map<String, Object> range = new LinkedHashMap<>();
    range.put("from", toJsonValue(lowerBound(binNumber)));
    range.put("to", toJsonValue(upperBound(binNumber)));
    return range;
  }

  static boolean hasBins(Column column) {
    return column.getCubeBins() != null || isDate(column.getColumnType());
  }

  static void checkCubeBins(Column column) {
    if (column.getCubeBins() != null) {
      of(column);
    }
  }

  static boolean isValid(Column column) {
    try {
      checkCubeBins(column);
      return true;
    } catch (MolgenisException e) {
      return false;
    }
  }

  static CubeBins of(Column column) {
    ColumnType type = column.getColumnType();
    if (!isDate(type) && !type.isNumericType()) {
      throw new MolgenisException("cubeBins needs a column with a number or a date, not " + type);
    }
    if (isDate(type)) {
      Matcher period =
          PERIOD.matcher(column.getCubeBins() == null ? "1 year" : column.getCubeBins());
      if (period.matches()) {
        return new Years(Integer.parseInt(period.group(1)), isDatetime(type));
      }
    }
    return new Boundaries(checkAndGetBoundaries(column.getCubeBins(), type));
  }

  private static Object[] checkAndGetBoundaries(String cubeBins, ColumnType type) {
    Object[] boundaries;
    try {
      boundaries = toBoundaries(cubeBins, type);
    } catch (IllegalArgumentException | DateTimeException e) {
      throw invalidCubeBins(cubeBins, type);
    }
    if (boundaries.length == 0 || !Arrays.stream(boundaries).allMatch(CubeBins::isFinite)) {
      throw invalidCubeBins(cubeBins, type);
    }
    for (int i = 1; i < boundaries.length; i++) {
      if (!isAscending(boundaries[i - 1], boundaries[i])) {
        throw invalidCubeBins(cubeBins, type);
      }
    }
    return boundaries;
  }

  private static Object[] toBoundaries(String cubeBins, ColumnType type) {
    return switch (type.getBaseType()) {
      case INT -> TypeUtils.toIntArray(cubeBins);
      case LONG -> TypeUtils.toLongArray(cubeBins);
      case DECIMAL -> TypeUtils.toDecimalArray(cubeBins);
      case DATE, DATE_ARRAY -> TypeUtils.toDateArray(cubeBins);
      case DATETIME, DATETIME_ARRAY -> TypeUtils.toDateTimeArray(cubeBins);
      default -> throw new IllegalArgumentException("No bins for " + type);
    };
  }

  private static boolean isFinite(Object boundary) {
    return !(boundary instanceof Double number) || Double.isFinite(number);
  }

  @SuppressWarnings("unchecked")
  private static boolean isAscending(Object lower, Object higher) {
    return ((Comparable<Object>) lower).compareTo(higher) < 0;
  }

  private static MolgenisException invalidCubeBins(String cubeBins, ColumnType type) {
    String expected =
        isDate(type)
            ? "ascending dates such as '2000-01-01,2010-01-01', or a period such as '5 years'"
            : "ascending numbers of type " + type + " such as '18,65'";
    return new MolgenisException("cubeBins '" + cubeBins + "' must be " + expected);
  }

  private static boolean isDate(ColumnType type) {
    return type == ColumnType.DATE || type == ColumnType.DATE_ARRAY || isDatetime(type);
  }

  private static boolean isDatetime(ColumnType type) {
    return type == ColumnType.DATETIME || type == ColumnType.DATETIME_ARRAY;
  }

  private static Object toJsonValue(@Nullable Object bound) {
    return switch (bound) {
      case LocalDateTime dateTime -> dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
      case LocalDate date -> date.toString();
      case null, default -> bound;
    };
  }

  record Boundaries(Object[] boundaries) implements CubeBins {

    @Override
    public Field<Integer> binNumber(Field<?> value) {
      return field("width_bucket({0}, {1})", Integer.class, value, inline(boundaries));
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

  /** The number of a bin is the year in which it starts. */
  record Years(int years, boolean withTime) implements CubeBins {

    @Override
    public Field<Integer> binNumber(Field<?> value) {
      return field(
          "cast(extract(year from {0}) as integer) / {1} * {1}",
          Integer.class, value, inline(years));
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
}
