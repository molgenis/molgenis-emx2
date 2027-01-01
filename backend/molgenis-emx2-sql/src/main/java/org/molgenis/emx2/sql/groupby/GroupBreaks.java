package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.extract;
import static org.jooq.impl.SQLDataType.INTEGER;

import java.time.DateTimeException;
import java.time.Period;
import java.util.Arrays;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import org.jooq.DatePart;
import org.jooq.Field;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.utils.TypeUtils;

/**
 * The values where a new group starts, as the {@code groupBreaks} of a column gives them. A bin is
 * the range between two breaks.
 */
public final class GroupBreaks {

  private static final Pattern PERIOD = Pattern.compile("[1-9]\\d{0,3} years?");

  private GroupBreaks() {
    // hide constructor
  }

  public static void validateGroupBreaks(Column column) {
    String[] groupBreaks = column.getGroupBreaks();
    ColumnType type = column.getColumnType();
    if (groupBreaks == null) {
      return;
    }
    if (!isPeriod(type) && !isDate(type) && !type.isNumericType()) {
      throw new MolgenisException(
          "groupBreaks needs a column with a number, a date or a period, not " + type);
    }
    if (isDate(type) && PERIOD.matcher(String.join(",", groupBreaks)).matches()) {
      return;
    }
    checkAndGetBreaks("groupBreaks", groupBreaks, type);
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
    Field<?> result = isPeriod(type) ? extract(value, DatePart.YEAR).cast(INTEGER) : value;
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

  private static boolean isPeriod(ColumnType type) {
    return type == ColumnType.PERIOD || type == ColumnType.PERIOD_ARRAY;
  }

  private static boolean isDate(ColumnType type) {
    return type == ColumnType.DATE
        || type == ColumnType.DATE_ARRAY
        || type == ColumnType.DATETIME
        || type == ColumnType.DATETIME_ARRAY;
  }
}
