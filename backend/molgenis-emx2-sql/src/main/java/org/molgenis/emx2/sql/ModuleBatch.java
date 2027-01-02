package org.molgenis.emx2.sql;

import static org.molgenis.emx2.MutationType.INSERT;
import static org.molgenis.emx2.MutationType.SAVE;
import static org.molgenis.emx2.MutationType.UPDATE;

import java.util.*;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.molgenis.emx2.*;

/**
 * The module data of one batch of rows, written beside the rows of the table itself. A row has a
 * module row for each module its module columns select, and no others.
 *
 * <p>Call {@link #validate} after the columns of the table are resolved and {@link #write} after
 * its rows are written.
 */
class ModuleBatch {
  private final SqlTable table;
  private final MutationType type;
  private final Set<String> columnsProvided;
  private final List<Row> rows;
  private final List<Row> storedRows;
  private final List<Column> moduleColumns;
  private final List<SqlTable> modules;
  private final List<Set<String>> storedSelections = new ArrayList<>();
  private final List<Set<String>> selections = new ArrayList<>();
  private final Map<String, Map<Integer, Row>> storedModuleRows = new HashMap<>();

  /**
   * @param rows the rows to validate and write, completed in place with the stored values they keep
   * @param storedRows for each row the stored row of the table, or null when there is none
   */
  ModuleBatch(
      SqlTable table,
      MutationType type,
      Set<String> columnsProvided,
      List<Row> rows,
      List<Row> storedRows) {
    this.table = table;
    this.type = type;
    this.columnsProvided = columnsProvided;
    this.rows = rows;
    this.storedRows = storedRows;
    this.moduleColumns = table.getMetadata().getModuleColumns();
    this.modules = moduleColumns.isEmpty() ? List.of() : loadModules();
    if (!modules.isEmpty()) {
      readStoredSelections();
      if (type == SAVE) {
        keepStoredSelections();
      }
      readStoredModuleRows();
    }
  }

  private List<SqlTable> loadModules() {
    Database database = table.getSchema().getDatabase();
    return table.getMetadata().getModuleTables().stream()
        .map(
            module ->
                (SqlTable)
                    database.getSchema(module.getSchemaName()).getTable(module.getTableName()))
        .toList();
  }

  private void readStoredSelections() {
    for (Row stored : storedRows) {
      storedSelections.add(stored == null ? Set.of() : getSelection(stored));
    }
  }

  private Set<String> getSelection(Row row) {
    Set<String> names = new HashSet<>();
    for (Column column : moduleColumns) {
      String[] values = row.getStringArray(column.getName());
      if (values != null) {
        Collections.addAll(names, values);
      }
    }
    Set<String> result = new HashSet<>();
    for (TableMetadata module : table.getMetadata().getModuleTables(names)) {
      result.add(module.getTableName());
    }
    return result;
  }

  // a save overwrites every column of the table, so an unsent module column must be filled
  private void keepStoredSelections() {
    for (int i = 0; i < rows.size(); i++) {
      Row row = rows.get(i);
      Row stored = storedRows.get(i);
      for (Column column : moduleColumns) {
        if (stored != null && !row.getColumnNames().contains(column.getName())) {
          row.set(column.getName(), stored.getValueMap().get(column.getName()));
        }
      }
    }
  }

  private void readStoredModuleRows() {
    boolean keepsFiles = rows.stream().anyMatch(row -> !row.getKeptFiles().isEmpty());
    if (type != UPDATE && !(type == SAVE && keepsFiles)) {
      return;
    }
    for (SqlTable module : modules) {
      List<Integer> indexes = indexes(i -> storedSelections.get(i).contains(module.getName()));
      if (!indexes.isEmpty()) {
        storedModuleRows.put(module.getName(), readStoredRows(module, indexes));
        indexes.forEach(i -> completeWithStoredValues(module, i));
      }
    }
  }

  private Map<Integer, Row> readStoredRows(SqlTable module, List<Integer> indexes) {
    List<Row> keys = indexes.stream().map(rows::get).toList();
    boolean skipBinaryData =
        type == UPDATE
            && SqlTable.containsBinaryField(SqlTable.getUpdateColumns(module, columnsProvided));
    List<SqlTable.UpdatePair> pairs =
        SqlTable.pair(
            keys,
            module.getLocalRowsByRowKey(keys, skipBinaryData),
            table.getMetadata().getPrimaryKeyColumns());
    Map<Integer, Row> result = new HashMap<>();
    for (int i = 0; i < indexes.size(); i++) {
      if (pairs.get(i).existing() != null) {
        result.put(indexes.get(i), pairs.get(i).existing());
      }
    }
    return result;
  }

  private void completeWithStoredValues(SqlTable module, int index) {
    Row stored = storedModuleRows.get(module.getName()).get(index);
    if (stored == null) {
      return;
    }
    Row row = rows.get(index);
    if (type == UPDATE) {
      rows.set(index, stored.overrideWith(row, Set.of()));
    } else {
      Set<String> moduleFiles = new HashSet<>(row.getKeptFiles());
      moduleFiles.retainAll(module.getMetadata().getNonInheritedColumnNames());
      SqlTable.copyFiles(moduleFiles, stored, row);
    }
  }

  /**
   * Applies the rules of the columns of the selected modules.
   *
   * @param columns all columns of the table
   * @param writtenColumns the columns of the table that this write changes on a stored row
   */
  void validate(List<Column> columns, List<Column> writtenColumns) {
    if (modules.isEmpty()) {
      return;
    }
    Map<Set<String>, SqlRowProcessor> processors = new HashMap<>();
    for (int i = 0; i < rows.size(); i++) {
      Row row = rows.get(i);
      if (type == UPDATE && storedRows.get(i) == null) {
        selections.add(Set.of());
        continue;
      }
      if (storedRows.get(i) != null) {
        restoreUnwrittenSelections(row, storedRows.get(i), writtenColumns);
      }
      Set<String> selection = getSelection(row);
      selections.add(selection);
      if (!selection.isEmpty()) {
        processors
            .computeIfAbsent(selection, names -> createRowProcessor(columns, names))
            .validateAndCompute(row);
      }
    }
  }

  // the selection that stays stored counts, not a sent or defaulted value that is not written
  private void restoreUnwrittenSelections(Row row, Row stored, List<Column> writtenColumns) {
    Set<String> written = new HashSet<>();
    writtenColumns.forEach(column -> written.add(column.getName()));
    for (Column column : moduleColumns) {
      if (!written.contains(column.getName())) {
        row.set(column.getName(), stored.getValueMap().get(column.getName()));
      }
    }
  }

  private SqlRowProcessor createRowProcessor(List<Column> columns, Set<String> selection) {
    List<Column> moduleOwnColumns =
        modules.stream()
            .filter(module -> selection.contains(module.getName()))
            .flatMap(this::ownColumns)
            .toList();
    List<Column> visible = Stream.concat(columns.stream(), moduleOwnColumns.stream()).toList();
    return new SqlRowProcessor(table.getSchema().getDatabase(), visible, moduleOwnColumns);
  }

  private Stream<Column> ownColumns(SqlTable module) {
    Set<String> own = new HashSet<>(module.getMetadata().getNonInheritedColumnNames());
    return SqlTable.getInsertColumns(module, columnsProvided).stream()
        .filter(column -> own.contains(column.getName()));
  }

  /** Writes the rows of the selected modules and deletes those of the modules switched off. */
  void write() {
    Set<Integer> effective = lastIndexOfEachRow();
    for (SqlTable module : modules) {
      String name = module.getName();
      List<Integer> switchedOff =
          indexes(
              i ->
                  effective.contains(i)
                      && storedSelections.get(i).contains(name)
                      && !selections.get(i).contains(name));
      SqlTable.deleteBatch(module, switchedOff.stream().map(rows::get).toList());

      List<Integer> selected =
          indexes(i -> effective.contains(i) && selections.get(i).contains(name));
      if (type == UPDATE) {
        Map<Integer, Row> stored = storedModuleRows.getOrDefault(name, Map.of());
        update(module, selected.stream().filter(stored::containsKey).map(rows::get).toList());
        insert(
            module, selected.stream().filter(i -> !stored.containsKey(i)).map(rows::get).toList());
      } else {
        insert(module, selected.stream().map(rows::get).toList());
      }
    }
  }

  // an update batch can hold one row twice, and the last one wins, as in the table itself
  private Set<Integer> lastIndexOfEachRow() {
    if (type != UPDATE) {
      return new HashSet<>(indexes(i -> true));
    }
    List<Column> keys = table.getMetadata().getPrimaryKeyColumns();
    Map<List<Object>, Integer> last = new HashMap<>();
    for (int i = 0; i < rows.size(); i++) {
      last.put(SqlTable.getKeyValues(rows.get(i), keys), i);
    }
    return new HashSet<>(last.values());
  }

  // upsert: a module row that no selection names must not block the row from selecting the module
  private void insert(SqlTable module, List<Row> moduleRows) {
    if (!moduleRows.isEmpty()) {
      module.insertLocalBatch(
          moduleRows,
          type != INSERT,
          SqlTable.getLocalStoredColumns(
              module, SqlTable.getInsertColumns(module, columnsProvided)));
    }
  }

  private void update(SqlTable module, List<Row> moduleRows) {
    List<Column> columns =
        SqlTable.getLocalStoredColumns(module, SqlTable.getUpdateColumns(module, columnsProvided));
    if (!moduleRows.isEmpty() && !columns.isEmpty()) {
      module.updateLocalBatch(moduleRows, columns);
    }
  }

  private List<Integer> indexes(IntPredicate predicate) {
    return IntStream.range(0, rows.size()).filter(predicate).boxed().toList();
  }
}
