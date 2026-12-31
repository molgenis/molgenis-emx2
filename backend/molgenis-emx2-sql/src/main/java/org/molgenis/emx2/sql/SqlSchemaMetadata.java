package org.molgenis.emx2.sql;

import static java.lang.Boolean.TRUE;
import static org.molgenis.emx2.sql.ChangeLogExecutor.executeGetChanges;
import static org.molgenis.emx2.sql.ChangeLogExecutor.executeGetChangesCount;
import static org.molgenis.emx2.sql.SqlColumnExecutor.getOntologyTableDefinition;
import static org.molgenis.emx2.sql.SqlDatabase.*;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.executeCreateTable;

import java.util.*;
import java.util.stream.Collectors;
import org.jooq.DSLContext;
import org.molgenis.emx2.*;
import org.molgenis.emx2.utils.TypeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SqlSchemaMetadata extends SchemaMetadata {
  private static Logger logger = LoggerFactory.getLogger(SqlSchemaMetadata.class);
  // cache for retrieved roles
  private List<String> rolesCache = null;
  // cache for the active user's table permissions, indexed by table name (insertion order
  // preserved)
  private Map<String, TablePermission> permissionsByTableCache = null;

  // copy constructor
  protected SqlSchemaMetadata(Database db, SqlSchemaMetadata copy) {
    this.name = copy.getName();
    this.description = copy.getDescription();
    this.schemaMetadataProvider = db;
    this.sync(copy);
  }

  public synchronized void sync(SqlSchemaMetadata from) {
    if (from != this) {
      // database is excluded from sync

      // remove tables not available anymore
      Set<String> remove =
          this.tables.keySet().stream()
              .filter(t -> !from.tables.containsKey(t))
              .collect(Collectors.toSet());
      remove.forEach(this.tables::remove);

      // sync tables metadata
      from.tables
          .entrySet()
          .forEach(
              e -> {
                if (this.tables.containsKey(e.getKey())) {
                  this.tables.get(e.getKey()).sync(e.getValue());
                } else {
                  this.tables.put(e.getKey(), new SqlTableMetadata(this, e.getValue()));
                }
              });

      // sync settings
      this.setSettingsWithoutReload(from.getSettings());
    }
  }

  public SqlSchemaMetadata(Database db, String name, String description) {
    super(
        db,
        MetadataUtils.loadSchemaMetadata(((SqlDatabase) db).getJooq(), new SchemaMetadata(name)));
    this.reload();
    this.setDescription(description);
  }

  public SqlSchemaMetadata(Database db, String name) {
    super(
        db,
        MetadataUtils.loadSchemaMetadata(((SqlDatabase) db).getJooq(), new SchemaMetadata(name)));
    this.reload();
  }

  public void reload() {
    if (logger.isInfoEnabled()) {
      logger.info("loading schema '{}' as user {}", getName(), getDatabase().getActiveUsername());
    }
    long start = System.currentTimeMillis();
    MetadataUtils.loadSchemaMetadata(getDatabase().getJooq(), this);
    this.tables.clear();
    this.rolesCache = null;
    this.permissionsByTableCache = null;
    for (TableMetadata table : MetadataUtils.loadTables(getDatabase().getJooq(), this)) {
      super.create(new SqlTableMetadata(this, table));
    }
    if (logger.isInfoEnabled()) {
      logger.info(
          "loading schema '{}' complete in {}ms", getName(), System.currentTimeMillis() - start);
    }
  }

  public boolean exists() {
    return MetadataUtils.schemaExists(getDatabase().getJooq(), this.getName());
  }

  @Override
  public SqlTableMetadata create(TableMetadata table) {
    // delete to batch creator
    this.create(new TableMetadata[] {table});
    return getTableMetadata(table.getTableName());
  }

  @Override
  public SqlTableMetadata getTableMetadata(String name) {
    return (SqlTableMetadata) super.getTableMetadata(name);
  }

  @Override
  public SchemaMetadata create(TableMetadata... tables) {
    getDatabase()
        .tx(
            database -> {
              SqlSchema s = (SqlSchema) database.getSchema(getName());
              SqlSchemaMetadata sm = s.getMetadata();
              if (tables.length > 1) {
                // make use of dependency sorting etc
                s.migrate(new SchemaMetadata().create(tables));
              } else {
                TableMetadata table = tables[0];
                List<TableMetadata> tableList = new ArrayList<>();
                tableList.addAll(List.of(tables));
                validateTableIdentifierIsUnique(sm, table);
                SqlTableMetadata result = null;
                if (TableType.ONTOLOGIES.equals(table.getTableType())) {
                  result =
                      new SqlTableMetadata(
                          sm,
                          getOntologyTableDefinition(
                              table.getTableName(), table.getLabels(), table.getDescriptions()));
                } else {
                  result = new SqlTableMetadata(sm, table);
                }
                SqlTableMetadata.validateColumnIdentifiersAreUnique(result);
                sm.tables.put(table.getTableName(), result);
                executeCreateTable(((SqlDatabase) database).getJooq(), result);
                if (TableType.MODULE.equals(result.getTableType())) {
                  ((SqlDatabase) database)
                      .getRoleManager()
                      .extendPermissionsToModule(((SqlDatabase) database).getJooq(), result);
                }
              }
              sync(sm);
            });
    getDatabase().getListener().schemaChanged(getName());
    return this;
  }

  static void validateTableIdentifierIsUnique(SqlSchemaMetadata sm, TableMetadata table) {
    for (TableMetadata existingTable : sm.getTables()) {
      if (!existingTable.getTableName().equals(table.getTableName())
          && existingTable.getIdentifier().equalsIgnoreCase(table.getIdentifier())) {
        throw new MolgenisException(
            String.format(
                "Cannot create/alter table: identifiers of '%s' ('%s') and '%s' ('%s') are the same or differ only in case",
                table.getTableName(),
                table.getIdentifier(),
                existingTable.getTableName(),
                existingTable.getIdentifier()));
      }
    }
  }

  @Override
  public void drop(String tableName) {
    getDatabase().tx(database -> sync(dropTransaction(tableName, database)));
    getDatabase().getListener().schemaChanged(getName());
  }

  private SqlSchemaMetadata dropTransaction(String tableName, Database database) {
    SqlSchemaMetadata sm = (SqlSchemaMetadata) database.getSchemaMetadata(getName());
    sm.getTableMetadata(tableName).drop();
    sm.tables.remove(tableName);
    return sm;
  }

  public boolean hasActiveUserRole(String role) {
    return this.getInheritedRolesForActiveUser().contains(role);
  }

  @Override
  public SchemaMetadata setSettings(Map<String, String> settings) {
    if (PermissionEvaluator.canManage(getDatabase().getSchema(getName()))) {
      getDatabase()
          .tx(
              db -> {
                sync(setSettingsTransaction((SqlDatabase) db, getName(), settings));
              });
      getDatabase().getListener().schemaChanged(getName());
      return this;
    } else {
      throw new MolgenisException(
          "Permission denied for user "
              + getDatabase().getActiveUsername()
              + " to change setting on schema "
              + getName()
              + ". You need at least MANAGER permission for schema settings");
    }
  }

  private static SqlSchemaMetadata setSettingsTransaction(
      SqlDatabase db, String schemaName, Map<String, String> settings) {
    SqlSchemaMetadata schema = db.getSchema(schemaName).getMetadata();
    settings
        .entrySet()
        .forEach(
            setting -> {
              if (Constants.IS_CHANGELOG_ENABLED.equals(setting.getKey())) {
                toggleChangeLogIfNeeded(db, schema, setting.getValue());
              }
            });
    schema.setSettingsWithoutReload(settings);
    MetadataUtils.saveSchemaMetadata(db.getJooq(), schema);
    return schema;
  }

  /**
   * Checks if the proposed changelog setting is different from the current setting and enables or
   * disables the changelog feature accordingly.
   */
  private static void toggleChangeLogIfNeeded(
      SqlDatabase db, SqlSchemaMetadata schema, String settingsValue) {
    boolean currentValue =
        TRUE.equals(TypeUtils.toBool(schema.getSettings().get(Constants.IS_CHANGELOG_ENABLED)));
    boolean newValue = TRUE.equals(TypeUtils.toBool(settingsValue));
    if (currentValue != newValue) {
      if (newValue) {
        ChangeLogExecutor.enableChangeLog(db, schema);
      } else {
        ChangeLogExecutor.disableChangeLog(db, schema);
      }
    }
  }

  protected DSLContext getJooq() {
    return getDatabase().getJooq();
  }

  public SqlDatabase getDatabase() {
    return (SqlDatabase) super.getSchemaMetadataProvider();
  }

  public List<String> getInheritedRolesForUser(Username username) {
    return getDatabase().getRoleManager().getInheritedRoleNamesForUser(getName(), username);
  }

  public List<String> getInheritedRolesForActiveUser() {
    // add cache because this function is called often
    if (rolesCache == null) {
      rolesCache = getInheritedRolesForUser(getDatabase().getActiveUsername());
    }
    return rolesCache;
  }

  public Map<String, TablePermission> getPermissionsByTableForActiveUser() {
    // cached because per-table lookups in PermissionEvaluator are called very often during query
    // and schema building; is cleared along with rolesCache in reload()
    if (permissionsByTableCache == null) {
      Map<String, TablePermission> byTable = new LinkedHashMap<>();
      for (TablePermission p :
          getDatabase().getRoleManager().getTablePermissionsForActiveUser(getName())) {
        byTable.putIfAbsent(p.table(), p);
      }
      permissionsByTableCache = Collections.unmodifiableMap(byTable);
    }
    return permissionsByTableCache;
  }

  public List<TablePermission> getPermissionsForActiveUser() {
    return List.copyOf(getPermissionsByTableForActiveUser().values());
  }

  public String getRoleForUser(Username username) {
    SqlRoleManager roleManager = getDatabase().getRoleManager();
    if (username == null) {
      username = ANONYMOUS;
    }

    for (Member m : roleManager.getMembers(getName())) {
      if (roleManager.isSystemRole(m.getRole()) && m.getUsername().equals(username)) {
        return m.getRole();
      }
    }
    return null;
  }

  public List<Change> getChanges(int limit, int offset) {
    return executeGetChanges(getJooq(), this, limit, offset);
  }

  public Integer getChangesCount() {
    return executeGetChangesCount(getJooq(), this);
  }
}
