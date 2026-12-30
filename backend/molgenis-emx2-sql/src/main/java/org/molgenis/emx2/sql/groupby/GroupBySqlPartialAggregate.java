package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.max;
import static org.jooq.impl.DSL.min;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.nullif;
import static org.jooq.impl.SQLDataType.BIGINT;

import java.math.BigDecimal;
import java.util.List;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.impl.DSL;

/**
 * An aggregate that the CTE of its list table already computes per parent row. Each CTE above it,
 * and the groups, combine the numbers. An average needs a sum and the number of values.
 */
record GroupBySqlPartialAggregate(
    GroupBySelectedTable table, GroupBySelectedAggregate aggregate, Name valueCountAlias) {

  List<Field<?>> fromRows() {
    return switch (aggregate.function()) {
      case COUNT, EXISTS, RANGE -> List.of(count().as(aggregate.alias()));
      case SUM -> List.of(sum(aggregate.column().sourceField()).as(aggregate.alias()));
      case AVG ->
          List.of(
              sum(aggregate.column().sourceField()).as(aggregate.alias()),
              count(aggregate.column().sourceField()).as(valueCountAlias));
      case MIN -> List.of(min(aggregate.column().sourceField()).as(aggregate.alias()));
      case MAX -> List.of(max(aggregate.column().sourceField()).as(aggregate.alias()));
    };
  }

  List<Field<?>> fromListBelow(Name listTable) {
    Field<?> combined = combinedFrom(listTable).as(aggregate.alias());
    return switch (aggregate.function()) {
      case COUNT, EXISTS, RANGE, SUM, MIN, MAX -> List.of(combined);
      case AVG -> List.of(combined, sumFrom(listTable, valueCountAlias).as(valueCountAlias));
    };
  }

  Field<?> totalFromList(Name listTable) {
    Field<BigDecimal> combined = combinedFrom(listTable);
    Field<?> total =
        switch (aggregate.function()) {
          case COUNT, EXISTS, RANGE -> coalesce(combined, inline(BigDecimal.ZERO)).cast(BIGINT);
          case SUM, MIN, MAX -> combined;
          case AVG ->
              combined.div(nullif(sumFrom(listTable, valueCountAlias), inline(BigDecimal.ZERO)));
        };
    return total.as(aggregate.alias());
  }

  private Field<BigDecimal> combinedFrom(Name listTable) {
    Field<BigDecimal> parts = field(name(listTable, aggregate.alias()), BigDecimal.class);
    return switch (aggregate.function()) {
      case COUNT, EXISTS, RANGE, SUM, AVG -> sum(parts);
      case MIN -> min(parts);
      case MAX -> max(parts);
    };
  }

  private static Field<BigDecimal> sumFrom(Name listTable, Name alias) {
    return sum(field(name(listTable, alias)));
  }

  private static Field<BigDecimal> sum(Field<?> values) {
    return DSL.sum(values.coerce(BigDecimal.class));
  }
}
