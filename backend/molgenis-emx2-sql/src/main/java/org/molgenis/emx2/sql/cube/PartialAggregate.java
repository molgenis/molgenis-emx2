package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.field;

import java.util.List;
import org.jooq.Field;
import org.jooq.Name;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedAggregate;

/**
 * An aggregate that the CTE of its list table already computes per parent row. Each CTE above it,
 * and the groups, add the numbers up. An average needs a sum and the number of values.
 */
record PartialAggregate(SelectedTable table, SelectedAggregate aggregate, Name valueCountAlias) {

  List<Field<?>> ofRows() {
    return switch (aggregate.function()) {
      case COUNT, EXISTS, RANGE -> List.of(count().as(aggregate.alias()));
      case SUM -> List.of(sum(aggregate.column().sourceField()).as(aggregate.alias()));
      case AVG ->
          List.of(
              sum(aggregate.column().sourceField()).as(aggregate.alias()),
              count(aggregate.column().sourceField()).as(valueCountAlias));
    };
  }

  // REVIEW 0240: same name, new body: a switch over all aggregates.
  List<Field<?>> addedUpFrom(Name listTable) {
    Field<?> sum = sumFrom(listTable, aggregate.alias()).as(aggregate.alias());
    return switch (aggregate.function()) {
      case COUNT, EXISTS, RANGE, SUM -> List.of(sum);
      case AVG -> List.of(sum, sumFrom(listTable, valueCountAlias).as(valueCountAlias));
    };
  }

  Field<?> totalFrom(Name listTable) {
    Field<?> sum = sumFrom(listTable, aggregate.alias());
    Field<?> total =
        switch (aggregate.function()) {
          case COUNT, EXISTS, RANGE -> field("cast(coalesce({0}, 0) as bigint)", sum);
          case SUM -> sum;
          case AVG -> field("{0} / nullif({1}, 0)", sum, sumFrom(listTable, valueCountAlias));
        };
    return total.as(aggregate.alias());
  }

  private static Field<?> sumFrom(Name listTable, Name alias) {
    return sum(field(listTable.append(alias)));
  }

  private static Field<?> sum(Field<?> values) {
    return field("sum({0})", values);
  }
}
