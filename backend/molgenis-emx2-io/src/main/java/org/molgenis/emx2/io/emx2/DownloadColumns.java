package org.molgenis.emx2.io.emx2;

import static org.molgenis.emx2.Constants.MG_DRAFT;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;

public final class DownloadColumns {
  private DownloadColumns() {
    // hidden
  }

  public static boolean isIncluded(String columnName, boolean includeSystemColumns) {
    return MG_DRAFT.equals(columnName) || !columnName.startsWith("mg_") || includeSystemColumns;
  }

  public static List<String> resolve(
      TableMetadata metadata, List<String> requestedColumnNames, boolean includeSystemColumns) {
    requireDownloadable(metadata);
    List<String> downloadNames =
        metadata.getDownloadColumnNames().stream().map(Column::getName).toList();
    if (requestedColumnNames == null || requestedColumnNames.isEmpty()) {
      return downloadNames.stream().filter(name -> isIncluded(name, includeSystemColumns)).toList();
    }

    Predicate<String> isInvalidDottedColumnName =
        name -> name.contains(".") && !downloadNames.contains(name);
    boolean hasInvalidDotted = requestedColumnNames.stream().anyMatch(isInvalidDottedColumnName);
    if (hasInvalidDotted) {
      throw new MolgenisException(
          "Cannot download dot-separated column(s) "
              + String.join(
                  ", ", requestedColumnNames.stream().filter(isInvalidDottedColumnName).toList())
              + "; only key parts of composite key references, such as owner.firstName, are"
              + " allowed");
    }

    List<String> unknownRequestedColumnIdentifiers = new ArrayList<>();
    Set<String> result = new LinkedHashSet<>();
    for (String nameOrId : requestedColumnNames) {
      if (nameOrId.contains(".")) {
        result.add(nameOrId);
        continue;
      }
      Column column = findColumn(metadata, nameOrId);
      if (column == null || column.isHeading()) {
        unknownRequestedColumnIdentifiers.add(nameOrId);
      } else {
        expand(column).stream().filter(downloadNames::contains).forEach(result::add);
      }
    }
    if (!unknownRequestedColumnIdentifiers.isEmpty()) {
      throw new MolgenisException(
          "Cannot download unknown column(s) "
              + String.join(", ", unknownRequestedColumnIdentifiers)
              + " of table "
              + metadata.getTableName());
    }
    return new ArrayList<>(result);
  }

  static void requireDownloadable(TableMetadata metadata) {
    if (metadata.getTableType() == TableType.MODULE) {
      throw new MolgenisException(
          "Table "
              + metadata.getTableName()
              + " is a module: its columns are in the download of table "
              + metadata.getRootTable().getTableName()
              + " and its subclasses");
    }
  }

  private static Column findColumn(TableMetadata metadata, String nameOrId) {
    Column column = metadata.getColumn(nameOrId);
    if (column == null) {
      column = metadata.getColumnByIdentifier(nameOrId);
    }
    if (column != null) {
      return column;
    }
    return metadata.getColumnsOfModules().stream()
        .filter(c -> c.getName().equals(nameOrId) || c.getIdentifier().equals(nameOrId))
        .findFirst()
        .orElse(null);
  }

  private static List<String> expand(Column column) {
    if (column.isFile()) {
      return List.of(column.getName(), column.getName() + "_filename");
    } else if (column.isReference()) {
      return column.getReferences().stream().map(Reference::getColumnName).toList();
    } else {
      return List.of(column.getName());
    }
  }
}
