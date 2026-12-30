package org.molgenis.emx2.sql.groupby;

import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.joining;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.TableMetadata;

/** The columns on a path of {@code _by}. All but the last are links. */
public record GroupByPath(TableMetadata start, List<Column> columns) {

  public GroupByPath {
    requireNonNull(start);
    requireNonNull(columns);
  }

  /** From a path with column identifiers, as GraphQL has it, to one with column names. */
  public static String toColumnNames(TableMetadata start, String path) {
    return findColumns(start, path, TableMetadata::getColumnByIdIncludingSubclasses).stream()
        .map(Column::getName)
        .collect(joining("."));
  }

  static GroupByPath of(TableMetadata start, String path) {
    return new GroupByPath(
        start, findColumns(start, path, TableMetadata::getColumnByNameIncludingSubclasses));
  }

  private static List<Column> findColumns(
      TableMetadata start, String path, BiFunction<TableMetadata, String, Column> findColumn) {
    List<Column> result = new ArrayList<>();
    TableMetadata table = start;
    for (String step : path.split("\\.", -1)) {
      if (!result.isEmpty()) {
        Column link = result.getLast();
        if (!link.isReference()) {
          throw new MolgenisException(
              "%s: %s of %s is not a link"
                  .formatted(path, link.getIdentifier(), table.getTableName()));
        }
        table = link.getRefTable();
        GroupByPermissions.checkUsePermitted(table);
      }
      Column column = findColumn.apply(table, step);
      if (column == null) {
        throw new MolgenisException(
            "%s: %s has no column %s".formatted(path, table.getTableName(), step));
      }
      result.add(column);
    }
    return result;
  }

  Column end() {
    return columns.getLast();
  }

  List<Column> links() {
    return end().isReference() ? columns : columns.subList(0, columns.size() - 1);
  }

  /** The table after this number of links. */
  TableMetadata tableAfter(int links) {
    return links == 0 ? start : columns.get(links - 1).getRefTable();
  }

  @Override
  public String toString() {
    return columns.stream().map(Column::getIdentifier).collect(joining("."));
  }
}
