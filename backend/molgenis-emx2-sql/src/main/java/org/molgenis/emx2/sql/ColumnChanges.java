package org.molgenis.emx2.sql;

import java.util.Arrays;
import java.util.Objects;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Semantic;

final class ColumnChanges {

  private ColumnChanges() {}

  static boolean isUnchanged(Column current, Column changed) {
    return !refConstraintsChanged(current, changed)
        && (changed.getPosition() == null
            || Objects.equals(current.getPosition(), changed.getPosition()))
        && current.getKey() == changed.getKey()
        && Objects.equals(current.getRequired(), changed.getRequired())
        && Objects.equals(current.isReadonly(), changed.isReadonly())
        && Objects.equals(current.isIndexed(), changed.isIndexed())
        && Objects.equals(current.getDefaultValue(), changed.getDefaultValue())
        && Objects.equals(current.getValidation(), changed.getValidation())
        && Objects.equals(current.getVisible(), changed.getVisible())
        && Objects.equals(current.getComputed(), changed.getComputed())
        && Objects.equals(current.getRefLabel(), changed.getRefLabel())
        && Objects.equals(current.getFormLabel(), changed.getFormLabel())
        && Objects.equals(current.getDisplay(), changed.getDisplay())
        && Objects.equals(current.getLabels(), changed.getLabels())
        && Objects.equals(current.getDescriptions(), changed.getDescriptions())
        && Objects.equals(current.getSettings(), changed.getSettings())
        && Arrays.equals(semanticsOf(current), semanticsOf(changed))
        && Arrays.equals(current.getProfiles(), changed.getProfiles())
        && Arrays.equals(current.getAllowedValues(), changed.getAllowedValues());
  }

  private static String[] semanticsOf(Column column) {
    Semantic[] semantics = column.getSemantics();
    return semantics == null
        ? null
        : Arrays.stream(semantics).map(Semantic::toString).toArray(String[]::new);
  }

  static boolean refConstraintsChanged(Column current, Column changed) {
    return !Objects.equals(current.getName(), changed.getName())
        || !Objects.equals(current.getColumnType(), changed.getColumnType())
        || !Objects.equals(current.getRefSchemaName(), changed.getRefSchemaName())
        || !Objects.equals(current.getRefTableName(), changed.getRefTableName())
        || !Objects.equals(current.getRefLink(), changed.getRefLink())
        || !Objects.equals(current.getRefBack(), changed.getRefBack())
        || !Objects.equals(current.isCascadeDelete(), changed.isCascadeDelete());
  }
}
