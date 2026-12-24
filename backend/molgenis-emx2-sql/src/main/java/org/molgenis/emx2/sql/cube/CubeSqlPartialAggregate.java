package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.max;
import static org.jooq.impl.DSL.min;

import java.util.List;
import org.jooq.Field;
import org.jooq.Name;
import org.molgenis.emx2.sql.cube.CubeSelectedField.SelectedAggregate;

/**
 * An aggregate that the CTE of its list table already computes per parent row. Each CTE above it,
 * and the groups, combine the numbers. An average needs a sum and the number of values.
 */
record CubeSqlPartialAggregate(
    CubeSelectedTable table, SelectedAggregate aggregate, Name valueCountAlias) {

  List<Field<?>> ofRows() {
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

  // REVIEW 0240: same name, new body: a switch over all aggregates.
  List<Field<?>> addedUpFrom(Name listTable) {
    Field<?> combined = combinedFrom(listTable).as(aggregate.alias());
    return switch (aggregate.function()) {
      case COUNT, EXISTS, RANGE, SUM, MIN, MAX -> List.of(combined);
      case AVG -> List.of(combined, sumFrom(listTable, valueCountAlias).as(valueCountAlias));
    };
  }

  Field<?> totalFrom(Name listTable) {
    Field<?> combined = combinedFrom(listTable);
    Field<?> total =
        switch (aggregate.function()) {
          case COUNT, EXISTS, RANGE -> field("cast(coalesce({0}, 0) as bigint)", combined);
          case SUM, MIN, MAX -> combined;
          case AVG -> field("{0} / nullif({1}, 0)", combined, sumFrom(listTable, valueCountAlias));
        };
    return total.as(aggregate.alias());
  }

  private Field<?> combinedFrom(Name listTable) {
    Field<Object> parts = field(listTable.append(aggregate.alias()));
    return switch (aggregate.function()) {
      case COUNT, EXISTS, RANGE, SUM, AVG -> sum(parts);
      case MIN -> min(parts);
      case MAX -> max(parts);
    };
  }

  private static Field<?> sumFrom(Name listTable, Name alias) {
    return sum(field(listTable.append(alias)));
  }

  private static Field<?> sum(Field<?> values) {
    return field("sum({0})", values);
  }
}
