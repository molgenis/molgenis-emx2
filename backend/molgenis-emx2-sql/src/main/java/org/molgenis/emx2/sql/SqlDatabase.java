package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.name;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.sql.MetadataUtils.*;
import static org.molgenis.emx2.sql.SqlDatabaseExecutor.*;
import static org.molgenis.emx2.sql.SqlSchemaMetadataExecutor.executeCreateSchema;

import com.zaxxer.hikari.HikariDataSource;
import java.security.SecureRandom;
import java.util.*;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.SQLDialect;
import org.jooq.conf.Settings;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.molgenis.emx2.*;
import org.molgenis.emx2.sql.groupby.GroupBySettings;
import org.molgenis.emx2.utils.EnvironmentProperty;
import org.molgenis.emx2.utils.generator.SnowflakeIdGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SqlDatabase extends HasSettings<Database> implements Database {
  public static final String ADMIN_PW_DEFAULT = "admin";

  public static final Username ADMIN_USER = new Username("admin");
  public static final Username ANONYMOUS = new Username("anonymous");
  public static final Username USER = new Username("user");

  public static final String WITH = "with {} = {} ";
  public static final int MAX_EXECUTION_TIME_IN_SECONDS = 10;
  private static final int CONNECTIONS_WITHOUT_GROUPED_COUNTS = 10;
  public static final int MAX_EXECUTION_TIME_IN_SECONDS_PROLONGED = 60;
  private static final Settings DEFAULT_JOOQ_SETTINGS =
      new Settings().withQueryTimeout(MAX_EXECUTION_TIME_IN_SECONDS);
  private static final Settings PROLONGED_TIMEOUT_JOOQ_SETTINGS =
      new Settings().withQueryTimeout(MAX_EXECUTION_TIME_IN_SECONDS_PROLONGED);
  private static final Random random = new SecureRandom();

  // shared between all instances
  private static DataSource source;

  private Integer databaseVersion;
  private DSLContext jooq;
  private final SqlUserAwareConnectionProvider connectionProvider;
  private final Map<String, SqlSchemaMetadata> schemaCache = new LinkedHashMap<>();
  private Map<String, Supplier<Object>> javaScriptBindings = new HashMap<>();
  private Collection<String> schemaNames = new ArrayList<>();
  private Collection<SchemaInfo> schemaInfos = new ArrayList<>();
  private boolean inTx;
  private static final Logger logger = LoggerFactory.getLogger(SqlDatabase.class);
  private String initialAdminPassword =
      (String) EnvironmentProperty.getParameter(MOLGENIS_ADMIN_PW, ADMIN_PW_DEFAULT, STRING);

  private static String postgresUser =
      (String) EnvironmentProperty.getParameter(MOLGENIS_POSTGRES_USER, "molgenis", STRING);

  private DatabaseListener listener =
      new DatabaseListener() {
        @Override
        public void onUserChange() {
          clearCache();
        }

        @Override
        public void onSchemaChange() {
          clearCache();
          super.onSchemaChange();
          logger.info("cleared caches after commit that includes changes on schema(s)");
        }
      };

  // for acting on save/deletes on tables
  private List<TableListener> tableListeners = new ArrayList<>();

  // copy constructor for transactions; only with its own jooq instance that contains tx
  private SqlDatabase(DSLContext jooq, SqlDatabase copy) {
    this.connectionProvider = new SqlUserAwareConnectionProvider(source);
    this.connectionProvider.setActiveUsername(copy.connectionProvider.getActiveUsername());
    this.connectionProvider.setAdmin(copy.connectionProvider.isAdmin());
    this.jooq = jooq;
    databaseVersion = getVersion(jooq);

    this.listener = copy.listener;
    // copy all schemas
    this.schemaNames.addAll(copy.schemaNames);
    this.schemaInfos.addAll(copy.schemaInfos);
    this.setSettingsWithoutReload(copy.getSettings());
    for (Map.Entry<String, SqlSchemaMetadata> schema : copy.schemaCache.entrySet()) {
      this.schemaCache.put(schema.getKey(), new SqlSchemaMetadata(this, schema.getValue()));
    }

    this.javaScriptBindings.putAll(copy.javaScriptBindings);
  }

  private void setJooq(DSLContext ctx) {
    this.jooq = ctx;
  }

  public SqlDatabase(boolean init) {
    initDataSource();
    this.connectionProvider = new SqlUserAwareConnectionProvider(source);
    this.jooq = DSL.using(connectionProvider, SQLDialect.POSTGRES, DEFAULT_JOOQ_SETTINGS);

    if (init) {
      try {
        // elevate privileges for init (prevent reload)
        this.connectionProvider.setActiveUsername(ADMIN_USER);
        verifyVersion();
        this.init();
      } finally {
        // always sure to return to anonymous
        this.connectionProvider.clearActiveUser();
      }
    } else {
      // the database is assumed initialized; load its settings so getSetting works
      loadSettings();
    }
    // get database version if exists
    databaseVersion = getVersion(jooq);
    logger.info("Database was created using version: {} ", this.databaseVersion);
  }

  private void verifyVersion() {
    PostgresVersion version = PostgresVersion.fromDslContext(jooq);
    if (!version.isSupported()) {
      logger.warn(
          "Unsupported PostgreSQL database version: {}, only PostgreSQL version {} is supported",
          version,
          PostgresVersion.SUPPORTED_VERSION);
    }
    if (version.majorVersion() >= 16 && hasRolesGrantedBySuperuser()) {
      logger.warn(
          "Members cannot be removed and schemas cannot be dropped until you run upgrade-postgres-15-to-18.sql, see 'Upgrade PostgreSQL from 15 to 18' in docs/molgenis/run_updates.md");
    }
  }

  private boolean hasRolesGrantedBySuperuser() {
    return jooq.fetchOne(
            """
            SELECT NOT (SELECT rolsuper FROM pg_roles WHERE rolname = session_user)
              AND EXISTS (
                SELECT 1 FROM pg_auth_members am
                  JOIN pg_roles r ON r.oid = am.roleid
                  JOIN pg_roles m ON m.oid = am.member
                  JOIN pg_roles g ON g.oid = am.grantor
                WHERE starts_with(r.rolname, 'MG_') AND m.rolname <> session_user AND g.rolsuper)
            """)
        .get(0, Boolean.class);
  }

  private static void initDataSource() {
    if (source == null) {
      String url =
          (String)
              EnvironmentProperty.getParameter(
                  MOLGENIS_POSTGRES_URI, "jdbc:postgresql:molgenis", STRING);
      String pass =
          (String) EnvironmentProperty.getParameter(MOLGENIS_POSTGRES_PASS, "molgenis", STRING);
      logger.info(WITH, MOLGENIS_POSTGRES_URI, url);
      logger.info(WITH, MOLGENIS_POSTGRES_USER, postgresUser);
      logger.info(WITH, MOLGENIS_POSTGRES_PASS, "<HIDDEN>");

      // create data source
      @SuppressWarnings("PMD.CloseResource") // stays open while the database is used
      HikariDataSource dataSource = new HikariDataSource();
      dataSource.setJdbcUrl(url);
      dataSource.setUsername(postgresUser);
      dataSource.setPassword(pass);
      dataSource.setMinimumIdle(CONNECTIONS_WITHOUT_GROUPED_COUNTS);
      dataSource.setMaximumPoolSize(
          CONNECTIONS_WITHOUT_GROUPED_COUNTS + GroupBySettings.maxConcurrentGroupedCounts());

      source = dataSource;
    }
  }

  @Override
  public void init() { // setup default stuff

    try {
      // short transaction
      jooq.transaction(
          config -> {
            DSLContext j = config.dsl();
            j.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm"); // for fast fuzzy search
            j.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto"); // for password hashing
          });

      Migrations.initOrMigrate(this);

      if (!hasUser(ANONYMOUS)) {
        addUser(ANONYMOUS); // used when not logged in
      }
      if (!hasUser(USER)) {
        addUser(USER); // used as role to identify all users except anonymous
      }
      if (!hasUser(ADMIN_USER)) {
        addUser(ADMIN_USER);
        setUserPassword(ADMIN_USER, initialAdminPassword);
        setAdminUser(ADMIN_USER, true);
      }

      initSystemSchema();

      // get the settings
      clearCache();

      if (!this.getSettings().containsKey(IS_OIDC_ENABLED)) {
        this.setSetting(
            IS_OIDC_ENABLED,
            (String) EnvironmentProperty.getParameter(MOLGENIS_OIDC_CLIENT_ID, "false", STRING));
      }

      String instanceId = getSetting(MOLGENIS_INSTANCE_ID);
      if (instanceId == null) {
        instanceId = String.valueOf(random.nextLong(SnowflakeIdGenerator.MAX_ID));
        this.setSetting(MOLGENIS_INSTANCE_ID, instanceId);
      }
      if (!SnowflakeIdGenerator.hasInstance()) {
        SnowflakeIdGenerator.init(instanceId);
      }

      if (getSetting(IS_PRIVACY_POLICY_ENABLED) == null) {
        this.setSetting(IS_PRIVACY_POLICY_ENABLED, String.valueOf(false));
      }

      if (getSetting(PRIVACY_POLICY_LEVEL) == null) {
        this.setSetting(PRIVACY_POLICY_LEVEL, PRIVACY_POLICY_LEVEL_DEFAULT);
      }

      if (getSetting(PRIVACY_POLICY_TEXT) == null) {
        this.setSetting(PRIVACY_POLICY_TEXT, PRIVACY_POLICY_TEXT_DEFAULT);
      }

      if (getSetting(LOCALES) == null) {
        this.setSetting(LOCALES, LOCALES_DEFAULT);
      }

      resolveJwtSharedSecret();
    } catch (Exception e) {
      // this happens if multiple inits run at same time, totally okay to ignore
      if (!e.getMessage()
          .contains(
              "duplicate key value violates unique constraint \"pg_type_typname_nsp_index\"")) {
        throw e;
      }
    }
  }

  @Override
  public String resolveJwtSharedSecret() {
    String secret = getSetting(MOLGENIS_JWT_SHARED_SECRET);

    if (secret == null) {
      secret = (String) EnvironmentProperty.getParameter(MOLGENIS_JWT_SHARED_SECRET, null, STRING);
    }

    if (secret == null || secret.getBytes().length < 32) {
      secret = JWTgenerator.generateSharedSecret();
      Username activeUser = getActiveUsername();
      try {
        becomeAdmin();
        setSetting(MOLGENIS_JWT_SHARED_SECRET, secret);
      } finally {
        setActiveUser(activeUser);
      }
    }
    return secret;
  }

  private void initSystemSchema() {
    this.tx(
        tdb -> {
          if (!this.hasSchema(SYSTEM_SCHEMA)) {
            this.createSchema(SYSTEM_SCHEMA);
          }

          Schema schema;
          if (!this.hasSchema(SYSTEM_SCHEMA)) {
            schema = this.createSchema(SYSTEM_SCHEMA);
          } else {
            schema = this.getSchema(SYSTEM_SCHEMA);
          }

          if (!schema.getTableNames().contains("Templates")) {
            schema.create(
                table(
                    "Templates",
                    column("endpoint").setPkey(),
                    column("schema").setPkey(),
                    column("tableName"),
                    column("template").setType(ColumnType.TEXT)));
            addTemplatesTableReference((SqlDatabase) tdb);
          }
        });
  }

  static void addTemplatesTableReference(SqlDatabase db) {
    db.getJooq()
        .execute(
            "ALTER TABLE {0} ADD CONSTRAINT {1} FOREIGN KEY (\"schema\", \"tableName\")"
                + " REFERENCES {2} (\"table_schema\", \"table_name\")"
                + " ON UPDATE CASCADE ON DELETE CASCADE",
            DSL.table(name(SYSTEM_SCHEMA, "Templates")),
            name("Templates_tableName_fkey"),
            DSL.table(name(MOLGENIS, "table_metadata")));
  }

  @Override
  public void setListener(DatabaseListener listener) {
    this.listener = listener;
  }

  @Override
  public DatabaseListener getListener() {
    return this.listener;
  }

  private void log(long start, String message) {
    if (logger.isInfoEnabled()) {
      logger.info("{} in {}ms", message, System.currentTimeMillis() - start);
    }
  }

  @Override
  public SqlSchema createSchema(String name) {
    return this.createSchema(name, null);
  }

  @Override
  public SqlSchema createSchema(String name, String description) {
    long start = System.currentTimeMillis();
    this.tx(
        db -> {
          SqlSchemaMetadata metadata = new SqlSchemaMetadata(db, name, description);
          validateSchemaIdentifierIsUnique(metadata, db);
          executeCreateSchema((SqlDatabase) db, metadata);
          // copy
          SqlSchema schema = (SqlSchema) db.getSchema(metadata.getName());
          // make current user a manager
          if (db.getActiveUsername() != null && !ADMIN_USER.equals(db.getActiveUsername())) {
            schema.addMember(db.getActiveUsername(), Privileges.MANAGER.toString());
          }
          // refresh
          db.clearCache();
        });
    getListener().schemaChanged(name);
    this.log(start, "created schema " + name);
    return getSchema(name);
  }

  private static void validateSchemaIdentifierIsUnique(SchemaMetadata metadata, Database db) {
    for (String name : db.getSchemaNames()) {
      if (!metadata.getName().equals(name)
          && metadata.getIdentifier().equals(new SchemaMetadata(name).getIdentifier())) {
        throw new MolgenisException(
            String.format(
                "Cannot create/alter schema because name resolves to same identifier: '%s' has same identifier as '%s' (both resolve to identifier '%s')",
                metadata.getName(), name, metadata.getIdentifier()));
      }
    }
  }

  @Override
  public Schema updateSchema(String name, String description) {
    long start = System.currentTimeMillis();
    this.tx(
        db -> {
          SqlSchemaMetadata metadata = new SqlSchemaMetadata(db, name, description);
          saveSchemaMetadata(((SqlDatabase) db).getJooq(), metadata);

          // refresh
          db.clearCache();
        });
    getListener().schemaChanged(name);
    this.log(start, "updated schema " + name);
    return getSchema(name);
  }

  @Override
  public SqlSchema getSchema(String name) {
    if (name == null) {
      throw new MolgenisException("Schema name was null or empty");
    }
    if (schemaCache.containsKey(name)) {
      return new SqlSchema(this, schemaCache.get(name));
    } else {
      SqlSchemaMetadata metadata = new SqlSchemaMetadata(this, name);
      if (metadata.exists()) {
        SqlSchema schema = new SqlSchema(this, metadata);
        schemaCache.put(name, metadata); // cache
        return schema;
      }
    }
    return null;
  }

  @Override
  public List<Table> getTablesFromAllSchemas(String tableId) {
    List<Table> tables = new ArrayList<>();
    for (String sn : this.getSchemaNames()) {
      Schema schema = this.getSchema(sn);
      Table t = schema.getTable(tableId);
      if (t != null) {
        tables.add(t);
      }
    }
    return tables;
  }

  @Override
  public void dropSchemaIfExists(String name) {
    if (getSchema(name) != null) {
      this.dropSchema(name);
    }
  }

  @Override
  public void dropSchema(String name) {
    long start = System.currentTimeMillis();
    tx(
        database -> {
          SqlDatabase sqlDatabase = (SqlDatabase) database;
          SqlSchemaMetadataExecutor.executeDropSchema(sqlDatabase, name);
          sqlDatabase.schemaNames.remove(name);
          sqlDatabase.schemaInfos.clear();
          sqlDatabase.schemaCache.remove(name);
        });

    listener.schemaRemoved(name);
    log(start, "dropped schema " + name);
  }

  @Override
  public Schema dropCreateSchema(String name) {
    return this.dropCreateSchema(name, null);
  }

  @Override
  public Schema dropCreateSchema(String name, String description) {
    tx(
        db -> {
          if (getSchema(name) != null) {
            SqlSchemaMetadataExecutor.executeDropSchema((SqlDatabase) db, name);
          }
          SqlSchemaMetadata metadata = new SqlSchemaMetadata(db, name, description);
          executeCreateSchema((SqlDatabase) db, metadata);
          ((SqlDatabase) db).schemaCache.put(name, new SqlSchemaMetadata(db, metadata));
        });
    return getSchema(name);
  }

  @Override
  public Collection<String> getSchemaNames() {
    if (this.schemaNames.isEmpty()) {
      this.schemaNames = loadSchemaNames(this);
    }
    return List.copyOf(this.schemaNames);
  }

  @Override
  public Collection<SchemaInfo> getSchemaInfos() {
    if (this.schemaInfos.isEmpty()) {
      this.schemaInfos = loadSchemaInfos(this);
    }
    return List.copyOf(this.schemaInfos);
  }

  @Override
  public SchemaInfo getSchemaInfo(String schemaName) {
    Optional<SchemaInfo> result =
        this.getSchemaInfos().stream()
            .filter(schemaInfo -> schemaInfo.tableSchema().equals(schemaName))
            .findFirst();
    if (result.isPresent()) {
      return result.get();
    }
    return null;
  }

  @Override
  public Database setSettings(Map<String, String> settings) {
    if (!isAdmin()) {
      throw new MolgenisException("Insufficient rights to create database level setting");
    }
    super.setSettings(settings);
    saveDatabaseSettings(jooq, getSettings());
    // force all sessions to reload
    this.listener.onSchemaChange();
    return this;
  }

  @Override
  public User addUser(Username username) {
    if (!hasUser(username)) {
      long start = System.currentTimeMillis();
      // need elevated privileges, so clear user and run as root
      // this is not thread safe therefore must be in a transaction
      tx(
          db -> {
            Username currentUser = db.getActiveUsername();
            try {
              db.becomeAdmin();
              executeCreateUser((SqlDatabase) db, username);
            } finally {
              db.setActiveUser(currentUser);
            }
          });
      log(start, "created user " + username.value());
    }
    return getUser(username);
  }

  @Override
  public boolean checkUserPassword(Username user, String password) {
    return MetadataUtils.checkUserPassword(getJooq(), user, password);
  }

  @Override
  public void setUserPassword(Username userName, String password) {
    // can only as admin or as own user + admin user can only set admin password
    Username activeUser = getActiveUsername();
    if ((activeUser != null && !isAdmin() && !userName.equals(activeUser))
        || (ADMIN_USER.equals(userName) && !ADMIN_USER.equals(activeUser))) {
      throw new MolgenisException(
          "Set password failed for user '" + userName + "': permission denied");
    }
    // password should have minimum length
    if (password == null || password.length() < 5) {
      throw new MolgenisException(
          "Set password failed for user '" + userName + "': password too short");
    }
    long start = System.currentTimeMillis();
    tx(
        db -> {
          if (!db.hasUser(userName)) {
            db.addUser(userName);
          }
          MetadataUtils.setUserPassword(((SqlDatabase) db).getJooq(), userName, password);
        });
    log(start, "set password for user '" + userName + "'");
  }

  @Override
  public boolean hasUser(Username username) {
    return jooq.fetchExists(
        DSL.selectOne().from(USERS_METADATA).where(USER_NAME.eq(username.value())));
  }

  @Override
  public List<User> getUsers(int limit, int offset) {
    if (getActiveUsername() != null && !isAdmin()) {
      throw new MolgenisException("getUsers denied");
    }
    return loadUsers(this, limit, offset);
  }

  @Override
  public void removeUser(Username username) {
    long start = System.currentTimeMillis();
    if (ADMIN_USER.equals(username)) {
      throw new MolgenisException("You can't remove admin");
    }
    if (ANONYMOUS.equals(username)) {
      throw new MolgenisException("You can't remove anonymous");
    }
    if (USER.equals(username)) {
      throw new MolgenisException("You can't remove user");
    }

    if (!hasUser(username)) {
      throw new MolgenisException(
          "Remove user failed: User with name '" + username + "' doesn't exist");
    }
    tx(
        db ->
            ((SqlDatabase) db)
                .getJooq()
                .execute("DROP ROLE {0}", name(MG_USER_PREFIX + username.value())));
    log(start, "removed user " + username);

    tx(
        db ->
            ((SqlDatabase) db)
                .getJooq()
                .deleteFrom(USERS_METADATA)
                .where(USER_NAME.eq(username.value()))
                .execute());
    log(start, "removed metadata from user " + username);
  }

  @Override
  public void setEnabledUser(Username user, boolean enabled) {
    long start = System.currentTimeMillis();
    if (ADMIN_USER.equals(user)) {
      throw new MolgenisException("You cant enable or disable admin");
    }
    if (ANONYMOUS.equals(user)) {
      throw new MolgenisException("You cant enable or disable anonymous");
    }
    if (!hasUser(user)) {
      throw new MolgenisException(
          (enabled ? "Enabling" : "Disabling")
              + " user failed: User with name '"
              + user
              + "' doesn't exist");
    }
    tx(
        db ->
            ((SqlDatabase) db)
                .getJooq()
                .update(USERS_METADATA)
                .set(USER_ENABLED, enabled)
                .where(USER_NAME.eq(user.value()))
                .execute());
    log(start, (enabled ? "Enabling" : "Disabling") + " user " + user);
  }

  @Override
  public void setAdminUser(Username user, boolean admin) {
    long start = System.currentTimeMillis();
    if (ADMIN_USER.equals(user) && !admin) {
      throw new MolgenisException("Cannot revoke admin rights of admin user");
    }
    if (ANONYMOUS.equals(user)) {
      throw new MolgenisException("Anonymous user cannot have admin rights");
    }
    if (!ADMIN_USER.equals(this.getActiveUsername())) {
      throw new MolgenisException("Only root admin user may grant admin permission");
    }
    if (!hasUser(user)) {
      throw new MolgenisException(
          (admin ? "Granting" : "Revoking")
              + " admin privileges to user failed: User with name '"
              + user
              + "' doesn't exist");
    }
    tx(
        db ->
            ((SqlDatabase) db)
                .getJooq()
                .update(USERS_METADATA)
                .set(USER_ADMIN, admin)
                .where(USER_NAME.eq(user.value()))
                .execute());
    log(start, (admin ? "Granting" : "Revoking") + " admin rights to user " + user);
    listener.onSchemaChange();
  }

  public void addRole(String role) {
    long start = System.currentTimeMillis();
    executeCreateRole(getJooq(), role);
    log(start, "created role " + role);
  }

  @Override
  public void grantCreateSchema(Username user) {
    long start = System.currentTimeMillis();
    tx(db -> executeGrantCreateSchema(((SqlDatabase) db).getJooq(), user));
    log(start, "granted create schema to user " + user);
  }

  @Override
  public void setActiveUser(Username username) {
    if (username == null) {
      throw new MolgenisException("setActiveUser failed: username cannot be null");
    }

    User user = getUser(username);
    if (inTx) {
      try {
        if (ADMIN_USER.equals(username) || user.isAdmin()) {
          // admin user is session user, so remove role
          jooq.execute("RESET ROLE;");
        } else {
          // any other user should be set
          jooq.execute("RESET ROLE; SET ROLE {0}", name(MG_USER_PREFIX + username.value()));
        }
      } catch (DataAccessException dae) {
        throw new SqlMolgenisException("Set active user failed", dae);
      }
    } else {
      if (!Objects.equals(username, connectionProvider.getActiveUsername())) {
        listener.onUserChange();
      }
    }
    this.connectionProvider.setActiveUsername(username);
    this.connectionProvider.setAdmin(user != null && user.isAdmin());
    this.clearCache();
  }

  @Override
  public Username getActiveUsername() {
    return connectionProvider.getActiveUsername();
  }

  @Override
  public void clearActiveUser() {
    if (inTx) {
      // then we don't use the connection provider
      try {
        setActiveUser(ANONYMOUS);
      } catch (DataAccessException dae) {
        throw new SqlMolgenisException("Clear active user failed", dae);
      }
    }
    this.connectionProvider.clearActiveUser();
  }

  @Override
  public void tx(Transaction transaction) {
    if (inTx) {
      // we do not nest transactions
      transaction.run(this);
    } else {
      // we create a new instance, isolated from 'this' until end of transaction
      SqlDatabase db = new SqlDatabase(jooq, this);
      this.tableListeners.forEach(db::addTableListener);
      try {
        jooq.transaction(
            config -> {
              db.inTx = true;
              DSLContext ctx = DSL.using(config);
              ctx.execute("SET CONSTRAINTS ALL DEFERRED");
              db.setJooq(ctx);
              transaction.run(db);
              db.tableListenersExecutePostCommit();
            });
        // only when commit succeeds we copy state to 'this'
        this.sync(db);
        if (!Objects.equals(db.getActiveUsername(), getActiveUsername())) {
          this.getListener().onUserChange();
        }
        if (db.getListener().isDirty()) {
          this.getListener().onSchemaChange();
        }
      } catch (Exception e) {
        throw new SqlMolgenisException("Transaction failed", e);
      }
    }
  }

  private void tableListenersExecutePostCommit() {
    for (TableListener tableListener : this.tableListeners) {
      tableListener.executePostCommit();
    }
  }

  private synchronized void sync(SqlDatabase from) {
    if (from != this) {
      this.connectionProvider.setActiveUsername(from.connectionProvider.getActiveUsername());
      this.connectionProvider.setAdmin(from.connectionProvider.isAdmin());
      this.databaseVersion = from.databaseVersion;

      this.schemaNames = from.schemaNames;
      this.schemaInfos = from.schemaInfos;
      this.setSettingsWithoutReload(from.getSettings());

      // remove schemas that were dropped
      Set<String> removeSet = new HashSet<>();
      for (String key : this.schemaCache.keySet()) {
        if (!from.schemaCache.keySet().contains(key)) {
          removeSet.add(key);
        }
      }
      for (String key : removeSet) {
        this.schemaCache.remove(key);
      }

      // sync the existing schema cache, add missing
      from.schemaCache
          .entrySet()
          .forEach(
              s -> {
                if (this.schemaCache.containsKey(s.getKey())) {
                  this.schemaCache.get(s.getKey()).sync(s.getValue());
                } else {
                  this.schemaCache.put(
                      s.getKey(), new SqlSchemaMetadata(this, from.schemaCache.get(s.getKey())));
                }
              });
    }
  }

  @Override
  public boolean inTx() {
    return inTx;
  }

  @Override
  public void clearCache() {
    this.schemaCache.clear();
    this.schemaNames.clear();
    this.schemaInfos.clear();

    loadSettings();
  }

  /** (Re)loads the database-level settings from the database into memory, reading them as admin. */
  private void loadSettings() {
    getJooqAsAdmin(adminJooq -> this.setSettingsWithoutReload(loadDatabaseSettings(adminJooq)));
  }

  public DSLContext getJooq() {
    return jooq;
  }

  public DSLContext getJooqWithExtendedTimeout() {
    return jooq.configuration().derive(PROLONGED_TIMEOUT_JOOQ_SETTINGS).dsl();
  }

  void getJooqAsAdmin(JooqTransaction transaction) {
    if (ADMIN_USER.equals(getActiveUsername())) {
      transaction.run(getJooq());
    } else if (inTx()) {
      // need to do this because updates before this call in current tx
      // might affect result
      // e.g. TestSettings will fail if we don't do this
      // because it does permission changes in same tx before calling the method
      // that uses getJooqAsAdmin.
      Username user = connectionProvider.getActiveUsername();
      try {
        connectionProvider.setActiveUsername(ADMIN_USER);
        transaction.run(getJooq());
      } finally {
        connectionProvider.setActiveUsername(user);
      }
    } else {
      final Settings settings = new Settings().withQueryTimeout(MAX_EXECUTION_TIME_IN_SECONDS);
      SqlUserAwareConnectionProvider adminProvider = new SqlUserAwareConnectionProvider(source);
      adminProvider.setActiveUsername(ADMIN_USER);
      DSLContext adminJooq = DSL.using(adminProvider, SQLDialect.POSTGRES, settings);
      transaction.run(adminJooq);
    }
  }

  @Override
  public Integer getDatabaseVersion() {
    return databaseVersion;
  }

  @Override
  public int countUsers() {
    if (getActiveUsername() != null && !isAdmin()) {
      throw new MolgenisException("countUsers denied");
    }
    return MetadataUtils.countUsers(getJooq());
  }

  @Override
  public Username getAdminUserName() {
    return ADMIN_USER;
  }

  @Override
  public boolean isAdmin() {
    if (ADMIN_USER.equals(getActiveUsername())) {
      return true;
    }
    User user = getUser(getActiveUsername());
    return user != null && user.isAdmin();
  }

  @Override
  public boolean isAnonymous() {
    return ANONYMOUS.equals(getActiveUsername());
  }

  @Override
  public void becomeAdmin() {
    this.setActiveUser(getAdminUserName());
  }

  @Override
  public boolean isOidcEnabled() {
    return this.getSettings().containsKey(IS_OIDC_ENABLED)
        && Boolean.parseBoolean(this.getSettings().get(IS_OIDC_ENABLED));
  }

  @Override
  public boolean hasSchema(String name) {
    return getSchema(name) != null;
  }

  @Override
  public void saveUser(User user) {
    if (!isAdmin() && !user.getUsername().equals(getActiveUsername())) {
      throw new MolgenisException("Cannot save changes for user " + user + ": permission denied");
    }
    saveUserMetadata(getJooq(), user);
  }

  @Override
  public User getUser(Username username) {
    if (hasUser(username)) {
      User user = loadUserMetadata(this, username);
      // might not yet have any metadata saved
      return user != null ? user : new User(this, username);
    }
    return null;
  }

  @Override
  public Database setBindings(Map<String, Supplier<Object>> bindings) {
    this.javaScriptBindings = bindings;
    return this;
  }

  @Override
  public Map<String, Supplier<Object>> getJavaScriptBindings() {
    return javaScriptBindings;
  }

  public void addTableListener(TableListener tableListener) {
    this.tableListeners.add(tableListener);
  }

  public TableListener getTableListener(String schemaName, String tableName) {
    Optional<TableListener> result =
        tableListeners.stream()
            .filter(
                tableListener ->
                    tableListener.getTableName().equals(tableName)
                        && tableListener.getSchemaName().equals(schemaName))
            .findFirst();
    if (result.isPresent()) {
      return result.get();
    }
    return null;
  }

  @Override
  public List<LastUpdate> getLastUpdated() {
    return ChangeLogExecutor.executeLastUpdates(jooq);
  }

  @Override
  public List<Member> loadUserRoles() {
    List<Member> members = new ArrayList<>();
    String roleFilter = MG_ROLE_PREFIX;
    String userFilter = MG_USER_PREFIX;
    List<Record> allRoles =
        jooq.fetch(
            "select distinct m.rolname as member, r.rolname as role"
                + " from pg_catalog.pg_auth_members am "
                + " join pg_catalog.pg_roles m on (m.oid = am.member)"
                + "join pg_catalog.pg_roles r on (r.oid = am.roleid)"
                + "where r.rolname LIKE {0} and m.rolname LIKE {1}",
            roleFilter + "%", userFilter + "%");

    for (Record userRecord : allRoles) {
      String memberName =
          userRecord.getValue("member", String.class).substring(userFilter.length());
      String roleName = userRecord.getValue("role", String.class).substring(roleFilter.length());
      members.add(new Member(new Username(memberName), roleName));
    }
    return members;
  }

  @Override
  public void revokeRoles(Username username, List<Map<String, String>> members) {
    SqlRoleManager roleManager = getRoleManager();
    members.forEach(
        member ->
            roleManager.removeMembers(
                existingSchemaName(member.get("schemaId")),
                List.of(new Member(username, member.get(ROLE)))));
    listener.onSchemaChange();
  }

  public SqlRoleManager getRoleManager() {
    return new SqlRoleManager(this);
  }

  @Override
  public void updateRoles(Username username, List<Map<String, String>> members) {
    SqlRoleManager roleManager = getRoleManager();
    members.forEach(
        member ->
            roleManager.addMember(
                existingSchemaName(member.get("schemaId")),
                new Member(username, member.get(ROLE))));
    listener.onSchemaChange();
  }

  private String existingSchemaName(String schemaName) {
    if (schemaName == null || !getSchemaNames().contains(schemaName)) {
      throw new MolgenisException("Schema '" + schemaName + "' does not exist");
    }
    return schemaName;
  }
}
