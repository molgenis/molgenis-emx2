package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;

import org.jooq.Field;
import org.jooq.Name;

interface StepField {

  Name alias();

  SelectedTable table();

  Field<?> sourceField();

  default Field<Object> fieldIn(Name step) {
    return field(step.append(alias()));
  }

  record HasRowsField(Name alias, SelectedTable table, Field<Boolean> sourceField)
      implements StepField {}

  record AggregateColumn(Name alias, SelectedTable table, Field<Object> sourceField)
      implements StepField {}
}
