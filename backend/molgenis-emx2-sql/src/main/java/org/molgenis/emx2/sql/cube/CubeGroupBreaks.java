package org.molgenis.emx2.sql.cube;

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
 * The values where a new group starts, as the {@code groupBreaks} of a column gives them. They tell
 * in which bin a number or a date falls. A bin is the range between two breaks.
 */
public sealed interface CubeGroupBreaks permits CubeGroupBreaksByValue, CubeGroupBreaksByYears {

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

  /** Also true for a date without {@code groupBreaks}, because that has a break every year. */
  static boolean hasBreaks(Column column) {
    return column.getGroupBreaks() != null || isDate(column.getColumnType());
  }

  static void validateGroupBreaks(Column column) {
    if (column.getGroupBreaks() != null) {
      of(column);
    }
  }

  static CubeGroupBreaks of(Column column) {
    ColumnType type = column.getColumnType();
    if (!isDate(type) && !type.isNumericType()) {
      throw new MolgenisException(
          "groupBreaks needs a column with a number or a date, not " + type);
    }
    if (isDate(type)) {
      Matcher period =
          PERIOD.matcher(
              column.getGroupBreaks() == null
                  ? "1 year"
                  : String.join(",", column.getGroupBreaks()));
      if (period.matches()) {
        return new CubeGroupBreaksByYears(Integer.parseInt(period.group(1)), isDatetime(type));
      }
    }
    return new CubeGroupBreaksByValue(checkAndGetBreaks(column.getGroupBreaks(), type));
  }

  private static Object[] checkAndGetBreaks(String[] groupBreaks, ColumnType type) {
    Object[] breaks;
    try {
      breaks = toBreaks(groupBreaks, type);
    } catch (IllegalArgumentException | DateTimeException e) {
      throw createInvalidGroupBreakException(groupBreaks, type);
    }
    if (breaks.length == 0 || !Arrays.stream(breaks).allMatch(CubeGroupBreaks::isFinite)) {
      throw createInvalidGroupBreakException(groupBreaks, type);
    }
    for (int i = 1; i < breaks.length; i++) {
      if (!isAscending(breaks[i - 1], breaks[i])) {
        throw createInvalidGroupBreakException(groupBreaks, type);
      }
    }
    return breaks;
  }

  private static Object[] toBreaks(String[] groupBreaks, ColumnType type) {
    return switch (type.getBaseType()) {
      case INT -> TypeUtils.toIntArray(groupBreaks);
      case LONG -> TypeUtils.toLongArray(groupBreaks);
      case DECIMAL -> TypeUtils.toDecimalArray(groupBreaks);
      case DATE, DATE_ARRAY -> TypeUtils.toDateArray(groupBreaks);
      case DATETIME, DATETIME_ARRAY -> TypeUtils.toDateTimeArray(groupBreaks);
      default -> throw new IllegalArgumentException("No bins for " + type);
    };
  }

  private static boolean isFinite(@Nullable Object groupBreak) {
    return groupBreak != null
        && (!(groupBreak instanceof Double number) || Double.isFinite(number));
  }

  @SuppressWarnings("unchecked")
  private static boolean isAscending(Object lower, Object higher) {
    return ((Comparable<Object>) lower).compareTo(higher) < 0;
  }

  private static MolgenisException createInvalidGroupBreakException(
      String[] groupBreaks, ColumnType type) {
    String expected =
        isDate(type)
            ? "ascending dates such as '2000-01-01,2010-01-01', or a period such as '5 years'"
            : "ascending numbers of type " + type + " such as '18,65'";
    return new MolgenisException(
        "groupBreaks '" + String.join(",", groupBreaks) + "' must be " + expected);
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
}
