package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jooq.Field;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;

/**
 * The bins of one column in a cube, from its {@code cubeBins} property: ascending boundaries, or
 * for a date a period of years. A bin is an integer in SQL. Boundaries give the number of
 * boundaries at or below the value, so 0 is the open bin below the first. A period gives the first
 * year of the bin. A date without the property is binned per year.
 */
public final class CubeBins {
  private static final Pattern YEARS =
      Pattern.compile("(\\d+)\\s+years?", Pattern.CASE_INSENSITIVE);
  private static final String TIME_PART = "T00:00:00";
  static final String FROM = "from";
  static final String TO = "to";
  private static final int DATE_LENGTH = 10;

  private final ColumnType scalar;
  private final int years;
  private final List<String> literals;
  private final List<Object> values;
  private final List<BigDecimal> numberBoundaries;
  private final List<LocalDateTime> momentBoundaries;
  private final Map<Integer, Map<String, Object>> ranges = new HashMap<>();

  private CubeBins(ColumnType scalar, int years, List<String> literals, List<Object> values) {
    this.scalar = scalar;
    this.years = years;
    this.literals = literals;
    this.values = values;
    this.numberBoundaries =
        isDate(scalar)
            ? List.of()
            : values.stream().map(v -> new BigDecimal(v.toString())).toList();
    this.momentBoundaries =
        isDate(scalar) ? values.stream().map(v -> moment(v.toString())).toList() : List.of();
  }

  /** The type the bins are compared as, or null when the column cannot be binned. */
  static ColumnType scalarOf(Column column) {
    return switch (column.getColumnType()) {
      case INT, NON_NEGATIVE_INT -> ColumnType.INT;
      case LONG -> ColumnType.LONG;
      case DECIMAL -> ColumnType.DECIMAL;
      case DATE, DATE_ARRAY -> ColumnType.DATE;
      case DATETIME, DATETIME_ARRAY -> ColumnType.DATETIME;
      default -> null;
    };
  }

  static boolean isDate(ColumnType scalar) {
    return scalar == ColumnType.DATE || scalar == ColumnType.DATETIME;
  }

  /** Rejects a {@code cubeBins} value the column cannot use. */
  public static void validate(Column column) {
    String bins = column.getCubeBins();
    if (bins == null || bins.isBlank()) {
      return;
    }
    if (scalarOf(column) == null) {
      throw new MolgenisException(
          "cubeBins can only be set on a number, date or datetime column, not on "
              + column.getColumnType());
    }
    of(column);
  }

  /**
   * The bins of a binnable column: its property, or per year for a date without one. A number
   * without the property has none.
   */
  static CubeBins of(Column column) {
    ColumnType scalar = scalarOf(column);
    String bins = column.getCubeBins();
    if (bins == null || bins.isBlank()) {
      return isDate(scalar) ? new CubeBins(scalar, 1, List.of(), List.of()) : null;
    }
    Matcher period = YEARS.matcher(bins.trim());
    if (period.matches()) {
      return ofPeriod(scalar, period.group(1));
    }
    try {
      return ofBoundaries(scalar, bins);
    } catch (NumberFormatException | ArithmeticException | DateTimeParseException e) {
      throw new MolgenisException(
          "cubeBins '" + bins + "' is no list of " + scalar + " boundaries: " + e.getMessage());
    }
  }

  private static CubeBins ofPeriod(ColumnType scalar, String number) {
    if (!isDate(scalar)) {
      throw new MolgenisException("cubeBins period '" + number + " years' needs a date column");
    }
    int years = Integer.parseInt(number);
    if (years < 1) {
      throw new MolgenisException("cubeBins period must be at least 1 year");
    }
    return new CubeBins(scalar, years, List.of(), List.of());
  }

  private static CubeBins ofBoundaries(ColumnType scalar, String bins) {
    List<String> literals = new ArrayList<>();
    List<Object> values = new ArrayList<>();
    Object previous = null;
    for (String part : bins.split(",")) {
      String text = part.trim();
      Object parsed = isDate(scalar) ? LocalDate.parse(text) : number(text);
      if (previous != null && compare(previous, parsed) >= 0) {
        throw new MolgenisException("cubeBins boundaries must ascend, found: " + bins);
      }
      previous = parsed;
      literals.add(isDate(scalar) ? "'" + parsed + "'" : ((BigDecimal) parsed).toPlainString());
      values.add(output(scalar, parsed));
    }
    return new CubeBins(scalar, 0, literals, values);
  }

  private static BigDecimal number(String text) {
    return new BigDecimal(text);
  }

  private static int compare(Object left, Object right) {
    if (left instanceof BigDecimal number) {
      return number.compareTo((BigDecimal) right);
    }
    return ((LocalDate) left).compareTo((LocalDate) right);
  }

  private static Object output(ColumnType scalar, Object parsed) {
    return switch (scalar) {
      case INT -> ((BigDecimal) parsed).intValueExact();
      case LONG -> ((BigDecimal) parsed).longValueExact();
      case DECIMAL -> ((BigDecimal) parsed).doubleValue();
      case DATETIME -> parsed + TIME_PART;
      default -> parsed.toString();
    };
  }

  /** Whether a bound of a range equals the start of a bin, so the range holds whole bins. */
  boolean isBoundary(Object bound) {
    String text = String.valueOf(bound).trim();
    try {
      if (!isDate(scalar)) {
        BigDecimal number =
            scalar == ColumnType.DECIMAL
                ? new BigDecimal(text)
                : new BigDecimal(new BigInteger(text));
        return numberBoundaries.stream().anyMatch(boundary -> boundary.compareTo(number) == 0);
      }
      LocalDateTime moment = moment(text);
      if (years > 0) {
        return LocalTime.MIDNIGHT.equals(moment.toLocalTime())
            && moment.getDayOfYear() == 1
            && moment.getYear() % years == 0;
      }
      return momentBoundaries.contains(moment);
    } catch (NumberFormatException | DateTimeParseException e) {
      return false;
    }
  }

  private static LocalDateTime moment(String text) {
    if (text.length() <= DATE_LENGTH) {
      return LocalDate.parse(text).atStartOfDay();
    }
    return LocalDateTime.parse(text.replace(' ', 'T'));
  }

  /** The boundaries a range may use, in words for an error. */
  String describeBoundaries() {
    if (years > 1) {
      return "1 January of a year that is a multiple of " + years;
    }
    if (years == 1) {
      return "1 January of any year";
    }
    return String.join(", ", values.stream().map(Object::toString).toList());
  }

  /** The integer bin of a value, null for a null value. */
  Field<Integer> index(Field<?> value) {
    if (years > 0) {
      return field(
          "cast(floor(extract(year from {0}) / " + years + ") * " + years + " as integer)",
          Integer.class,
          value);
    }
    return field(
        "width_bucket({0}, cast(array[" + String.join(",", literals) + "] as " + sqlType() + "[]))",
        Integer.class,
        value);
  }

  private String sqlType() {
    return switch (scalar) {
      case INT -> "int";
      case LONG -> "bigint";
      case DECIMAL -> "decimal";
      case DATE -> "date";
      default -> "timestamp";
    };
  }

  /** The {@code from} and {@code to} of a bin, null for a null bin. */
  Map<String, Object> range(Integer bin) {
    if (bin == null) {
      return null;
    }
    return ranges.computeIfAbsent(bin, this::buildRange);
  }

  private Map<String, Object> buildRange(int bin) {
    Map<String, Object> range = new LinkedHashMap<>();
    if (years > 0) {
      range.put(FROM, yearStart(bin));
      range.put(TO, yearStart(bin + years));
    } else {
      range.put(FROM, bin == 0 ? null : values.get(bin - 1));
      range.put(TO, bin == values.size() ? null : values.get(bin));
    }
    return range;
  }

  private String yearStart(int year) {
    return String.format("%04d-01-01", year) + (scalar == ColumnType.DATETIME ? TIME_PART : "");
  }
}
