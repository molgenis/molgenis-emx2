package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.sql.MetadataUtils.TABLE_NAME;
import static org.molgenis.emx2.sql.MetadataUtils.TABLE_SCHEMA;
import static org.molgenis.emx2.sql.MetadataUtils.deleteColumn;
import static org.molgenis.emx2.sql.MetadataUtils.saveColumnMetadata;
import static org.molgenis.emx2.sql.SqlColumnExecutor.*;
import static org.molgenis.emx2.sql.SqlColumnRefExecutor.renameRefConstraint;
import static org.molgenis.emx2.sql.SqlSchemaMetadata.validateTableIdentifierIsUnique;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.molgenis.emx2.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class SqlTableMetadata extends TableMetadata {
  private static Logger logger = LoggerFactory.getLogger(SqlTableMetadata.class);

  SqlTableMetadata(SqlSchemaMetadata schema, TableMetadata metadata) {
    super(schema, metadata);
  }

  @Override
  public TableMetadata add(Column... column) {
    getDatabase().tx(db -> sync(addTransaction(db, getSchemaName(), getTableName(), column)));
    return this;
  }

  // static to ensure we don't touch 'this' until complete
  private static SqlTableMetadata addTransaction(
      Database db, String schemaName, String tableName, Column[] column) {
    SqlTableMetadata tm =
        (SqlTableMetadata) db.getSchemaMetadata(schemaName).getTableMetadata(tableName);

    // first per-column actions, then multi-column action such as composite keys/refs
    int position = MetadataUtils.getMaxPosition(tm.getJooq(), schemaName) + 1;
    for (Column c : column) {
      validateColumnIdentifierIsUnique(tm, c);
      long start = System.currentTimeMillis();
      if (tm.getLocalColumn(c.getName()) != null) {
        tm.alterColumn(c);
      } else {
        Column newColumn = new Column(tm, c);
        if (tm.getInheritName() != null
            && tm.getInheritedTable().getColumn(c.getName()) != null
            // this column is replicated in all subclass tables
            && !MG_TABLECLASS.equals(c.getName())) {
          throw new MolgenisException(
              "Cannot add column "
                  + tm.getTableName()
                  + "."
                  + c.getName()
                  + ": column exists in inherited class "
                  + tm.getInheritName());
        }
        checkNoColumnWithSameNameExistsInSubclass(c.getName(), tm, tm.getJooq());

        validateDisplay(newColumn);
        if (!newColumn.isHeading()) {
          validateColumn(newColumn);
          if (newColumn.getPosition() == null) {
            // positions are asumed to number up in a schema
            newColumn.setPosition(position);
            position++;
          }
          executeCreateColumn(tm.getJooq(), newColumn);
          tm.columns.put(c.getName(), newColumn);
          if (newColumn.getKey() > 0) {
            createOrReplaceKey(
                tm.getJooq(),
                newColumn.getTable(),
                newColumn.getKey(),
                newColumn.getTable().getKeyFields(newColumn.getKey()));
          }
          executeCreateRefConstraints(tm.getJooq(), newColumn);
        } else {
          saveColumnMetadata(tm.getJooq(), newColumn);
          tm.columns.put(c.getName(), newColumn);
        }
        log(tm, start, "added column '" + newColumn.getName() + "' to table " + tm.getTableName());
      }
    }
    return tm;
  }

  private static void validateColumnIdentifierIsUnique(
      SqlTableMetadata existingTableMetadata, Column column) {
    if (existingTableMetadata.getColumn(column.getName()) != null) {
      return;
    }
    validateColumnIdentifierIsFree(existingTableMetadata.getColumns(), column);
  }

  static void validateColumnIdentifiersAreUnique(TableMetadata table) {
    List<Column> seen = new ArrayList<>();
    for (Column column : table.getColumns()) {
      validateColumnIdentifierIsFree(seen, column);
      seen.add(column);
    }
  }

  private static void validateColumnIdentifierIsFree(List<Column> existing, Column column) {
    for (Column existingColumn : existing) {
      if (!MG_TABLECLASS.equals(column.getName())
          && !column.getName().equals(existingColumn.getName())
          && existingColumn.getIdentifier().equalsIgnoreCase(column.getIdentifier())) {
        throw new MolgenisException(
            String.format(
                "Cannot create/alter column: identifiers of '%s' ('%s') and '%s' ('%s') are the same or differ only in case",
                column.getName(),
                column.getIdentifier(),
                existingColumn.getName(),
                existingColumn.getIdentifier()));
      }
    }
  }

  @Override
  public TableMetadata alterName(String newName) {
    long start = System.currentTimeMillis();
    String oldName = getTableName();
    if (!getTableName().equals(newName)) {
      List<MetadataUtils.TableRef> children =
          MetadataUtils.getInheritingChildren(getJooq(), getSchemaName(), getTableName());
      if (!children.isEmpty()) {
        throw new MolgenisException(
            "Cannot rename table '"
                + qualifiedTableName()
                + "': table '"
                + children.get(0).qualifiedName()
                + "' inherits from it. Renaming a table with inheriting children is not supported yet.");
      }
      getDatabase()
          .tx(db -> sync(alterNameTransaction(db, getSchemaName(), getTableName(), newName)));
      ((SqlSchemaMetadata) getSchema()).reload();
      getDatabase().getListener().schemaChanged(getSchemaName());
      log(start, "altered table from '" + oldName + "' to  " + getTableName());
    }
    return this;
  }

  // ensure the transaction has no side effects on 'this' until completed
  private static SqlTableMetadata alterNameTransaction(
      Database db, String schemaName, String tableName, String newName) {
    SqlSchemaMetadata sm = (SqlSchemaMetadata) db.getSchemaMetadata(schemaName);
    SqlTableMetadata tm = sm.getTableMetadata(tableName);

    validateTableIdentifierIsUnique(sm, new TableMetadata(newName));

    // drop triggers for this table
    for (Column column : tm.getStoredColumns()) {
      executeRemoveRefConstraints(tm.getJooq(), column);
    }

    // get references pointing to 'me'
    List<Column> refColumns =
        MetadataUtils.getReferencesToTable(tm.getJooq(), schemaName, tableName);
    List<Column> incomingRefs =
        refColumns.stream()
            .filter(
                ref ->
                    (ref.isRef() || ref.isRefArray())
                        && !(ref.getSchemaName().equals(schemaName)
                            && ref.getTableName().equals(tableName)))
            .toList();
    List<Column> incomingRefArrays = incomingRefs.stream().filter(Column::isRefArray).toList();
    incomingRefArrays.forEach(ref -> executeRemoveRefConstraints(tm.getJooq(), ref));

    // get refbacks pointing to 'me'
    List<Column> refbackColumns =
        tm.getColumns().stream()
            .filter(c -> c.getReferenceRefback() != null)
            .map(Column::getReferenceRefback)
            .toList();

    // rename table and triggers
    incomingRefs.stream()
        .filter(Column::isRef)
        .forEach(ref -> renameRefConstraint(tm.getJooq(), currentColumn(db, ref), newName));
    SqlTableMetadataExecutor.executeAlterName(tm.getJooq(), tm, newName);

    // update metadata
    MetadataUtils.alterTableName(tm.getJooq(), tm, newName);
    tm.tableName = newName;

    // rename refs.refTable
    refColumns.forEach(
        ref -> {
          ref.setRefTable(newName);
          saveColumnMetadata(tm.getJooq(), ref);
          db.getListener().schemaChanged(ref.getSchemaName());
        });

    // rename refbacks.refTable
    refbackColumns.forEach(
        refBack -> {
          refBack.setRefTable(newName);
          saveColumnMetadata(tm.getJooq(), refBack);
          db.getListener().schemaChanged(refBack.getSchemaName());
        });

    // recreate triggers for this table
    for (Column column : tm.getStoredColumns()) {
      executeCreateRefConstraints(tm.getJooq(), column);
    }

    if (!incomingRefs.isEmpty()) {
      Stream.concat(Stream.of(schemaName), incomingRefs.stream().map(Column::getSchemaName))
          .distinct()
          .forEach(name -> ((SqlSchemaMetadata) db.getSchemaMetadata(name)).reload());
      createIncomingRefConstraints(db, incomingRefArrays);
    }

    return tm;
  }

  /**
   * Ref_array triggers hold the referenced table and key names as text, so renames rebuild them.
   */
  private static void createIncomingRefConstraints(Database db, List<Column> refs) {
    DSLContext jooq = ((SqlDatabase) db).getJooq();
    for (Column ref : refs) {
      executeCreateRefConstraints(jooq, currentColumn(db, ref));
    }
  }

  private static Column currentColumn(Database db, Column ref) {
    return db.getSchemaMetadata(ref.getSchemaName())
        .getTableMetadata(ref.getTableName())
        .getLocalColumn(ref.getName());
  }

  private static List<Column> incomingRefsWhenPrimaryKeyRenamed(
      SqlTableMetadata tm, Column oldColumn, Column newColumn) {
    boolean renamesSinglePrimaryKey =
        oldColumn.isPrimaryKey()
            && !oldColumn.getName().equals(newColumn.getName())
            && tm.getPrimaryKeyColumns().size() == 1
            && !oldColumn.isReference();
    if (!renamesSinglePrimaryKey) {
      return List.of();
    }
    List<Column> refs =
        new ArrayList<>(
            MetadataUtils.getReferencesToTable(
                tm.getJooq(), tm.getSchemaName(), tm.getTableName()));
    for (Record subclass : getInheritingTables(tm.getJooq(), tm)) {
      refs.addAll(
          MetadataUtils.getReferencesToTable(
              tm.getJooq(),
              subclass.get(TABLE_SCHEMA, String.class),
              subclass.get(TABLE_NAME, String.class)));
    }
    return refs.stream().filter(Column::isRefArray).toList();
  }

  @Override
  public TableMetadata alterColumn(String columnName, Column column) {
    // ignore mg_ columns
    if (column.isSystemColumn()) {
      return this;
    }

    Column oldColumn = getColumn(columnName);

    validateColumnIdentifierIsUnique(this, column);

    if (oldColumn == null) {
      throw new MolgenisException(
          "Alter column failed: Column  '"
              + getTableName()
              + "."
              + column.getName()
              + "' does not exist");
    }
    if (getInheritName() != null && getInheritedTable().getColumn(columnName) != null) {
      throw new MolgenisException(
          "Alter column "
              + getTableName()
              + "."
              + columnName
              + " failed: column is part of inherited table "
              + getInheritName());
    }
    if (getInheritName() != null && getInheritedTable().getColumn(column.getName()) != null) {
      throw new MolgenisException(
          "Rename column from "
              + getTableName()
              + "."
              + columnName
              + " to "
              + getTableName()
              + "."
              + column.getName()
              + " failed: column '"
              + column.getName()
              + "' is part of inherited table "
              + getInheritName());
    }
    getDatabase()
        .tx(
            db ->
                sync(
                    alterColumnTransaction(
                        getSchemaName(), getTableName(), columnName, column, db)));
    // reload the state
    ((SqlSchemaMetadata) getSchema()).sync(getDatabase().getSchema(getSchemaName()).getMetadata());
    return this;
  }

  // static to ensure we don't touch 'this' until transaction succesfull
  private static SqlTableMetadata alterColumnTransaction(
      String schemaName, String tableName, String columnName, Column column, Database db) {
    SqlTableMetadata tm =
        (SqlTableMetadata) db.getSchemaMetadata(schemaName).getTableMetadata(tableName);
    Column newColumn = new Column(tm, column);
    Column oldColumn = tm.getColumn(columnName);

    // primary keys by definition are required
    if (newColumn.getKey() == 1) {
      newColumn.setRequired(true);
    }

    validateDisplay(newColumn);
    validateColumn(newColumn);
    if (!columnName.equals(column.getName())) {
      checkNoColumnWithSameNameExistsInSubclass(column.getName(), tm, tm.getJooq());
    }

    // check if reference and of different size
    if (newColumn.isRefArray()
        && !newColumn.getName().equals(oldColumn.getName())
        && !newColumn.getColumnType().equals(oldColumn.getColumnType())
        && newColumn.getRefTable().getPrimaryKeyFields().size() > 1) {
      throw new MolgenisException(
          "Alter column of '"
              + oldColumn.getName()
              + " failed: REF_ARRAY is not supported for composite keys of table "
              + newColumn.getRefTableName());
    }

    // drop old key, if touched
    if (oldColumn.getKey() > 0 && newColumn.getKey() != oldColumn.getKey()) {
      executeDropKey(tm.getJooq(), oldColumn.getTable(), oldColumn.getKey());
    }

    boolean refConstraintsChanged = ColumnChanges.refConstraintsChanged(oldColumn, newColumn);
    if (refConstraintsChanged) {
      executeRemoveRefConstraints(tm.getJooq(), oldColumn);
    }
    List<Column> incomingRefs = incomingRefsWhenPrimaryKeyRenamed(tm, oldColumn, newColumn);
    List<Column> incomingRefArrays = incomingRefs.stream().filter(Column::isRefArray).toList();
    incomingRefArrays.forEach(ref -> executeRemoveRefConstraints(tm.getJooq(), ref));

    // add ontology table if needed
    if (newColumn.isOntology()) {
      createOntologyTable(newColumn);
    }

    // rename and retype if needed
    executeAlterType(tm.getJooq(), oldColumn, newColumn);
    executeAlterName(tm.getJooq(), oldColumn, newColumn);

    // change required?
    // only applies to key=1
    if ((oldColumn.isPrimaryKey() || newColumn.isPrimaryKey())
        && oldColumn.isRequired()
        && !oldColumn.isRequired() == newColumn.isRequired()) {
      executeSetRequired(tm.getJooq(), newColumn);
    }
    // update the metadata so we can use it for new keys and references
    if (column.getPosition() == null) {
      newColumn.setPosition(tm.columns.get(columnName).getPosition());
    }
    // remove the old
    tm.columns.remove(columnName);
    // add the new
    tm.columns.put(column.getName(), newColumn);

    if (!oldColumn.getName().equals(newColumn.getName())) {
      updateSearchIndexTriggerFunctions(tm);
    }

    // if changing 'ref' then check if not refBack exists
    Column referenceRefBack = oldColumn.getReferenceRefback();
    if (referenceRefBack != null) {
      // delete if changed to non ref
      if (!newColumn.isReference()) {
        referenceRefBack.getTable().dropColumn(referenceRefBack.getName());
      }
      // else update refback if renamed
      else if (!oldColumn.getName().equals(newColumn.getName())) {
        referenceRefBack
            .getTable()
            .alterColumn(
                referenceRefBack.getName(), referenceRefBack.setRefBack(newColumn.getName()));
      }
    }

    if (refConstraintsChanged) {
      executeCreateRefConstraints(tm.getJooq(), newColumn);
    }
    createIncomingRefConstraints(db, incomingRefArrays);

    // create/update key, if touched
    if (newColumn.getKey() != oldColumn.getKey()) {
      createOrReplaceKey(tm.getJooq(), tm, newColumn.getKey(), tm.getKeyFields(newColumn.getKey()));
    }

    // delete old column if name changed, then save any other metadata changes
    if (!oldColumn.getName().equals(newColumn.getName())) {
      deleteColumn(tm.getJooq(), oldColumn);
    }
    saveColumnMetadata(tm.getJooq(), newColumn);

    return tm;
  }

  private static void updateSearchIndexTriggerFunctions(SqlTableMetadata tm) {
    updateSearchIndexTriggerFunction(tm.getJooq(), tm, tm.getTableName());
    for (TableMetadata subclass : tm.getSubclassTables()) {
      updateSearchIndexTriggerFunction(tm.getJooq(), subclass, subclass.getTableName());
    }
  }

  @Override
  public void dropColumn(String name) {
    Column column = getColumn(name);
    if (column == null) {
      throw new MolgenisException("Drop column " + name + " failed: column does not exist");
    }

    long start = System.currentTimeMillis();
    getDatabase()
        .tx(db -> sync(dropColumnTransaction(db, getSchemaName(), getTableName(), column)));
    log(start, "removed column '" + name + "' from ");
  }

  private static SqlTableMetadata dropColumnTransaction(
      Database db, String schemaName, String tableName, Column column) {
    SqlTableMetadata tm =
        (SqlTableMetadata) db.getSchemaMetadata(schemaName).getTableMetadata(tableName);
    DSLContext jooq = ((SqlDatabase) db).getJooq();

    executeRemoveColumn(jooq, column);
    tm.columns.remove(column.getName());
    updateSearchIndexTriggerFunction(jooq, tm, tableName);
    return tm;
  }

  @Override
  public TableMetadata setInheritName(String otherTable) {
    if (getInheritName() != null) {
      if (getInheritName().equals(otherTable)) {
        return this; // nothing to do
      }
      throw new MolgenisException(inheritanceIsFixed("change tableExtends"));
    }
    if (otherTable != null) {
      throw new MolgenisException(inheritanceIsFixed("set tableExtends"));
    }
    return this;
  }

  @Override
  public TableMetadata removeInherit() {
    throw new MolgenisException(inheritanceIsFixed("remove tableExtends"));
  }

  @Override
  public TableMetadata setImportSchema(String importSchema) {
    if (getInheritName() != null && !Objects.equals(getImportSchema(), importSchema)) {
      throw new MolgenisException(inheritanceIsFixed("change refSchema"));
    }
    return super.setImportSchema(importSchema);
  }

  private String inheritanceIsFixed(String action) {
    return "Cannot "
        + action
        + " of table '"
        + qualifiedTableName()
        + "': inheritance cannot be changed after the table is created.";
  }

  @Override
  public TableMetadata setSettings(Map<String, String> settings) {
    if (PermissionEvaluator.canUpdate(getDatabase().getSchema(getSchemaName()), this)) {
      getDatabase()
          .tx(
              db ->
                  sync(
                      setSettingTransaction(
                          (SqlDatabase) db, getSchemaName(), getTableName(), settings)));
      getDatabase().getListener().schemaChanged(getSchemaName());
      return this;
    } else {
      throw new MolgenisException(
          "Permission denied for user "
              + getDatabase().getActiveUsername()
              + " to change setting on table "
              + getTableName()
              + ". You need at least EDITOR permission for table settings.");
    }
  }

  private static SqlTableMetadata setSettingTransaction(
      SqlDatabase db, String schemaName, String tableName, Map<String, String> settings) {
    SqlSchemaMetadata schema = db.getSchema(schemaName).getMetadata();
    SqlTableMetadata tm = schema.getTableMetadata(tableName);
    tm.setSettingsWithoutReload(settings);
    MetadataUtils.saveTableMetadata(db.getJooq(), tm);
    db.getListener().schemaChanged(schemaName);
    return tm;
  }

  @Override
  @SuppressWarnings("PMD.SimplifyBooleanReturns") // easier to read
  public boolean exists() {
    // first look at already loaded metadata, in case of no columns, check the underlying table
    if (!getColumns().isEmpty()) {
      return true;
    }

    // jooq doesn't have operator for this, so by hand. Might be slow
    return 0
        < getJooq()
            .select(count())
            .from(name("information_schema", "tables"))
            .where(
                field("table_schema")
                    .eq(getSchema().getName())
                    .and(field("table_name").eq(getTableName())))
            .fetchOne(0, Integer.class);
  }

  public DSLContext getJooq() {
    return getDatabase().getJooq();
  }

  private static void log(SqlTableMetadata tableMetadata, long start, String message) {
    Username username = tableMetadata.getDatabase().getActiveUsername();
    if (logger.isInfoEnabled()) {
      logger.info(
          "{} {} {} in {}ms",
          username,
          message,
          tableMetadata.getJooqTable(),
          System.currentTimeMillis() - start);
    }
  }

  private void log(long start, String message) {
    Username username = getDatabase().getActiveUsername();
    if (logger.isInfoEnabled()) {
      logger.info(
          "{} {} {} in {}ms",
          username,
          message,
          getJooqTable(),
          System.currentTimeMillis() - start);
    }
  }

  private SqlDatabase getDatabase() {
    return (SqlDatabase) getSchema().getSchemaMetadataProvider();
  }

  @Override
  public void drop() {
    long start = System.currentTimeMillis();
    getDatabase().tx(db -> dropTransaction(db, getSchemaName(), getTableName()));
    getDatabase().getListener().schemaChanged(getSchemaName());
    log(start, "dropped");
  }

  private static void dropTransaction(Database db, String schemaName, String tableName) {
    DSLContext jooq = ((SqlDatabase) db).getJooq();
    TableMetadata tm = db.getSchemaMetadata(schemaName).getTableMetadata(tableName);
    executeDropTable(jooq, tm);
    MetadataUtils.deleteTable(jooq, tm);
  }
}
