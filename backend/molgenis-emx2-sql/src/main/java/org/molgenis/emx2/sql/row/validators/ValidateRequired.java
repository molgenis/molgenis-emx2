package org.molgenis.emx2.sql.row.validators;

import static org.molgenis.emx2.utils.JavaScriptUtils.executeJavascriptOnMap;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.Row;

public final class ValidateRequired {

  private ValidateRequired() {
    // hide constructor
  }

  public static void apply(Map<String, Object> context, Column column, Row row)
      throws MolgenisException {
    if (!row.isDraft() && !column.hasComputed() && !column.isAutoId()) {
      if (column.isRequired()) {
        checkNotEmpty(column, row, "");
      } else if (column.isConditionallyRequired()) {
        String error = checkRequiredExpression(context, column.getRequired());
        if (error != null) {
          checkNotEmpty(column, row, ": " + error);
        }
      }
    }
    if (column.isReference()) {
      List<Reference> refs = column.getReferences();
      int countNotNullNotOverlapping = 0;
      int countNotNull = 0;
      for (Reference ref : refs) {
        if (!row.isNull(ref.getColumnName(), ref.getPrimitiveType())) {
          if (!ref.isOverlapping()) {
            countNotNullNotOverlapping++;
          }
          countNotNull++;
        }
      }
      if (countNotNullNotOverlapping > 0 && countNotNull != refs.size()) {
        throw new MolgenisException(
            String.format(
                "Key (%s)=(%s) not present in table \"%s\"",
                refs.stream().map(Reference::getColumnName).collect(Collectors.joining(",")),
                refs.stream()
                    .map(
                        ref ->
                            row.isNull(ref.getColumnName(), ref.getPrimitiveType())
                                ? "NULL"
                                : row.getValueMap().get(ref.getColumnName()).toString())
                    .collect(Collectors.joining(",")),
                column.getRefTableName()));
      }
    }
  }

  private static void checkNotEmpty(Column column, Row row, String reason) {
    List<String> emptyFields = getEmptyFields(column, row);
    if (!emptyFields.isEmpty()) {
      throw new MolgenisException(
          (emptyFields.size() == 1 ? "column '" : "columns '")
              + String.join("', '", emptyFields)
              + (emptyFields.size() == 1 ? "' is required" : "' are required")
              + reason
              + " in "
              + row);
    }
  }

  /** For a reference, these are the names of the columns that hold the parts of its key. */
  private static List<String> getEmptyFields(Column column, Row row) {
    if (column.isReference()) {
      return column.getReferences().stream()
          .filter(ref -> row.isNull(ref.getColumnName(), ref.getPrimitiveType()))
          .map(Reference::getColumnName)
          .toList();
    }
    return row.isNull(column.getName(), column.getColumnType())
        ? List.of(column.getName())
        : List.of();
  }

  private static String checkRequiredExpression(
      Map<String, Object> context, String validationScript) {
    try {
      Object error = executeJavascriptOnMap(validationScript, context);
      if (error instanceof Boolean) {
        if ((Boolean) error) {
          return validationScript;
        }
        return null;
      }
      if (error != null) {
        return error.toString();
      }
    } catch (MolgenisException me) {
      throw me;
    }
    return null;
  }
}
