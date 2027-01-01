package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.jooq.impl.SQLDataType.VARCHAR;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.sql.MetadataUtils.*;
import static org.molgenis.emx2.sql.SqlDatabase.MAX_EXECUTION_TIME_IN_SECONDS;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.MG_TABLECLASS_UPDATE;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.updateSearchIndexTriggerFunction;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.jooq.*;
import org.jooq.Record;
import org.molgenis.emx2.*;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Migrations {
  // version the current software needs to work
  private static final int SOFTWARE_DATABASE_VERSION = 42;
  private static final int REF_ARRAY_LOCK_VERSION = 42;
  public static final int MAX_EXECUTION_TIME_FOR_LONG_JOBS_IN_SECONDS = 180;
  private static Logger logger = LoggerFactory.getLogger(Migrations.class);

  private Migrations() {
    // no instances
  }

  public static synchronized void initOrMigrate(SqlDatabase db) {
    int version = getVersion(db.getJooq());
    db.tx(
        // transaction ensures migration succeeds completely or is rolled back completely
        tdb -> {

          // -1 getVersion indicates schema does not exist
          if (version < 0) {
            init(((SqlDatabase) tdb).getJooq());
          }

          // migration steps to update from a previous version to SOFTWARE_DATABASE_VERSION
          // idea is that all steps need to be run when initializing empty server
          // this ensures 'new' and 'updated' servers are equal and same logic is not specified 2x
          // (one for 'new' and one for 'migration')
          if (version < 1) {
            executeMigrationFile(
                tdb,
                "migration1.sql",
                "database migration: MOLGENIS.version_metadata tracks int database version number checks against code instead of string version number from released jar");
          }
          if (version < 2) {
            executeMigrationFile(
                tdb,
                "migration2.sql",
                "database migration: role names are made case-sensitive matching schema names, to fix issue where roles where conflicting between schemas with same uppercase(name)");
          }
          if (version < 3) {
            executeMigrationFile(
                tdb,
                "migration3.sql",
                "database migration: add description column to MOLGENIS.schema_metadata to store schema description");
          }
          if (version < 4) {
            executeMigrationFile(
                tdb,
                "migration4.sql",
                "database migration: add MOLGENIS.table_metadata.table_type");
          }

          if (version < 5) {
            migration5addMgTableclassUpdateTrigger((SqlDatabase) tdb);
            logger.debug(
                "Updated all tables to have mg_tableclass trigger to prevent accidental overwrite of subclass records with same primary key value");
          }

          if (version < 6) {
            executeMigrationFile(
                tdb, "migration5.sql", "database migration: add MOLGENIS.column_metadata.readonly");
          }

          // if cannot migrate then throw a MolgenisException. This happens in case of breaking
          // change for database backend.
          if (version < 7) {
            executeMigration7(
                (SqlDatabase) tdb,
                "refactor settings, rename molgenis_version table to database_metadata");
          }

          if (version < 8) {
            executeMigrationFile(tdb, "migration8.sql", "add labels column");
          }

          if (version < 9) {
            executeMigrationFile(
                tdb, "migration9.sql", "update row level policy for schema metadata");
          }

          if (version < 10) {
            executeMigrationFile(tdb, "migration10.sql", "add Aggregate role for each schema");
          }

          if (version < 11) {
            executeMigrationFile(tdb, "migration11.sql", "add profile metadata");
          }

          if (version < 12) {
            executeMigrationFile(tdb, "migration12.sql", "add defaultValue in metadata schema");
          }

          if (version < 13) {
            executeMigrationFile(
                tdb, "migration13.sql", "remove default value for mg_tableclass columns");
          }

          if (version < 14) {
            executeMigrationFile(tdb, "migration14.sql", "cleanup column_metadata ref column");
          }

          if (version < 15) {
            executeMigrationFile(tdb, "migration15.sql", "changed required field to varchar");
          }

          if (version < 16) {
            executeMigrationFile(tdb, "migration16.sql", "make required nullable");
          }

          if (version < 17) {
            executeMigrationFile(tdb, "migration17.sql", "add fkey to inherit table");
          }

          if (version < 18) {
            executeMigrationFile(
                tdb, "migration18.sql", "add filename to tables contain FILE datatype");
          }

          if (version < 19) {
            executeMigrationFile(tdb, "migration19.sql", "add numeric collation");
          }

          if (version < 20) {
            executeMigrationFile(tdb, "migration20.sql", "function to convert interval to period");
          }

          if (version < 21) {
            executeMigrationFile(
                tdb, "migration21.sql", "add exist and range role to schemas and metadata");
          }

          if (version < 22) {
            executeMigrationFile(
                tdb,
                "migration22.sql",
                "remove physical refback triggerfunctions (cascade to include triggers) and then the columns");

            // doing this in java here might make next migrations impossible
            // however the migration is impossible in sql because of the complex composite key name
            // logic
            for (String schemaName : tdb.getSchemaNames()) {
              Schema schema = tdb.getSchema(schemaName);
              for (TableMetadata tableMetadata : schema.getMetadata().getTables()) {
                {
                  updateSearchIndexTriggerFunction(
                      ((SqlDatabase) tdb).getJooq(), tableMetadata, tableMetadata.getTableName());
                }
              }
            }
          }

          if (version < 23) {
            executeMigrationFile(tdb, "migration23.sql", "add enable state to user metadata");
          }

          // we skip 24 because there was an bug in the migration that is now 25

          if (version < 25) {
            executeMigrationFile(
                tdb,
                "migration24.sql",
                "add function to retrieve child terms from ontology to enable query expansion");
          }

          if (version < 26) {
            executeMigrationFile(
                tdb,
                "migration25.sql",
                "migrate page settings to advanced page editor data object");
          }

          if (version < 27) {
            executeMigrationFile(
                tdb,
                "migration26.sql",
                "set ownership of all trigger function to the manager role");
          }

          if (version < 28) {
            executeMigrationFile(tdb, "migration27.sql", "Add admin column to user metadata");
          }

          if (version < 29) {
            executeMigrationFile(tdb, "migration28.sql", "Update admin field original admin user");
          }

          if (version < 30) {
            executeMigrationFile(tdb, "migration29.sql", "add formLabel column to column metadata");
          }

          if (version < 31) {
            executeMigrationFile(tdb, "migration30.sql", "add interval_array_to_iso8601 function");
          }

          if (version < 32) {
            executeMigrationFile(tdb, "migration31.sql", "add mg_generate_autoid function");
          }
          if (version < 33) {
            executeMigrationFile(
                tdb, "migration32.sql", "add 'cancel' job status, if job table exists");
          }
          if (version < 34) {
            executeMigrationFile(
                tdb,
                "migration33.sql",
                "convert semantic field with urn/tag IRI to new IRI format");
          }
          if (version < 35) {
            executeMigrationFile(tdb, "migration34.sql", "add tableName column to Templates");
          }

          if (version < 36) {
            executeMigrationFile(
                tdb,
                "migration35.sql",
                "add system role 'Member' so aggregate permissions can bypass row level security");
          }

          if (version < 37) {
            executeMigrationFile(tdb, "migration36.sql", "add column_metadata.values");
          }

          if (version < 38) {
            executeMigrationFile(tdb, "migration37.sql", "index mg_changelog on stamp");
          }

          if (version < 39) {
            executeMigrationFile(
                tdb, "migration38.sql", "only Manager and up can read mg_changelog");
          }

          if (version < 40) {
            executeMigrationFile(
                tdb, "migration39.sql", "grant insert on mg_changelog to Member role");
          }

          if (version < 41) {
            executeMigrationFile(tdb, "migration40.sql", "add column_metadata.display");
          }

          // a crash in the rebuild below leaves 41, so later steps here rerun: keep them idempotent
          updateDatabaseVersion(
              (SqlDatabase) tdb,
              version < REF_ARRAY_LOCK_VERSION
                  ? REF_ARRAY_LOCK_VERSION - 1
                  : SOFTWARE_DATABASE_VERSION);
        });

    if (version < REF_ARRAY_LOCK_VERSION && rebuildRefArrayChecks(db)) {
      updateDatabaseVersion(db, SOFTWARE_DATABASE_VERSION);
    }
  }

  private static void executeMigration7(SqlDatabase tdb, String message) {
    DSLContext jooq = tdb.getJooq();
    // rename table
    jooq.alterTableIfExists(table(name(MOLGENIS, "version_metadata")))
        .renameTo(table(name(MOLGENIS, "database_metadata")))
        .execute();

    // add settings columns
    jooq.alterTableIfExists(table(name(MOLGENIS, "database_metadata")))
        .addColumn(SETTINGS)
        .execute();
    jooq.alterTableIfExists(table(name(MOLGENIS, "schema_metadata"))).addColumn(SETTINGS).execute();
    jooq.alterTableIfExists(table(name(MOLGENIS, "table_metadata"))).addColumn(SETTINGS).execute();
    jooq.alterTableIfExists(table(name(MOLGENIS, "users_metadata"))).addColumn(SETTINGS).execute();
    // todo: do we also want column settings?

    // copy settings table into schema and table respectively
    Result<Record> previousSettings =
        jooq.selectFrom(table(name(MOLGENIS, "settings_metadata"))).fetch();

    // t.columns(TABLE_SCHEMA, SETTINGS_TABLE_NAME, SETTINGS_NAME, SETTINGS_VALUE)
    final Field settingsName = field(name(org.molgenis.emx2.Constants.SETTINGS_NAME), VARCHAR);
    final Field settingsTableName =
        field(
            name(TABLE_NAME.getName()),
            VARCHAR.nullable(true)); // note table might be null in case of schema
    final Field settingsValue = field(name(org.molgenis.emx2.Constants.SETTINGS_VALUE), VARCHAR);

    for (Record record : previousSettings) {
      String schemaName = record.get(TABLE_SCHEMA, String.class);
      String tableName = record.get(settingsTableName, String.class);
      String key = record.get(settingsName, String.class);
      String value = record.get(settingsValue, String.class);
      logger.info("migrating setting " + schemaName + "." + tableName + "." + key + "=xxxxx");
      if (schemaName == null || NOT_PROVIDED.equals(schemaName)) {
        // database level setting
        tdb.setSetting(key, value);
      } else {
        Schema schema = tdb.getSchema(schemaName);
        if (tableName == null || NOT_PROVIDED.equals(tableName)) {
          // schema level setting
          schema.getMetadata().setSetting(key, value);
        } else {
          // table level setting
          Table table = schema.getTable(tableName);
          table.getMetadata().setSetting(key, value);
        }
      }
    }

    // delete settings table

    logger.debug(message);
  }

  static void executeMigrationFile(Database db, String sqlFile, String message) {
    DSLContext jooq = ((SqlDatabase) db).getJooq();
    try {
      jooq.settings().setQueryTimeout(MAX_EXECUTION_TIME_FOR_LONG_JOBS_IN_SECONDS);
      String sql = new String(Migrations.class.getResourceAsStream(sqlFile).readAllBytes());
      jooq.execute(sql);
      logger.debug(message + "(file = " + sqlFile);
    } catch (IOException e) {
      throw new MolgenisException("Execute migration failed", e);
    } finally {
      jooq.settings().setQueryTimeout(MAX_EXECUTION_TIME_IN_SECONDS);
    }
  }

  /**
   * Rebuilds the check functions and triggers of every ref_array column, so they take the lock.
   * Runs outside the migration transaction: one transaction per column keeps the lock table small.
   * Returns whether every column was rebuilt.
   */
  private static boolean rebuildRefArrayChecks(SqlDatabase db) {
    List<Column> columns = refArrayColumns(db);
    int failed = 0;
    DSLContext jooq = db.getJooq();
    try {
      jooq.settings().setQueryTimeout(MAX_EXECUTION_TIME_FOR_LONG_JOBS_IN_SECONDS);
      for (Column column : columns) {
        if (!rebuildRefArrayCheck(db, column)) {
          failed++;
        }
      }
    } finally {
      jooq.settings().setQueryTimeout(MAX_EXECUTION_TIME_IN_SECONDS);
    }
    int rebuilt = columns.size() - failed;
    if (failed > 0) {
      logger.warn(
          "migration 42 rebuilt {} ref_array checks, {} failed and keep the check without the lock;"
              + " the rebuild runs again at the next start",
          rebuilt,
          failed);
      return false;
    }
    logger.info("migration 42 rebuilt {} ref_array checks so they take the lock", rebuilt);
    return true;
  }

  private static List<Column> refArrayColumns(SqlDatabase db) {
    List<Column> columns = new ArrayList<>();
    for (String schemaName : db.getSchemaNames()) {
      for (TableMetadata table : db.getSchema(schemaName).getMetadata().getTables()) {
        table.getStoredColumns().stream()
            .filter(column -> !column.isInherited() && column.isRefArray())
            .forEach(columns::add);
      }
    }
    return columns;
  }

  /** A column that cannot be rebuilt keeps its old check, so the server still starts. */
  private static boolean rebuildRefArrayCheck(SqlDatabase db, Column column) {
    try {
      db.getJooq()
          .transaction(
              config -> {
                DSLContext jooq = using(config);
                SqlColumnRefArrayExecutor.removeRefArrayConstraints(jooq, column);
                SqlColumnRefArrayExecutor.createRefArrayConstraints(jooq, column);
              });
      return true;
    } catch (RuntimeException e) {
      logger.warn(
          "migration 42 could not rebuild the ref_array check of column {}.{}.{}: {}",
          column.getSchemaName(),
          column.getTableName(),
          column.getName(),
          e.getMessage());
      return false;
    }
  }

  private static void updateDatabaseVersion(SqlDatabase db, int newVersion) {
    setVersion(db.getJooq(), newVersion);
  }

  static void migration5addMgTableclassUpdateTrigger(SqlDatabase db) {
    // should add trigger to all root tables, identfied by having MG_TABLECLASS column
    DSLContext jooq = db.getJooq();
    // all schemas, except MOLGENIS
    for (org.jooq.Table table : jooq.meta().getTables()) {
      for (Field field : table.fields()) {
        if (MG_TABLECLASS.equals(field.getName())) {
          // rewrite of createMgTableClassCannotUpdateCheck
          // such that it doesn't use the metadata schema because that gives errors if migration is
          // not yet executed, savvy?
          String functionName = table.getName() + MG_TABLECLASS_UPDATE;
          List<TableField> keyFields = ((UniqueKey) table.getKeys().get(0)).getFields();
          String keyColumns =
              keyFields.stream().map(Field::getName).collect(Collectors.joining(","));
          String keyValues =
              keyFields.stream()
                  .map(keyField -> "OLD." + name(keyField.getName()))
                  .collect(Collectors.joining("||','||"));

          jooq.execute("DROP TRIGGER IF EXISTS {0} ON {1};", name(functionName), table);
          jooq.execute(
              "DROP FUNCTION IF EXISTS {0}", name(table.getSchema().getName(), functionName));

          jooq.execute(
              "CREATE FUNCTION {0}() RETURNS trigger AS $BODY$ "
                  + "\nBEGIN"
                  + "\n\tIF OLD.{1} <> NEW.{1} THEN"
                  + "\n\t\tRAISE EXCEPTION USING ERRCODE='23505'"
                  + ", MESSAGE = 'insert or update on table ' || NEW.{1} || ' violates primary key constraint'"
                  + ", DETAIL = 'Duplicate key: ('||{2}||')=('|| {3} ||') already exists in inherited table ' || OLD.{1};"
                  + "\n\tEND IF;"
                  + "\n\tRETURN NEW;"
                  + "\nEND; $BODY$ LANGUAGE plpgsql;",
              name(table.getSchema().getName(), functionName),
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
              table,
              name(table.getSchema().getName(), functionName));

          logger.info(
              "migration 5 added mg_tableclass update trigger for table " + table.getName());
        }
      }
    }
  }
}
