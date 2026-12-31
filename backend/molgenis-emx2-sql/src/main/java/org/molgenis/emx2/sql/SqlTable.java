package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.ColumnType.AUTO_ID;
import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.MutationType.*;
import static org.molgenis.emx2.sql.SqlTypeUtils.getTypedValue;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.jooq.*;
import org.jooq.Record;
import org.molgenis.emx2.*;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.sql.autoid.IdGeneratorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SqlTable implements Table {

  private static final Set<String> INSERT_METADATA_COLUMNS = Set.of(MG_INSERTEDBY, MG_INSERTEDON);

  private SqlDatabase db;
  private SqlTableMetadata metadata;
  private TableListener tableListener;
  private static Logger logger = LoggerFactory.getLogger(SqlTable.class);

  SqlTable(SqlDatabase db, SqlTableMetadata metadata, TableListener tableListener) {
    this.db = db;
    this.metadata = metadata;
    this.tableListener = tableListener;
  }

  @Override
  public org.molgenis.emx2.Schema getSchema() {
    return new SqlSchema(db, (SqlSchemaMetadata) metadata.getSchema());
  }

  @Override
  public SqlTableMetadata getMetadata() {
    return metadata;
  }

  @Override
  public int insert(Row... rows) {
    return insert(Arrays.asList(rows));
  }

  @Override
  public int insert(Iterable<Row> rows) {
    requireNotModule();
    rowOwnership().validateAndAssignOwnerWhenOmitted(rows);
    try {
      return executeTransaction(db, getSchema().getName(), getName(), rows, INSERT);
    } catch (Exception e) {
      throw new SqlMolgenisException("Update into table '" + getName() + "' failed.", e);
    }
  }

  @Override
  public int update(Row... rows) {
    return update(Arrays.asList(rows));
  }

  @Override
  public int update(Iterable<Row> rows) {
    requireNotModule();
    rowOwnership().validateOwners(rows); // an update keeps the owner the row already has
    try {
      return this.executeTransaction(db, getSchema().getName(), getName(), rows, UPDATE);
    } catch (Exception e) {
      throw new SqlMolgenisException("Update into table '" + getName() + "' failed.", e);
    }
  }

  @Override
  public int save(Row... rows) {
    return save(Arrays.asList(rows));
  }

  @Override
  public int save(Iterable<Row> rows) {
    requireNotModule();
    rowOwnership().validateAndAssignOwnerWhenOmitted(rows);
    try {
      return this.executeTransaction(db, getSchema().getName(), getName(), rows, SAVE);
    } catch (Exception e) {
      throw new SqlMolgenisException("Upsert into table '" + getName() + "' failed", e);
    }
  }

  private void requireNotModule() {
    if (metadata.getTableType() == TableType.MODULE) {
      throw new MolgenisException(
          "Table "
              + getName()
              + " is a module: write its data through table "
              + metadata.getRootTable().getTableName());
    }
  }

  private RowOwnership rowOwnership() {
    return new RowOwnership(getSchema(), metadata);
  }

  @Override
  public void truncate() {
    requireNotModule();
    db.tx(
        database -> {
          truncateTransaction((SqlDatabase) database, getSchema().getName(), getName());
        });
  }

  // use static to ensure we don't touch 'this' until transaction completed
  private static void truncateTransaction(
      SqlDatabase database, String schemaName, String tableName) {
    SqlTable t = database.getSchema(schemaName).getTable(tableName);
    if (t.getMetadata().getColumn(MG_TABLECLASS) != null) {
      TableMetadata rootTableMetadata = t.getMetadata().getRootTable();
      SqlTable rootTable =
          database
              .getSchema(rootTableMetadata.getSchemaName())
              .getTable(rootTableMetadata.getTableName());
      String mgTable = t.getMgTableClass(t.getMetadata());
      // cascading delete will take care of subclass deletes
      database
          .getJooqWithExtendedTimeout()
          .deleteFrom(rootTable.getJooqTable())
          .where(field(MG_TABLECLASS).equal(mgTable))
          .execute();
    }
    // else in normal table simply call delete
    else {
      // truncate would be faster, but then we need add code to remove and re-add foreign keys
      database.getJooqWithExtendedTimeout().deleteFrom(t.getJooqTable()).execute();
    }
    logger.info("{} truncated table {}", database.getActiveUsername(), tableName);
  }

  private static String getMgTableClass(TableMetadata table) {
    return table.getSchemaName() + "." + table.getTableName();
  }

  private static int executeTransaction(
      Database db,
      String schemaName,
      String tableName,
      Iterable<Row> rows,
      MutationType transactionType) {
    long start = System.currentTimeMillis();
    final AtomicInteger count = new AtomicInteger(0);
    final Map<String, List<Row>> subclassRows = new LinkedHashMap<>();
    final Map<String, Set<String>> columnsProvided = new LinkedHashMap<>();

    SqlSchema schema = (SqlSchema) db.getSchema(schemaName);
    SqlTable table = schema.getTable(tableName);
    String tableClass = getMgTableClass(table.getMetadata());

    // validate
    if (table.getMetadata().getPrimaryKeys().isEmpty()) {
      throw new MolgenisException(
          "Transaction failed: Table "
              + table.getName()
              + " cannot process row insert/update/delete requests because no primary key is defined");
    }

    db.tx(
        db2 -> {
          for (Row row : rows) {

            // set table class if not set, and see for first time
            if (row.notEmpty(MG_TABLECLASS)
                && !subclassRows.containsKey(row.getString(MG_TABLECLASS))) {

              // validate
              String rowTableName = row.getString(MG_TABLECLASS);
              if (!rowTableName.contains(".")) {
                if (schema.getTable(rowTableName) != null) {
                  row.setString(MG_TABLECLASS, schemaName + "." + rowTableName);
                } else {
                  throw new MolgenisException(
                      MG_TABLECLASS
                          + " value failed in row "
                          + count.get()
                          + ": found '"
                          + rowTableName
                          + "'");
                }
              } else {
                String rowSchemaName = rowTableName.split("\\.")[0];
                String rowTableName2 = rowTableName.split("\\.")[1];
                if (db.getSchema(rowSchemaName) == null
                    || db.getSchema(rowSchemaName).getTable(rowTableName2) == null) {
                  throw new MolgenisException(
                      "invalid value in column '"
                          + MG_TABLECLASS
                          + "' on row "
                          + count.get()
                          + ": found '"
                          + rowTableName
                          + "'");
                }
              }
            } else {
              row.set(MG_TABLECLASS, tableClass);
            }

            // create batches for each table class
            String subclassName = row.getString(MG_TABLECLASS);
            if (!subclassRows.containsKey(subclassName)) {
              subclassRows.put(subclassName, new ArrayList<>());
            }

            // check columns provided didn't change
            if (columnsProvided.get(subclassName) == null) {
              columnsProvided.put(subclassName, new LinkedHashSet<>(row.getColumnNames()));
            }

            // execute batch; or columns provided changes
            if (columnsProvidedAreDifferent(columnsProvided.get(subclassName), row)
                || subclassRows.get(subclassName).size() >= 100) {
              executeBatch(
                  (SqlSchema) db2.getSchema(subclassName.split("\\.")[0]),
                  transactionType,
                  count,
                  subclassRows,
                  subclassName,
                  columnsProvided.get(subclassName));
              // reset columns provided
              columnsProvided.get(subclassName).clear();
              columnsProvided.get(subclassName).addAll(row.getColumnNames());
            }

            // add to batch list, and execute if batch is large enough
            subclassRows.get(subclassName).add(row);
          }

          // execute any remaining batches
          for (Map.Entry<String, List<Row>> batch : subclassRows.entrySet()) {
            if (!batch.getValue().isEmpty()) {
              executeBatch(
                  (SqlSchema) db2.getSchema(batch.getKey().split("\\.")[0]),
                  transactionType,
                  count,
                  subclassRows,
                  batch.getKey(),
                  columnsProvided.get(batch.getKey()));
            }
          }
          // listeners
          if (table.getTableListener() != null) {
            table.getTableListener().preparePostSave(rows);
          }
        });

    log(
        db.getActiveUsername().value(),
        table.getJooqTable().getName(),
        start,
        count,
        transactionType.name().toLowerCase() + "d (incl subclass if applicable)");
    return count.get();
  }

  private static boolean columnsProvidedAreDifferent(Set<String> columnsProvided, Row row) {
    return !columnsProvided.isEmpty() && !columnsProvided.equals(row.getColumnNames());
  }

  private static void executeBatch(
      SqlSchema schema,
      MutationType transactionType,
      AtomicInteger count,
      Map<String, List<Row>> subclassRows,
      String subclassName,
      Set<String> columnsProvided) {

    // execute
    SqlTable table = schema.getTable(subclassName.split("\\.")[1]);
    table.requireNotModule();
    if (UPDATE.equals(transactionType)) {
      List<Column> updateColumns = getUpdateColumns(table, columnsProvided);
      SqlRowProcessor rowProcessor =
          new SqlRowProcessor(schema.getDatabase(), table.getMetadata().getColumns());
      List<Row> rows = subclassRows.get(subclassName);
      List<Column> primaryKeyColumns =
          Collections.unmodifiableList(table.getMetadata().getPrimaryKeyColumns());
      // check that columnsProvided contains all primary key columns
      validateIsRowKeyProvided(primaryKeyColumns, columnsProvided);
      boolean skipBinaryData = containsBinaryField(updateColumns);
      // Retrieve the current values for the rows to update
      List<Row> rowsToUpdate = table.getRowsByRowKey(rows, skipBinaryData);
      // Pair the rows to update with the corresponding rows from the database
      List<UpdatePair> updatePairs = pair(rows, rowsToUpdate, primaryKeyColumns);
      // Update the rows from the db with the update values
      List<Row> updatePreview = merge(updatePairs, primaryKeyColumns);
      List<Row> storedRows = updatePairs.stream().map(UpdatePair::existing).toList();
      ModuleBatch modules =
          new ModuleBatch(table, transactionType, columnsProvided, updatePreview, storedRows);
      // Validate
      rowProcessor.validateAndCompute(updatePreview);
      modules.validate(table.getMetadata().getColumns(), updateColumns);

      count.set(count.get() + table.updateBatch(updatePreview, updateColumns));
      modules.write();

    } else if (SAVE.equals(transactionType) || INSERT.equals(transactionType)) {
      List<Column> insertColumns = getInsertColumns(table, columnsProvided);
      List<Row> rows = subclassRows.get(subclassName);
      if (SAVE.equals(transactionType)) {
        copyKeptFiles(table, rows);
      }
      ModuleBatch modules =
          new ModuleBatch(
              table,
              transactionType,
              columnsProvided,
              rows,
              table.getStoredRootRows(rows, transactionType));
      SqlRowProcessor rowProcessor = new SqlRowProcessor(schema.getDatabase(), insertColumns);
      rowProcessor.validateAndCompute(rows);
      modules.validate(insertColumns, getColumnsToOverwriteOnConflict(insertColumns));
      count.set(
          count.get()
              + table.insertBatch(rows, SAVE.equals(transactionType), insertColumns).size());
      modules.write();
    } else {
      throw new MolgenisException(
          "Internal error in executeBatch: transaction type "
              + transactionType
              + " not allowed here");
    }
    // clear the list
    subclassRows.get(subclassName).clear();
  }

  private static void copyKeptFiles(SqlTable table, List<Row> rows) {
    List<Row> flagged = rows.stream().filter(row -> !row.getKeptFiles().isEmpty()).toList();
    if (flagged.isEmpty()) {
      return;
    }

    List<Column> primaryKeyColumns = table.getMetadata().getPrimaryKeyColumns();
    for (UpdatePair pair :
        pair(flagged, table.getRowsByRowKey(flagged, false), primaryKeyColumns)) {
      if (pair.existing() == null) {
        continue;
      }

      copyFiles(pair.row().getKeptFiles(), pair.existing(), pair.row());
    }
  }

  static void copyFiles(Set<String> files, Row from, Row to) {
    for (String file : files) {
      for (String suffix : FILE_COLUMN_SUFFIXES) {
        to.set(file + suffix, from.getValueMap().get(file + suffix));
      }
    }
  }

  /** For each row the stored row of the root table, or null when there is none to read. */
  private List<Row> getStoredRootRows(List<Row> rows, MutationType type) {
    if (!SAVE.equals(type) || getMetadata().getModuleColumns().isEmpty()) {
      return Collections.nCopies(rows.size(), null);
    }
    List<Row> stored = getInheritanceChain().getFirst().getLocalRowsByRowKey(rows, true);
    return pair(rows, stored, getMetadata().getPrimaryKeyColumns()).stream()
        .map(UpdatePair::existing)
        .toList();
  }

  static boolean containsBinaryField(List<Column> updateColumns) {
    return updateColumns.stream()
        // references are never binary, and getJooqField throws for refback or composite keys
        .filter(c -> !c.isReference())
        .anyMatch(c -> c.getJooqField().getDataType().isBinary());
  }

  /**
   * Merges each pair into one row: values provided in the request override the values currently in
   * the database, except for the key columns that identify the row. Columns the request doesn't
   * mention keep their current value.
   */
  static List<Row> merge(List<UpdatePair> updatePairs, List<Column> primaryKeyColumns) {
    Set<String> keyColumnNames = getKeyColumnNames(primaryKeyColumns);
    List<Row> result = new ArrayList<>();
    for (UpdatePair updatePair : updatePairs) {
      result.add(
          updatePair.existing() == null
              ? updatePair.row()
              : updatePair.existing().overrideWith(updatePair.row(), keyColumnNames));
    }
    return result;
  }

  private static Set<String> getKeyColumnNames(List<Column> keyColumns) {
    Set<String> names = new LinkedHashSet<>();
    for (Column key : keyColumns) {
      if (key.isReference()) {
        key.getReferences().forEach(ref -> names.add(ref.getColumnName()));
      } else {
        names.add(key.getName());
      }
    }
    return names;
  }

  /** a row as provided in the request, together with its current state in the database (if any) */
  record UpdatePair(Row row, Row existing) {}

  /**
   * Pairs each row with the row that currently exists in the database, matched on the values of the
   * given key columns.
   */
  static List<UpdatePair> pair(
      List<Row> rows, List<Row> rowsToUpdate, List<Column> primaryKeyColumns) {
    if (primaryKeyColumns.isEmpty()) {
      throw new MolgenisException("Cannot pair rows: no key columns provided");
    }
    Map<List<Object>, Row> existingByKey = new LinkedHashMap<>();
    for (Row existing : rowsToUpdate) {
      existingByKey.put(getKeyValues(existing, primaryKeyColumns), existing);
    }
    List<UpdatePair> result = new ArrayList<>();
    for (Row row : rows) {
      result.add(new UpdatePair(row, existingByKey.get(getKeyValues(row, primaryKeyColumns))));
    }
    return result;
  }

  /**
   * Key of a row as a list of typed values, decomposing references into their underlying columns so
   * rows coming from the database compare equal to rows coming from the request.
   */
  static List<Object> getKeyValues(Row row, List<Column> keyColumns) {
    List<Object> keyValues = new ArrayList<>();
    for (Column key : keyColumns) {
      if (key.isReference()) {
        for (Reference ref : key.getReferences()) {
          keyValues.add(normalizeKeyValue(row.get(ref.getColumnName(), ref.getPrimitiveType())));
        }
      } else {
        keyValues.add(normalizeKeyValue(row.get(key.getName(), key.getPrimitiveColumnType())));
      }
    }
    return keyValues;
  }

  /** arrays don't implement equals/hashCode by value, so use list equality instead */
  private static Object normalizeKeyValue(Object value) {
    if (value instanceof Object[] array) {
      return Arrays.asList(array);
    }
    return value;
  }

  private static void validateIsRowKeyProvided(
      List<Column> primaryKeyColumns, Set<String> columnsProvided) {
    List<String> keyColumnNames = new ArrayList<>();
    for (Column key : primaryKeyColumns) {
      if (key.isReference()) {
        for (Reference ref : key.getReferences()) {
          keyColumnNames.add(ref.getColumnName());
        }
      } else {
        keyColumnNames.add(key.getName());
      }
    }
    if (!columnsProvided.containsAll(keyColumnNames)) {
      throw new MolgenisException(
          "Update failed: not all primary key columns are provided in the request");
    }
  }

  static List<Column> getInsertColumns(SqlTable table, Set<String> columnsProvided) {
    return table.getMetadata().getColumnsWithoutHeadings().stream()
        .filter(
            c ->
                !c.isRefback()
                    || (c.isReference()
                        && c.getReferences().stream()
                            .anyMatch(r -> columnsProvided.contains(r.getColumnName()))))
        .toList();
  }

  static List<Column> getUpdateColumns(SqlTable table, Set<String> columnsProvided) {
    return getInsertColumns(table, columnsProvided).stream()
        .filter(c -> !c.isReadonly() && !c.isPrimaryKey())
        .filter(
            c ->
                AUTO_ID.equals(c.getColumnType())
                    || c.getComputed() != null
                    || (c.isReference()
                        ? c.getReferences().stream()
                            .anyMatch(r -> columnsProvided.contains(r.getColumnName()))
                        : columnsProvided.contains(c.getName())))
        .toList();
  }

  private TableListener getTableListener() {
    return this.tableListener;
  }

  /** All ancestors root first, then this table; a diamond contains the shared root only once. */
  private List<SqlTable> getInheritanceChain() {
    List<SqlTable> result = new ArrayList<>();
    for (TableMetadata ancestor : getMetadata().getAncestorsRootFirst()) {
      result.add(
          (SqlTable) db.getSchema(ancestor.getSchemaName()).getTable(ancestor.getTableName()));
    }
    result.add(this);
    return result;
  }

  private boolean isRoot() {
    return getMetadata().getInheritNames().isEmpty();
  }

  private List<Record> insertBatch(
      List<Row> rows, boolean updateOnConflict, List<Column> updateColumns) {
    List<Record> records = Collections.emptyList();
    for (SqlTable current : getInheritanceChain()) {
      List<Column> columns = getLocalStoredColumns(current, updateColumns);
      if (columns.isEmpty()) {
        continue;
      }
      records = current.insertLocalBatch(rows, updateOnConflict, columns);

      List<Column> autoIdColumns =
          current.getMetadata().getPrimaryKeyColumns().stream()
              .filter(c -> AUTO_ID.equals(c.getColumnType()))
              .toList();
      for (int i = 0; i < records.size(); i++) {
        copyRecordValuesIntoRows(rows.get(i), records.get(i), autoIdColumns);
      }
    }
    return records;
  }

  List<Record> insertLocalBatch(List<Row> rows, boolean updateOnConflict, List<Column> columns) {
    MgDefaults mgDefaults = isRoot() ? MgDefaults.of(this) : null;

    InsertValuesStepN<Record> step = createInsertStep(columns);
    addRowsToInsertStep(step, rows, columns, mgDefaults);
    if (updateOnConflict) {
      addUpdateOnConflictClause(step, rows, columns, mgDefaults);
    }

    return step.returningResult(getMetadata().getPrimaryKeyFields()).fetch();
  }

  private InsertValuesStepN<Record> createInsertStep(List<Column> columns) {
    List<Field> insertFields = columns.stream().map(Column::getJooqField).toList();
    return getJooq().insertInto(getJooqTable(), insertFields.toArray(new Field[0]));
  }

  @SuppressWarnings("PMD.UnusedReturnValue") // jOOQ step is changed in place
  private void addRowsToInsertStep(
      InsertValuesStepN<Record> step, List<Row> rows, List<Column> columns, MgDefaults mgDefaults) {
    for (Row row : rows) {
      Map<String, Object> values = getSelectedRowValues(columns, row);
      if (mgDefaults != null) {
        mgDefaults.applyToInsert(values);
      }
      step.values(values.values());
    }
  }

  @SuppressWarnings("PMD.UnusedReturnValue") // jOOQ step is changed in place
  private void addUpdateOnConflictClause(
      InsertValuesStepN<Record> step, List<Row> rows, List<Column> columns, MgDefaults mgDefaults) {
    InsertOnDuplicateSetStep<Record> onConflict =
        step.onConflict(getMetadata().getPrimaryKeyFields().toArray(new Field[0])).doUpdate();

    for (Column column : getColumnsToOverwriteOnConflict(columns)) {
      onConflict.set(column.getJooqField(), (Object) getExcludedField(column));
    }
    if (mgDefaults != null) {
      setMgValuesOnConflict(onConflict, rows, columns, mgDefaults);
    }
  }

  @SuppressWarnings("PMD.UnusedReturnValue") // jOOQ step is changed in place
  private static void setMgValuesOnConflict(
      InsertOnDuplicateSetStep<Record> onConflict,
      List<Row> rows,
      List<Column> columns,
      MgDefaults mgDefaults) {
    List<String> insertedColumnNames = columns.stream().map(Column::getName).toList();

    for (String insertMetadataColumn : INSERT_METADATA_COLUMNS) {
      if (mgDefaults.mayOverride()
          && insertedColumnNames.contains(insertMetadataColumn)
          && allRowsProvide(rows, insertMetadataColumn)) {
        onConflict.set(
            field(name(insertMetadataColumn)), (Object) getExcludedField(insertMetadataColumn));
      }
    }
    onConflict.set(
        field(name(MG_UPDATEDBY)),
        insertedColumnNames.contains(MG_UPDATEDBY)
            ? getExcludedField(MG_UPDATEDBY)
            : mgDefaults.user().value());
    onConflict.set(
        field(name(MG_UPDATEDON)),
        insertedColumnNames.contains(MG_UPDATEDON)
            ? getExcludedField(MG_UPDATEDON)
            : mgDefaults.now());
  }

  private record MgDefaults(Username user, LocalDateTime now, boolean mayOverride) {
    static MgDefaults of(SqlTable table) {
      return new MgDefaults(getActiveUser(table), LocalDateTime.now(), mayOverrideMgValues(table));
    }

    void applyToInsert(Map<String, Object> values) {
      putMgValue(values, MG_INSERTEDBY, mayOverride, user.value());
      putMgValue(values, MG_INSERTEDON, mayOverride, now);
      putMgValue(values, MG_UPDATEDBY, mayOverride, user.value());
      putMgValue(values, MG_UPDATEDON, mayOverride, now);
    }
  }

  private static List<Column> getColumnsToOverwriteOnConflict(List<Column> columns) {
    return columns.stream()
        .filter(c -> MG_TABLECLASS.equals(c.getName()) || !Boolean.TRUE.equals(c.isReadonly()))
        .filter(c -> !INSERT_METADATA_COLUMNS.contains(c.getName()))
        .toList();
  }

  private static Field<Object> getExcludedField(Column column) {
    return getExcludedField(column.getName());
  }

  private static Field<Object> getExcludedField(String columnName) {
    return field(unquotedName("excluded.\"" + columnName + "\""));
  }

  private static void copyRecordValuesIntoRows(Row row, Record from, List<Column> toCopy) {
    for (Column column : toCopy) {
      row.set(column.getName(), from.getValue(column.getName()));
    }
  }

  private static Username getActiveUser(SqlTable table) {
    return table.getSchema().getDatabase().getActiveUsername();
  }

  private int updateBatch(List<Row> rows, List<Column> updateColumns) {
    int count = 0;
    // a change of module data alone still counts as an update of the root row
    boolean hasModules = !getMetadata().getModuleColumns().isEmpty();
    for (SqlTable current : getInheritanceChain()) {
      List<Column> columns = getLocalStoredColumns(current, updateColumns);
      if (!columns.isEmpty() || hasModules && current.isRoot()) {
        count = current.updateLocalBatch(rows, columns);
      }
    }
    return count;
  }

  int updateLocalBatch(List<Row> rows, List<Column> columns) {
    List<Column> pkeyFields = getMetadata().getPrimaryKeyColumns();

    // create batch of updates
    List<UpdateConditionStep> list = new ArrayList();
    LocalDateTime now = LocalDateTime.now();
    Username activeUser = getActiveUser(this);
    boolean mayOverrideMgValues = mayOverrideMgValues(this);
    for (Row row : rows) {
      Map<String, Object> values = getSelectedRowValues(columns, row);
      if (isRoot()) {
        putMgValue(values, MG_UPDATEDBY, mayOverrideMgValues, activeUser.value());
        putMgValue(values, MG_UPDATEDON, mayOverrideMgValues, now);
        if (mayOverrideMgValues) {
          // insert metadata is only updated when supplied, never cleared
          INSERT_METADATA_COLUMNS.forEach(column -> values.remove(column, null));
        } else {
          INSERT_METADATA_COLUMNS.forEach(values::remove);
        }
      }

      list.add(
          getJooq().update(getJooqTable()).set(values).where(getUpdateCondition(row, pkeyFields)));
    }

    return Arrays.stream(getJooq().batch(list).execute()).reduce(Integer::sum).getAsInt();
  }

  private static boolean allRowsProvide(List<Row> rows, String columnName) {
    return rows.stream().allMatch(row -> row.notEmpty(columnName));
  }

  private static boolean mayOverrideMgValues(SqlTable table) {
    return PermissionEvaluator.canManage(table.getSchema());
  }

  private static void putMgValue(
      Map<String, Object> values, String key, boolean mayOverrideMgValues, Object defaultValue) {
    if (!mayOverrideMgValues || values.get(key) == null) {
      values.put(key, defaultValue);
    }
  }

  static List<Column> getLocalStoredColumns(SqlTable table, List<Column> updateColumns) {
    List<String> updateColumnNames = updateColumns.stream().map(Column::getName).toList();
    List<Column> storedColumns =
        table.getMetadata().getStoredColumns().stream()
            .filter(c -> updateColumnNames.contains(c.getName()))
            .toList();
    return table.getMetadata().getExpandedColumns(storedColumns);
  }

  private Map<String, Object> getSelectedRowValues(List<Column> selection, Row row) {
    Map<String, Object> selectedValues = new LinkedHashMap<>();
    for (Column column : selection) {
      if (AUTO_ID.equals(column.getColumnType())
          && !metadata.getColumn(column.getName()).isReference()
          && row.isNull(column.getName(), column.getPrimitiveColumnType())) {
        selectedValues.put(column.getName(), new IdGeneratorService().generateIdForColumn(column));
      } else {
        selectedValues.put(column.getName(), getTypedValue(column, row));
      }
    }

    return selectedValues;
  }

  private Condition getUpdateCondition(Row row, List<Column> pkeyFields) {
    List<Condition> result = new ArrayList<>();
    for (Column key : pkeyFields) {
      if (key.isReference()) {
        for (Reference ref : key.getReferences()) {
          result.add(ref.getJooqField().eq(row.get(ref.getColumnName(), ref.getPrimitiveType())));
        }
      } else {
        result.add(key.getJooqField().eq(row.get(key)));
      }
    }
    return and(result);
  }

  @Override
  public int delete(Iterable<Row> rows, boolean strict) {
    requireNotModule();
    long start = System.currentTimeMillis();

    AtomicInteger nrDeleted = new AtomicInteger(0);
    try {
      db.tx(
          db2 -> {
            int batchSize = 1000;
            int currentBatchSize = 0;
            int nrRowsToDelete = 0;

            SqlTable table = (SqlTable) db2.getSchema(getSchema().getName()).getTable(getName());
            List<Row> batch = new ArrayList<>();

            for (Row row : rows) {
              nrRowsToDelete++;
              batch.add(row);
              currentBatchSize++;
              if (currentBatchSize % batchSize == 0) {
                nrDeleted.addAndGet(deleteBatch(table, batch));
                batch.clear();
                currentBatchSize = 0;
              }
            }

            // delete remaining elements
            nrDeleted.addAndGet(deleteBatch(table, batch));

            // finally delete in superclass
            if (!table.isRoot()) {
              table.getInheritedTable().delete(rows);
            }

            // Validate that we deleted exactly the number of rows we intended to delete
            if (nrDeleted.get() != nrRowsToDelete && strict) {
              throw new MolgenisException(
                  "Delete failed: attempted to delete "
                      + nrRowsToDelete
                      + " rows but only deleted "
                      + nrDeleted.get()
                      + " row"
                      + (nrDeleted.get() == 1 ? "" : "s")
                      + ". Some specified rows do not exist in table "
                      + getName()
                      + ". Transaction rolled back.");
            }

            // notify handlers
            if (table.getTableListener() != null) {
              table.getTableListener().preparePostDelete(rows);
            }
          });
    } catch (Exception e) {
      throw new SqlMolgenisException("Delete into table " + getName() + " failed", e);
    }

    log(db.getActiveUsername().value(), getName(), start, nrDeleted, "deleted");
    return nrDeleted.get();
  }

  @Override
  public Query select(SelectColumn... columns) {
    return query().select(columns);
  }

  @Override
  public Query agg(SelectColumn columns) {
    return agg().select(columns);
  }

  @Override
  public Query groupBy(SelectColumn columns) {
    return groupBy().select(columns);
  }

  @Override
  public Query where(Filter... filters) {
    return query().where(filters);
  }

  // @Override
  @Override
  public Query search(String terms) {
    return query().search(terms);
  }

  static int deleteBatch(SqlTable table, Collection<Row> rows) {
    if (!rows.isEmpty()) {
      List<String> keyNames =
          table.getMetadata().getPrimaryKeyFields().stream()
              .map(Field::getName)
              .collect(Collectors.toList());

      // in case no primary key is defined, use all columns
      if (keyNames == null) {
        throw new MolgenisException(
            "Delete on table " + table.getName() + " failed: no primary key set");
      }
      Condition whereCondition = table.getByRowKey(rows);
      return table.getJooq().deleteFrom(table.getJooqTable()).where(whereCondition).execute();
    }

    return 0;
  }

  private DSLContext getJooq() {
    return ((SqlDatabase) getSchema().getDatabase()).getJooq();
  }

  /**
   * The current state of rows as identified by their primary key values, including the columns
   * inherited from any superclass.
   */
  private List<Row> getRowsByRowKey(Collection<Row> keyColumns, boolean skipBinaryData) {
    List<Row> localRows = getLocalRowsByRowKey(keyColumns, skipBinaryData);
    if (isRoot() || localRows.isEmpty()) {
      return localRows;
    }
    List<Column> primaryKeyColumns = getMetadata().getPrimaryKeyColumns();
    List<Row> result = localRows;
    for (SqlTable current : getInheritanceChain().reversed()) {
      if (current != this) {
        List<Row> inheritedRows = current.getLocalRowsByRowKey(localRows, skipBinaryData);
        // local values win over the inherited ones, the key columns are identical in both
        result = merge(pair(result, inheritedRows, primaryKeyColumns), primaryKeyColumns);
      }
    }
    return result;
  }

  /**
   * The current state of rows as identified by their primary key values, not including the columns
   * inherited from any superclass.
   */
  List<Row> getLocalRowsByRowKey(Collection<Row> keyColumns, boolean skipBinaryData) {
    Condition whereCondition = getByRowKey(keyColumns);
    // select typed fields instead of 'selectFrom(table)': the jooq table is untyped, so values
    // would come back as raw jdbc objects (e.g. a PGInterval that Period.parse cannot read)
    List<Field<?>> fields =
        getMetadata().getMutationColumns().stream().<Field<?>>map(Column::getJooqField).toList();
    // skip binary data if requested
    if (skipBinaryData) {
      fields =
          fields.stream().filter(f -> !f.getDataType().isBinary()).collect(Collectors.toList());
    }
    return getJooq()
        .select(fields)
        .from(getJooqTable())
        .where(whereCondition)
        .fetch()
        .map(r -> new Row(r.intoMap()));
  }

  private Condition getByRowKey(Collection<Row> rows) {
    List<Condition> conditions = new ArrayList<>();
    for (Row r : rows) {
      List<Condition> rowCondition = new ArrayList<>();
      if (getMetadata().getPrimaryKeys().isEmpty()) {
        // when no key, use all columns as id
        for (Column keyPart : getMetadata().getStoredColumns()) {
          rowCondition.add(getColumnCondition(r, keyPart));
        }
      } else {
        for (Column keyPart : getMetadata().getPrimaryKeyColumns()) {
          rowCondition.add(getColumnCondition(r, keyPart));
        }
      }
      conditions.add(and(rowCondition));
    }
    return or(conditions);
  }

  private Condition getColumnCondition(Row r, Column key) {
    List<Condition> columnCondition = new ArrayList<>();
    if (key.isRef() || key.isRefArray()) {
      for (Reference ref : key.getReferences()) {
        if (!ref.isOverlapping()) {
          columnCondition.add(
              ref.getJooqField()
                  .eq(
                      cast(
                          r.get(ref.getColumnName(), ref.getPrimitiveType()), ref.getJooqField())));
        }
      }
    } else if (!key.isRefback()) { // refbacks are skipped
      columnCondition.add(
          key.getJooqField()
              .eq(cast(r.get(key.getName(), key.getColumnType()), key.getJooqField())));
    }
    return and(columnCondition);
  }

  @Override
  public Query query() {
    return new SqlQuery((SqlSchemaMetadata) this.getMetadata().getSchema(), this.getName());
  }

  @Override
  public Query agg() {
    return new SqlQuery(
        (SqlSchemaMetadata) this.getMetadata().getSchema(), this.getName() + "_agg");
  }

  @Override
  public Query groupBy() {
    return new SqlQuery(
        (SqlSchemaMetadata) this.getMetadata().getSchema(), this.getName() + "_groupBy");
  }

  @Override
  public List<Row> retrieveRows(Query.Option... options) {
    return this.query().retrieveRows(options);
  }

  @Override
  public String getName() {
    return getMetadata().getTableName();
  }

  @Override
  public String getIdentifier() {
    return getMetadata().getIdentifier();
  }

  protected org.jooq.Table<Record> getJooqTable() {
    return table(name(metadata.getSchema().getName(), metadata.getTableName()));
  }

  @Override
  public SqlTable getInheritedTable() {
    if (getMetadata().getImportSchema() != null) {
      return (SqlTable)
          getSchema()
              .getDatabase()
              .getSchema(getMetadata().getImportSchema())
              .getTable(getMetadata().getInheritName());
    } else {
      return (SqlTable) getSchema().getTable(getMetadata().getInheritName());
    }
  }

  private static void log(
      String user, String table, long start, AtomicInteger count, String message) {
    if (user == null) {
      user = "molgenis";
    }
    if (logger.isInfoEnabled()) {
      logger.info(
          "{} {} {} rows into table {} in {}ms",
          user,
          message,
          count.get(),
          table,
          System.currentTimeMillis() - start);
    }
  }
}
