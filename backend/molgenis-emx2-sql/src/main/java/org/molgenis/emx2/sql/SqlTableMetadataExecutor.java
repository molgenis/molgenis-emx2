package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.sql.ChangeLogExecutor.disableChangeLog;
import static org.molgenis.emx2.sql.MetadataUtils.saveColumnMetadata;
import static org.molgenis.emx2.sql.SqlColumnExecutor.*;
import static org.molgenis.emx2.utils.ColumnSort.sortColumnsByDependency;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jooq.*;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.exception.DataAccessException;
import org.molgenis.emx2.*;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Row;

final class SqlTableMetadataExecutor {

  public static final String MG_TABLECLASS_UPDATE = "_MG_TABLECLASS_UPDATE";
  private static final int ADD_ROWS_BATCH_SIZE = 1000;

  private SqlTableMetadataExecutor() {}

  static void executeCreateTable(DSLContext jooq, SqlTableMetadata table) {

    table.validateInheritance();

    // create the table
    Table jooqTable = table.getJooqTable();
    jooq.execute("CREATE TABLE {0}()", jooqTable);
    MetadataUtils.saveTableMetadata(jooq, table);

    // grant rights to schema manager, editor and viewer role
    jooq.execute(
        "GRANT SELECT ON {0} TO {1}",
        jooqTable, name(getRolePrefix(table) + Privileges.MEMBER.toString()));
    jooq.execute(
        "GRANT SELECT ON {0} TO {1}",
        jooqTable, name(getRolePrefix(table) + Privileges.EXISTS.toString()));
    // todo: Do we need to add RANGE, AGGREGATOR and VIEWER here also?
    jooq.execute(
        "GRANT SELECT ON {0} TO {1}",
        jooqTable, name(getRolePrefix(table) + Privileges.RANGE.toString()));
    jooq.execute(
        "GRANT SELECT ON {0} TO {1}",
        jooqTable, name(getRolePrefix(table) + Privileges.AGGREGATOR.toString()));
    jooq.execute(
        "GRANT SELECT ON {0} TO {1}",
        jooqTable, name(getRolePrefix(table) + Privileges.COUNT.toString()));
    jooq.execute(
        "GRANT SELECT ON {0} TO {1}",
        jooqTable, name(getRolePrefix(table) + Privileges.VIEWER.toString()));
    jooq.execute(
        "GRANT INSERT, UPDATE, DELETE, REFERENCES, TRUNCATE ON {0} TO {1}",
        jooqTable, name(getRolePrefix(table) + Privileges.EDITOR.toString()));
    jooq.execute(
        "ALTER TABLE {0} OWNER TO {1}",
        jooqTable, name(getRolePrefix(table) + Privileges.MANAGER.toString()));

    // create columns from primary key of superclass (supports multiple parents / diamond)
    List<TableMetadata> parents = table.requireInheritedTables();
    for (TableMetadata parent : parents) {
      executeSetInherit(jooq, table, parent);
    }

    // then create columns
    for (Column column : table.getNonInheritedColumns()) {
      validateDisplay(column);
      validateModuleFamily(column);
      if (!column.isHeading()) {
        validateColumn(column);
        if (!column.isInherited()) {
          executeCreateColumn(jooq, column);
        }
      } else {
        saveColumnMetadata(jooq, column);
      }
    }

    // then create unique
    createOrReplaceKeys(jooq, table);

    // then create (composite) foreign keys
    for (Column column : table.getStoredColumns()) {
      if (!column.isInherited() && column.isReference()) {
        executeCreateRefConstraints(jooq, column);
      }
    }

    // add search column
    executeEnableSearch(jooq, table);

    // add meta columns (only root table — no parents)
    if (parents.isEmpty()) {
      executeAddMetaColumns(table);
    }

    if (ChangeLogUtils.isChangeSchema(
        table.getSchema().getSchemaMetadataProvider(), table.getSchemaName())) {
      // setup trigger processing function
      jooq.execute(
          ChangeLogUtils.buildProcessAuditFunction(table.getSchemaName(), table.getTableName()));

      // set audit trigger, logs insert, update and delete actions on table
      jooq.execute(ChangeLogUtils.buildAuditTrigger(table.getSchemaName(), table.getTableName()));
    }
  }

  static void executeAddParents(
      SqlDatabase database, SqlTableMetadata table, List<String> addedParents) {
    DSLContext jooq = database.getJooq();
    table.validateInheritance();
    // the column name check below reads the new parents from the metadata
    MetadataUtils.saveTableMetadata(jooq, table);
    validateColumnsAfterAddingParents(jooq, table);
    for (TableMetadata ancestor : table.getAncestorsRootFirst()) {
      executeAddMissingRows(database, table, ancestor);
    }
    for (TableMetadata parent : table.requireInheritedTables()) {
      if (addedParents.contains(parent.getTableName())) {
        executeSetInherit(jooq, table, parent);
      }
    }
  }

  private static void validateColumnsAfterAddingParents(DSLContext jooq, TableMetadata table) {
    for (TableMetadata ancestor : table.getAncestorsRootFirst()) {
      for (Column column : ancestor.getNonInheritedColumns()) {
        if (!column.isPrimaryKey() && !column.isSystemColumn()) {
          checkNoColumnWithSameNameExistsInSubclass(column.getName(), table, ancestor, jooq);
        }
      }
    }
    for (TableMetadata member : table.getInheritanceTree()) {
      SqlTableMetadata.validateColumnIdentifiersAreUnique(member);
    }
  }

  private static void executeAddMissingRows(
      SqlDatabase database, TableMetadata table, TableMetadata ancestor) {
    List<Row> rows =
        database
            .getJooq()
            .select(table.getPrimaryKeyFields())
            .from(table.getJooqTable())
            .except(select(ancestor.getPrimaryKeyFields()).from(ancestor.getJooqTable()))
            .fetch(record -> new Row(record.intoMap()));
    if (rows.isEmpty()) {
      return;
    }
    List<Column> required =
        ancestor.getStoredColumns().stream()
            .filter(column -> column.isRequired() && !column.isPrimaryKey())
            .toList();
    required.stream()
        .filter(column -> !column.hasDefaultValue())
        .findFirst()
        .ifPresent(column -> refuseRequiredColumn(table, column));
    new SqlRowProcessor(database, ancestor.getColumns(), required).validateAndCompute(rows);

    List<Column> inserted =
        ancestor.getExpandedColumns(
            Stream.concat(ancestor.getPrimaryKeyColumns().stream(), required.stream()).toList());
    SqlTable target =
        (SqlTable) database.getSchema(ancestor.getSchemaName()).getTable(ancestor.getTableName());
    for (int start = 0; start < rows.size(); start += ADD_ROWS_BATCH_SIZE) {
      int end = Math.min(start + ADD_ROWS_BATCH_SIZE, rows.size());
      target.insertLocalBatch(rows.subList(start, end), false, inserted);
    }
  }

  private static void refuseRequiredColumn(TableMetadata table, Column column) {
    throw new MolgenisException(
        String.format(
            "Cannot change tableExtends of table '%s.%s': column '%s.%s' is required and has no"
                + " defaultValue, but the table has rows",
            table.getSchemaName(), table.getTableName(), column.getTableName(), column.getName()));
  }

  static void executeAlterName(DSLContext jooq, TableMetadata table, String newName) {
    // drop search trigger
    dropSearchTrigger(jooq, table);

    // rename search column and its index
    jooq.alterTable(table.getJooqTable())
        .renameColumn(name(searchColumnName(table.getTableName())))
        .to(name(searchColumnName(newName)))
        .execute();
    jooq.execute(
        "ALTER INDEX {0} RENAME TO {1}",
        name(table.getSchemaName(), searchIndexName(table.getTableName())),
        name(searchIndexName(newName)));

    // rename table
    jooq.alterTable(table.getJooqTable()).renameTo(name(table.getSchemaName(), newName)).execute();

    // recreate search trigger
    createSearchTrigger(jooq, table, newName);
  }

  static void executeUpdateMgTableClass(
      DSLContext jooq, TableMetadata table, String oldTableClass, String newTableClass) {
    // the triggers would refuse the change and log it as a row edit
    jooq.execute("ALTER TABLE {0} DISABLE TRIGGER USER", table.getJooqTable());
    Field<String> mgTableClass = field(name(MG_TABLECLASS), String.class);
    jooq.update(table.getJooqTable())
        .set(mgTableClass, newTableClass)
        .where(mgTableClass.eq(oldTableClass))
        .execute();
    jooq.execute("ALTER TABLE {0} ENABLE TRIGGER USER", table.getJooqTable());
  }

  static void createOrReplaceKeys(DSLContext jooq, SqlTableMetadata table) {
    for (Integer key : table.getKeys().keySet()) {
      createOrReplaceKey(jooq, table, key, table.getKeyFields(key));
    }
  }

  static void executeDropKey(DSLContext jooq, TableMetadata table, Integer key) {
    jooq.alterTable(table.getJooqTable())
        .dropConstraintIfExists(name(table.getTableName() + "_KEY" + key))
        .execute();
  }

  static void executeSetInherit(DSLContext jooq, TableMetadata table, TableMetadata other) {
    if (other.getPrimaryKeys().isEmpty()) {
      throw new MolgenisException(
          "Extend failed: Cannot make table '"
              + table.getTableName()
              + "' extend table '"
              + other.getTableName()
              + "' because table primary key is null");
    }

    // only the primary (first) parent donates the shared root's PK columns and meta columns;
    // additional parents (diamond) only get a foreign key to their shared root PK
    boolean isPrimaryParent = isPrimaryParent(table, other);

    if (isPrimaryParent) {
      // remove meta, we use super class meta
      executeRemoveMetaColumns(table);

      // create primary key fields based on parent
      for (Field pkey : other.getPrimaryKeyFields()) {
        jooq.alterTable(table.getJooqTable()).addColumn(pkey).execute();
      }
    }

    // create foreign key to this parent — runs for every parent
    jooq.alterTable(table.getJooqTable())
        .add(
            constraint("fkey_" + table.getTableName() + "_extends_" + other.getTableName())
                .foreignKey(other.getPrimaryKeyFields())
                .references(other.getJooqTable(), other.getPrimaryKeyFields())
                .onUpdateCascade()
                .onDeleteCascade())
        .execute();

    if (isPrimaryParent) {
      createOrReplaceKey(jooq, table, 1, other.getKeyFields(1));
    }

    // the discriminator column lives only on the single shared root, never on an intermediate or
    // leaf table — otherwise a diamond would end up with a discriminator on each branch
    TableMetadata root = other.getRootTable();
    if (table.getTableType() != TableType.MODULE && root.getLocalColumn(MG_TABLECLASS) == null) {
      root.add(column(MG_TABLECLASS).setReadonly(true).setPosition(10005));

      // should not be user editable, we add trigger
      createMgTableClassCannotUpdateCheck((SqlTableMetadata) root, jooq);
    }
  }

  private static boolean isPrimaryParent(TableMetadata table, TableMetadata other) {
    List<TableMetadata> resolvedParents = table.getInheritedTables();
    if (resolvedParents.isEmpty()) {
      return true;
    }
    TableMetadata firstParent = resolvedParents.get(0);
    return firstParent.getSchemaName().equals(other.getSchemaName())
        && firstParent.getTableName().equals(other.getTableName());
  }

  static void createMgTableClassCannotUpdateCheck(SqlTableMetadata table, DSLContext jooq) {
    String functionName = table.getTableName() + MG_TABLECLASS_UPDATE;

    String keyColumns =
        table.getPrimaryKeyColumns().stream()
            .map(keyColumn -> name(keyColumn.getName()).toString())
            .collect(Collectors.joining(","));

    String keyValues =
        table.getPrimaryKeyColumns().stream()
            .map(
                keyColumn -> {
                  if (keyColumn.isReference()) {
                    return keyColumn.getReferences().stream()
                        .map(ref -> "OLD." + name(ref.getColumnName()))
                        .collect(Collectors.joining("||','||"));
                  } else {
                    return "OLD." + name(keyColumn.getName());
                  }
                })
            .collect(Collectors.joining("||','||"));

    dropMgTableClassCannotUpdateCheck(table, jooq);

    jooq.execute(
        "CREATE OR REPLACE FUNCTION {0}() RETURNS trigger AS $BODY$ "
            + "\nBEGIN"
            + "\n\tIF OLD.{1} <> NEW.{1} THEN"
            + "\n\t\tRAISE EXCEPTION USING ERRCODE='23505'"
            + ", MESSAGE = 'insert or update on table ' || NEW.{1} || ' violates primary key constraint'"
            + ", DETAIL = 'Duplicate key: ('||{2}||')=('|| {3} ||') already exists in inherited table ' || OLD.{1};"
            + "\n\tEND IF;"
            + "\n\tRETURN NEW;"
            + "\nEND; $BODY$ LANGUAGE plpgsql;",
        name(table.getSchemaName(), functionName),
        name(MG_TABLECLASS),
        inline(keyColumns),
        keyword(keyValues));

    jooq.execute(
        "CREATE CONSTRAINT TRIGGER {0} "
            + "\n\tAFTER UPDATE OF {1} ON {2}"
            + "\n\tDEFERRABLE INITIALLY IMMEDIATE "
            + "\n\tFOR EACH ROW EXECUTE PROCEDURE {3}()",
        name(functionName),
        name(MG_TABLECLASS),
        table.getJooqTable(),
        name(table.getSchemaName(), functionName));
  }

  private static void dropMgTableClassCannotUpdateCheck(SqlTableMetadata table, DSLContext jooq) {
    String functionName = table.getTableName() + MG_TABLECLASS_UPDATE;
    jooq.execute("DROP TRIGGER IF EXISTS {0} ON {1};", name(functionName), table.getJooqTable());
    jooq.execute("DROP FUNCTION IF EXISTS {0}", name(table.getSchemaName(), functionName));
  }

  static Name[] asJooqNames(List<String> strings) {
    List<Name> names = new ArrayList<>();
    for (String string : strings) {
      names.add(name(string));
    }
    return names.toArray(new Name[0]);
  }

  // helper methods
  static Table getJooqTable(TableMetadata table) {
    return table(name(table.getSchema().getName(), table.getTableName()));
  }

  static void createOrReplaceKey(
      DSLContext jooq, TableMetadata table, Integer index, List<Field<?>> keyFields) {
    Name uniqueName = name(table.getTableName() + "_KEY" + index);
    jooq.execute("ALTER TABLE {0} DROP CONSTRAINT IF EXISTS {1}", getJooqTable(table), uniqueName);
    // when we upgrade to psql 15 we can enable this
    //    if (keyFields.size() > 1) {
    //      // in composite keys allow nulls
    //      jooq.execute(
    //          "ALTER TABLE {0} ADD CONSTRAINT {1} UNIQUE NULLS NOT DISTINCT  ({2})",
    //          table.getJooqTable(),
    //          name(uniqueName),
    //          keyword(
    //              keyFields.stream()
    //                  .map(field -> name(field.getName()).toString())
    //                  .collect(Collectors.joining(","))));
    //    } else {
    if (index == 1) {
      jooq.alterTable(getJooqTable(table))
          .add(constraint(name(uniqueName)).primaryKey(keyFields.toArray(new Field[0])))
          .execute();
    } else {
      jooq.alterTable(getJooqTable(table))
          .add(constraint(name(uniqueName)).unique(keyFields.toArray(new Field[0])))
          .execute();
    }
  }

  static void executeDropTable(DSLContext jooq, TableMetadata table) {
    try {
      // disableChangeLog
      disableChangeLog((SqlDatabase) table.getSchema().getSchemaMetadataProvider(), table);

      // drop search trigger
      jooq.execute(
          "DROP FUNCTION IF EXISTS {0} CASCADE",
          name(table.getSchema().getName(), getSearchTriggerName(table.getTableName())));

      // drop trigger function if extended
      dropMgTableClassCannotUpdateCheck((SqlTableMetadata) table, jooq);

      // drop audit trigger
      jooq.execute(
          ChangeLogUtils.buildAuditTriggerRemove(
              table.getSchema().getName(), table.getTableName()));
      jooq.execute(
          ChangeLogUtils.buildProcessAuditFunctionRemove(
              table.getSchema().getName(), table.getTableName()));

      // drop RLS policies before columns, as policies may depend on the mg_roles column
      SqlRoleManager.dropRlsPolicies(jooq, getJooqTable(table));

      // drop all triggers from all columns
      List<Column> columns = table.getStoredColumns();
      sortColumnsByDependency(columns);
      for (Column c : columns) {
        executeRemoveColumn(jooq, c);
      }

      // drop the table
      jooq.dropTable(name(table.getSchema().getName(), table.getTableName())).execute();
      MetadataUtils.deleteTable(jooq, table);
    } catch (DataAccessException dae) {
      throw new SqlMolgenisException("Drop table failed", dae);
    }
  }

  private static String getRolePrefix(TableMetadata table) {
    return SqlSchemaMetadataExecutor.getRolePrefix(table.getSchema().getName());
  }

  static String updateSearchIndexTriggerFunction(
      DSLContext jooq, TableMetadata table, String tableName) {
    // TODO should also join in REFBACK column to make them searchable as part of 'mew'
    //  TODO and then also should trigger indexing on update for tables with a REF to me so trigger
    // on ref
    // change
    // then?

    String triggerName = getSearchTriggerName(tableName);
    String triggerfunction =
        String.format("\"%s\".\"%s\"()", table.getSchema().getName(), triggerName);

    StringBuilder mgSearchVector = new StringBuilder("' '");
    for (Column c : table.getStoredColumns()) {
      // files are skipped for now
      if (!c.isSystemColumn() && !c.isFile()) {
        if (c.isReference()) {
          for (Reference r : c.getReferences()) {
            mgSearchVector.append(
                String.format(" || coalesce(new.\"%s\"::text,'') || ' '", r.getColumnName()));
          }
        } else {
          mgSearchVector.append(
              String.format(" || coalesce(new.\"%s\"::text,'') || ' '", c.getName()));
        }
      }
    }

    String functionBody =
        String.format(
            "CREATE OR REPLACE FUNCTION %s RETURNS trigger AS $$\n"
                + "begin\n"
                + "\tnew.%s:= %s  ;\n"
                + "\treturn new;\n"
                + "end\n"
                + "$$ LANGUAGE plpgsql;",
            triggerfunction, name(searchColumnName(tableName)), mgSearchVector);

    jooq.execute(functionBody);
    jooq.execute(
        "ALTER FUNCTION " + triggerfunction + " OWNER TO {0}",
        name(getRolePrefix(table) + Privileges.MANAGER.toString()));
    return triggerfunction;
  }

  static String searchColumnName(String tableName) {
    return tableName + TEXT_SEARCH_COLUMN_NAME;
  }

  private static String searchIndexName(String tableName) {
    return tableName + "_search_idx";
  }

  private static String getSearchTriggerName(String tableName) {
    return tableName + "search_vector_trigger";
  }

  private static void dropSearchTrigger(DSLContext jooq, TableMetadata table) {
    String triggerfunction = getSearchTriggerName(table.getTableName());
    jooq.execute("DROP FUNCTION {0} CASCADE", name(table.getSchema().getName(), triggerfunction));
  }

  private static void createSearchTrigger(DSLContext jooq, TableMetadata table, String tableName) {
    // 3. create the trigger function to automatically update the MG_SEARCH_INDEX_COLUMN_NAME
    String triggerfunction = updateSearchIndexTriggerFunction(jooq, table, tableName);
    Name searchColumnName = name(searchColumnName(tableName));

    // 4. add trigger to update the tsvector on each insert or update
    jooq.execute(
        "CREATE TRIGGER {0} BEFORE INSERT OR UPDATE ON {1} FOR EACH ROW EXECUTE FUNCTION "
            + triggerfunction,
        searchColumnName,
        name(table.getSchemaName(), tableName));
  }

  private static void executeAddMetaColumns(TableMetadata table) {
    // negative positions so they don't interfere with the positions of user provided columns
    table.add(column(MG_DRAFT).setType(BOOL).setPosition(-5));
    table.add(column(MG_INSERTEDBY).setPosition(-4));
    table.add(column(MG_INSERTEDON).setType(DATETIME).setPosition(-3));
    table.add(column(MG_UPDATEDBY).setPosition(-2));
    table.add(column(MG_UPDATEDON).setType(DATETIME).setPosition(-1));
  }

  private static void executeRemoveMetaColumns(TableMetadata table) {
    // don't delete superclass columns so check local colum
    if (table.getLocalColumn(MG_DRAFT) != null) {
      table.dropColumn(MG_DRAFT);
    }
    if (table.getLocalColumn(MG_INSERTEDBY) != null) {
      table.dropColumn(MG_INSERTEDBY);
    }
    if (table.getLocalColumn(MG_INSERTEDON) != null) {
      table.dropColumn(MG_INSERTEDON);
    }
    if (table.getLocalColumn(MG_UPDATEDBY) != null) {
      table.dropColumn(MG_UPDATEDBY);
    }
    if (table.getLocalColumn(MG_UPDATEDON) != null) {
      table.dropColumn(MG_UPDATEDON);
    }
  }

  private static void executeEnableSearch(DSLContext jooq, TableMetadata table) {

    Table jooqTable = getJooqTable(table);
    Name searchColumnName = name(searchColumnName(table.getTableName()));
    Name searchIndexName = name(searchIndexName(table.getTableName()));

    // also add text search  column
    // 1. create column
    jooq.execute("ALTER TABLE {0} ADD COLUMN {1} TEXT", jooqTable, searchColumnName);

    // 2. create trigram index
    jooq.execute(
        "CREATE INDEX {0} ON {1} USING GIN( {2} gin_trgm_ops)",
        searchIndexName, jooqTable, searchColumnName);

    createSearchTrigger(jooq, table, table.getTableName());
  }

  static void checkNoColumnWithSameNameExistsInSubclass(
      String columnName, TableMetadata tm, DSLContext jooq) {
    checkNoColumnWithSameNameExistsInSubclass(columnName, tm, tm, jooq);
  }

  /**
   * Searches the family of {@code tm}, without the column the table {@code own} itself declares.
   */
  static void checkNoColumnWithSameNameExistsInSubclass(
      String columnName, TableMetadata tm, TableMetadata own, DSLContext jooq) {
    // nb: key=1 columns are copied between subclasses so excluded from the collision check.
    String recursiveQuerySql =
"""
WITH RECURSIVE descendants AS (
SELECT table_schema, table_name FROM "MOLGENIS".table_metadata WHERE table_name = {0} AND table_schema = {1}
UNION
SELECT b.table_schema, b.table_name
  FROM "MOLGENIS".table_metadata b, descendants c
  WHERE c.table_name = ANY(b.table_inherits)
  AND COALESCE(b.import_schema, b.table_schema) = c.table_schema
), descendants_and_their_ancestors AS (
SELECT table_schema, table_name FROM descendants
UNION
SELECT COALESCE(b.import_schema, b.table_schema), parent.table_name
  FROM "MOLGENIS".table_metadata b
  JOIN descendants_and_their_ancestors c ON b.table_schema = c.table_schema AND b.table_name = c.table_name
  CROSS JOIN LATERAL UNNEST(b.table_inherits) AS parent(table_name)
)
SELECT a.table_schema, a.table_name
  FROM "MOLGENIS".column_metadata a
  JOIN descendants_and_their_ancestors c ON a.table_schema = c.table_schema AND a.table_name = c.table_name
  WHERE a.key IS DISTINCT FROM 1 AND a.column_name = {2} AND (a.table_name <> {3} OR a.table_schema <> {4});
""";

    Result<Record> result =
        jooq.fetch(
            recursiveQuerySql,
            tm.getTableName(),
            tm.getSchemaName(),
            columnName,
            own.getTableName(),
            own.getSchemaName());
    if (!result.isEmpty()) {
      String schemaName = result.get(0).get(0, String.class);
      String tableName = result.get(0).get(1, String.class);
      throw new MolgenisException(
          String.format(
              "Cannot create column '%s.%s' because this column name already exists in table '%s'.'%s', which is a subclass or shares a subclass with '%s'",
              own.getTableName(), columnName, schemaName, tableName, own.getTableName()));
    }
  }
}
