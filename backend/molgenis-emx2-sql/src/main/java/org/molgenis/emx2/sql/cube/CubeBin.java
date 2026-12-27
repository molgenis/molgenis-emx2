package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.val;

import java.time.DateTimeException;
import javax.annotation.Nullable;
import org.jooq.Condition;
import org.jooq.Field;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;

/**
 * A bin as its name gives it: {@code 18,65}, or {@code 65,} with an open end. It holds its lower
 * bound and leaves out its upper bound. The bounds of a period are whole years.
 */
public record CubeBin(@Nullable Object lowerBound, @Nullable Object upperBound) {

  public static CubeBin of(Column column, String name) {
    ColumnType type = column.getColumnType();
    String[] bounds = name.split(",", -1);
    if (bounds.length == 2) {
      try {
        Object lower = toBound(bounds[0], type);
        Object upper = toBound(bounds[1], type);
        boolean hasBothBounds = lower != null && upper != null;
        boolean hasOneBound = !hasBothBounds && (lower != null || upper != null);
        if (hasOneBound || (hasBothBounds && CubeGroupBreaks.isAscending(lower, upper))) {
          return new CubeBin(lower, upper);
        }
      } catch (IllegalArgumentException | DateTimeException e) {
        throw createInvalidBinException(column, name);
      }
    }
    throw createInvalidBinException(column, name);
  }

  public Condition holds(Field<?> value, ColumnType type) {
    Field<Object> comparable = CubeGroupBreaks.comparableTo(value, type);
    Condition isFromLower = lowerBound == null ? noCondition() : comparable.ge(val(lowerBound));
    return upperBound == null ? isFromLower : isFromLower.and(comparable.lt(val(upperBound)));
  }

  @Nullable
  private static Object toBound(String text, ColumnType type) {
    return text.isBlank() ? null : CubeGroupBreaks.toBreak(text.trim(), type);
  }

  private static MolgenisException createInvalidBinException(Column column, String name) {
    return new MolgenisException(
        "Bin '%s' of column '%s' must be a lower and a higher value with a comma between them, such as '%s'. One of the two can be empty"
            .formatted(
                name, column.getName(), CubeGroupBreaks.exampleOfBin(column.getColumnType())));
  }
}
