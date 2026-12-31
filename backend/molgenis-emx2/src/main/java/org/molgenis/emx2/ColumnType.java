package org.molgenis.emx2;

import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.Operator.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public enum ColumnType {
  // SIMPLE
  BOOL(Boolean.class, EQUALITY_OPERATORS),
  BOOL_ARRAY(Boolean[].class, EQUALITY_ARRAY_OPERATORS),
  UUID(java.util.UUID.class, EQUALITY_OPERATORS),
  UUID_ARRAY(java.util.UUID[].class, EQUALITY_ARRAY_OPERATORS),
  FILE(byte[].class, EXISTS_OPERATIONS),

  // STRING
  STRING(String.class, STRING_OPERATORS),
  STRING_ARRAY(String[].class, STRING_ARRAY_OPERATORS),
  ENUM(STRING),
  ENUM_ARRAY(STRING_ARRAY),
  MODULE(STRING),
  MODULE_ARRAY(STRING_ARRAY),
  TEXT(String.class, STRING_OPERATORS),
  TEXT_ARRAY(String[].class, STRING_ARRAY_OPERATORS),
  JSON(org.jooq.JSONB.class, STRING_OPERATORS),

  // NUMERIC
  INT(Integer.class, ORDINAL_OPERATORS),
  INT_ARRAY(Integer[].class, ORDINAL_ARRAY_OPERATORS),
  LONG(Long.class, ORDINAL_OPERATORS),
  LONG_ARRAY(Long[].class, ORDINAL_ARRAY_OPERATORS),
  DECIMAL(Double.class, ORDINAL_OPERATORS),
  DECIMAL_ARRAY(Double[].class, ORDINAL_ARRAY_OPERATORS),
  DATE(LocalDate.class, ORDINAL_OPERATORS),
  DATE_ARRAY(LocalDate[].class, ORDINAL_ARRAY_OPERATORS),
  DATETIME(LocalDateTime.class, ORDINAL_OPERATORS),
  DATETIME_ARRAY(LocalDateTime[].class, ORDINAL_ARRAY_OPERATORS),
  PERIOD(Period.class, ORDINAL_OPERATORS),
  PERIOD_ARRAY(Period[].class, ORDINAL_ARRAY_OPERATORS),

  // RELATIONSHIP
  REF(Object.class, MATCH_ANY, EQUALS, IS_NULL),
  REF_ARRAY(Object[].class, MATCH_ANY, MATCH_ALL, EQUALS, IS_NULL),
  REFBACK(Object[].class, REF_ARRAY.operators), // same as ref_array

  // LAYOUT and other constants
  HEADING(String.class), // use for layout elements or constant values
  SECTION(HEADING), // more coarse grained than heading to show large forms split in pages

  // format flavors that extend a baseType
  AUTO_ID(STRING),
  ONTOLOGY(
      REF,
      MATCH_ANY_INCLUDING_CHILDREN,
      MATCH_ANY_INCLUDING_PARENTS,
      MATCH_PATH,
      SEARCH_INCLUDING_PARENTS),
  ONTOLOGY_ARRAY(
      REF_ARRAY,
      MATCH_ANY_INCLUDING_CHILDREN,
      MATCH_ANY_INCLUDING_PARENTS,
      MATCH_PATH,
      SEARCH_INCLUDING_PARENTS),
  EMAIL(STRING, EMAIL_REGEX),
  EMAIL_ARRAY(STRING_ARRAY, EMAIL_REGEX),
  HYPERLINK(STRING, HYPERLINK_REGEX),
  HYPERLINK_ARRAY(STRING_ARRAY, HYPERLINK_REGEX),
  NON_NEGATIVE_INT(INT, NON_NEGATIVE_INT_REGEX),
  NON_NEGATIVE_INT_ARRAY(INT_ARRAY, NON_NEGATIVE_INT_REGEX),
  SELECT(REF),
  RADIO(REF),
  MULTISELECT(REF_ARRAY),
  CHECKBOX(REF_ARRAY);

  private Class javaType;
  private ColumnType baseType;
  private Operator[] operators;
  private Pattern validationRegexp;

  ColumnType(Class javaType, Operator... operators) {
    this.javaType = javaType;
    this.operators = operators;
  }

  ColumnType(ColumnType baseType, Operator... operators) {
    if (this.baseType != null) {
      throw new RuntimeException("Cannot extend an extended type");
    }
    this.baseType = baseType; // use to extend a base type
    this.operators =
        Stream.concat(Arrays.stream(baseType.operators), Arrays.stream(operators))
            .toArray(Operator[]::new);
  }

  ColumnType(ColumnType baseType, String validationRegexp) {
    if (this.baseType != null) {
      throw new RuntimeException("Cannot extend an extended type");
    }
    this.baseType = baseType; // use to extend a base type
    this.operators = this.baseType.operators;
    this.validationRegexp = Pattern.compile(validationRegexp);
  }

  public ColumnType getBaseType() {
    return Objects.requireNonNullElse(baseType, this);
  }

  public Class<?> getType() {
    if (baseType != null) {
      return baseType.getType();
    } else {
      return this.javaType;
    }
  }

  public Operator[] getOperators() {
    return this.operators;
  }

  /** throws exception when invalid */
  public void validate(Object value) {
    if (validationRegexp == null) {
      return;
    }
    if (value != null) {
      if (isArray()) {
        validate((Object[]) value);
      } else {
        Matcher matcher = validationRegexp.matcher(value.toString());
        if (!matcher.matches()) {
          throw new MolgenisException("Validation failed: '" + value + "' is not valid " + name());
        }
      }
    }
  }

  /** throws exception when invalid */
  public void validate(Object[] values) {
    for (Object value : values) {
      Matcher matcher = validationRegexp.matcher(value.toString());
      if (!matcher.matches()) {
        throw new MolgenisException("Validation failed: " + value + " is not valid " + name());
      }
    }
  }

  /** Check if value will be an array */
  public boolean isArray() {
    return this.getBaseType().name().endsWith("ARRAY") || this.isRefback();
  }

  /** Check basetype is REF, REF_ARRAY, REF_BACK */
  public boolean isReference() {
    return isRef() || isRefArray() || isRefback();
  }

  /** Check basetype is REF */
  public boolean isRef() {
    return REF.equals(getBaseType());
  }

  /** Check basetype is REF_ARRAY */
  public boolean isRefArray() {
    return REF_ARRAY.equals(getBaseType());
  }

  /** Check base type is REFBACK */
  public boolean isRefback() {
    return REFBACK.equals(getBaseType());
  }

  /** Check base type is FILE */
  public boolean isFile() {
    return FILE.equals(getBaseType());
  }

  /** Check base type is HEADING */
  public boolean isHeading() {
    return HEADING.equals(getBaseType());
  }

  public boolean isAtomicType() {
    return !isFile() && !isReference() && !isHeading();
  }

  public boolean isStringyType() {
    return STRING.equals(getBaseType())
        || STRING_ARRAY.equals(getBaseType())
        || TEXT.equals(getBaseType())
        || TEXT_ARRAY.equals(getBaseType());
  }

  public boolean isNumericType() {
    return INT.equals(getBaseType()) || DECIMAL.equals(getBaseType()) || LONG.equals(getBaseType());
  }

  public boolean isEnum() {
    return this == ENUM || this == ENUM_ARRAY;
  }

  public boolean isModule() {
    return this == MODULE || this == MODULE_ARRAY;
  }
}
