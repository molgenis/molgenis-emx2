package org.molgenis.emx2.sql.groupby;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.temporal.Temporal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import org.jooq.Field;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.utils.TypeUtils;

/**
 * The values where a new group starts, as the {@code groupBreaks} of a column gives them. They tell
 * in which bin a number, a date or a period falls. A bin is the range between two breaks.
 */
public sealed interface GroupBreaks
    permits GroupBreaksByValue, GroupBreaksByWholeYears, GroupBreaksByYears {

  Pattern PERIOD = Pattern.compile("([1-9]\\d{0,3}) years?");
  Pattern FIVE_OR_MORE_DIGITS = Pattern.compile("^-?\\d{5,}");

  /** The number of the bin that holds the value. A higher value never has a lower number. */
  Field<Integer> binNumber(Field<?> value);

  Object lowerBound(int binNumber);

  Object upperBound(int binNumber);

  /** Whether a bin starts at this value. The years of a period are an Integer. */
  boolean isBreak(Object value);

  /** True when each of these bins is one or more bins of the other. */
  boolean mergesBinsOf(GroupBreaks other);

  /** The bin with exactly these bounds, or null. The years of a period are an Integer. */
  @Nullable
  Integer findBinNumber(@Nullable Object lowerBound, @Nullable Object upperBound);

  /** The name is what a filter on this bin takes. An open end is empty. */
  default Map<String, Object> toNameAndLabel(int binNumber) {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("name", toText(lowerBound(binNumber)) + "," + toText(upperBound(binNumber)));
    result.put("label", label(binNumber));
    return result;
  }

  default String label(int binNumber) {
    Object lower = lowerBound(binNumber);
    Object upper = upperBound(binNumber);
    if (lower == null) {
      return (upper instanceof Temporal ? "before " : "under ") + toLabelText(upper);
    }
    if (upper == null) {
      return lower instanceof Temporal
          ? "from " + toLabelText(lower)
          : toLabelText(lower) + " and over";
    }
    return toLabelText(lower) + " to " + toLabelText(upper);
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

  static GroupBreaks of(Column column) {
    return of("groupBreaks", column.getGroupBreaks(), column.getColumnType());
  }

  /** The argument is what a user calls these breaks. A date has a break every year by itself. */
  static GroupBreaks of(String argument, @Nullable String[] groupBreaks, ColumnType type) {
    if (isPeriod(type)) {
      return new GroupBreaksByWholeYears(checkAndGetBreaks(argument, groupBreaks, type));
    }
    if (!isDate(type) && !type.isNumericType()) {
      throw new MolgenisException(
          argument + " needs a column with a number, a date or a period, not " + type);
    }
    if (isDate(type)) {
      Matcher period =
          PERIOD.matcher(groupBreaks == null ? "1 year" : String.join(",", groupBreaks));
      if (period.matches()) {
        return new GroupBreaksByYears(Integer.parseInt(period.group(1)), isDatetime(type));
      }
    }
    return new GroupBreaksByValue(checkAndGetBreaks(argument, groupBreaks, type));
  }

  private static Object[] checkAndGetBreaks(
      String argument, String[] groupBreaks, ColumnType type) {
    Object[] breaks;
    try {
      breaks = toBreaks(groupBreaks, type);
    } catch (IllegalArgumentException | DateTimeException e) {
      throw createInvalidGroupBreakException(argument, groupBreaks, type);
    }
    if (breaks.length == 0 || !Arrays.stream(breaks).allMatch(GroupBreaks::isFinite)) {
      throw createInvalidGroupBreakException(argument, groupBreaks, type);
    }
    for (int i = 1; i < breaks.length; i++) {
      if (!isAscending(breaks[i - 1], breaks[i])) {
        throw createInvalidGroupBreakException(argument, groupBreaks, type);
      }
    }
    return breaks;
  }

  private static Object[] toBreaks(String[] groupBreaks, ColumnType type) {
    return switch (type.getBaseType()) {
      case INT, INT_ARRAY -> TypeUtils.toIntArray(groupBreaks);
      case LONG, LONG_ARRAY -> TypeUtils.toLongArray(groupBreaks);
      case DECIMAL, DECIMAL_ARRAY -> TypeUtils.toDecimalArray(groupBreaks);
      case DATE, DATE_ARRAY -> TypeUtils.toDateArray(groupBreaks);
      case DATETIME, DATETIME_ARRAY -> TypeUtils.toDateTimeArray(groupBreaks);
      case PERIOD, PERIOD_ARRAY -> toWholeYears(TypeUtils.toPeriodArray(groupBreaks));
      default -> throw new IllegalArgumentException("No bins for " + type);
    };
  }

  static Object toBreak(String text, ColumnType type) {
    return checkAndGetBreaks("A break", new String[] {text}, type)[0];
  }

  /** The value as a break of this type compares with it: a period in whole years. */
  @SuppressWarnings("unchecked")
  static Field<Object> comparableTo(Field<?> value, ColumnType type) {
    Field<?> result = isPeriod(type) ? GroupBreaksByWholeYears.wholeYears(value) : value;
    return (Field<Object>) result;
  }

  static String exampleOfBin(ColumnType type) {
    if (isPeriod(type)) {
      return "P18Y,P65Y";
    }
    return isDate(type) ? "2000-01-01,2010-01-01" : "18,65";
  }

  private static Integer[] toWholeYears(Period[] periods) {
    return Arrays.stream(periods).map(GroupBreaks::toWholeYears).toArray(Integer[]::new);
  }

  private static Integer toWholeYears(@Nullable Period period) {
    if (period == null || !period.equals(Period.ofYears(period.getYears()))) {
      throw new IllegalArgumentException("Not a number of whole years: " + period);
    }
    return period.getYears();
  }

  private static boolean isFinite(@Nullable Object groupBreak) {
    return groupBreak != null
        && (!(groupBreak instanceof Double number) || Double.isFinite(number));
  }

  @SuppressWarnings("unchecked")
  static boolean isAscending(Object lower, Object higher) {
    return ((Comparable<Object>) lower).compareTo(higher) < 0;
  }

  private static MolgenisException createInvalidGroupBreakException(
      String argument, String[] groupBreaks, ColumnType type) {
    String expected;
    if (isPeriod(type)) {
      expected = "ascending periods of whole years such as 'P0Y,P18Y,P65Y'";
    } else if (isDate(type)) {
      expected = "ascending dates such as '2000-01-01,2010-01-01', or a period such as '5 years'";
    } else {
      expected = "ascending numbers of type " + type + " such as '18,65'";
    }
    return new MolgenisException(
        argument + " '" + String.join(",", groupBreaks) + "' must be " + expected);
  }

  static boolean isPeriod(ColumnType type) {
    return type == ColumnType.PERIOD || type == ColumnType.PERIOD_ARRAY;
  }

  private static boolean isDate(ColumnType type) {
    return type == ColumnType.DATE || type == ColumnType.DATE_ARRAY || isDatetime(type);
  }

  private static boolean isDatetime(ColumnType type) {
    return type == ColumnType.DATETIME || type == ColumnType.DATETIME_ARRAY;
  }

  static String toText(@Nullable Object bound) {
    return switch (bound) {
      case null -> "";
      case LocalDateTime dateTime -> dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
      case Double number -> BigDecimal.valueOf(number).stripTrailingZeros().toPlainString();
      // a period of zero years would write itself as P0D
      case Period period -> "P" + period.getYears() + "Y";
      default -> bound.toString();
    };
  }

  /** A number below 10,000 has no separator, because it can be a year. */
  private static String toLabelText(Object bound) {
    String text =
        bound instanceof Period period ? String.valueOf(period.getYears()) : toText(bound);
    return FIVE_OR_MORE_DIGITS
        .matcher(text)
        .replaceFirst(digits -> digits.group().replaceAll("\\B(?=(\\d{3})+$)", ","));
  }
}
