package org.molgenis.emx2.fuzz.driver;

import static org.molgenis.emx2.ColumnType.DATE;

import java.time.LocalDate;
import org.molgenis.emx2.ColumnType;

/** Converts values between the model's Java types and GraphQL. */
final class GraphqlValues {

  private GraphqlValues() {}

  static Object toGraphql(Object value) {
    if (value instanceof LocalDate date) {
      return date.toString();
    }
    return value;
  }

  static Object fromGraphql(ColumnType type, Object value) {
    if (value != null && type == DATE) {
      return LocalDate.parse((String) value);
    }
    return value;
  }
}
