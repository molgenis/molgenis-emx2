package org.molgenis.emx2.web;

import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.web.MolgenisWebservice.oidcController;
import static org.pac4j.core.util.Pac4jConstants.USERNAME;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.javalin.http.Context;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import org.molgenis.emx2.*;
import org.molgenis.emx2.graphql.GraphqlExecutor;
import org.molgenis.emx2.sql.JWTgenerator;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.tasks.ScriptTableListener;
import org.molgenis.emx2.utils.EnvironmentProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ApplicationCachePerUser {
  private static final long DEFAULT_APP_CACHE_SIZE = 10_000;
  public static final Integer APP_CACHE_DURATION =
      (Integer)
          EnvironmentProperty.getParameter(
              org.molgenis.emx2.Constants.MOLGENIS_APP_CACHE_DURATION, 5, INT);

  public static final Long APP_DB_CACHE_SIZE =
      (Long)
          EnvironmentProperty.getParameter(
              org.molgenis.emx2.Constants.MOLGENIS_APP_DB_CACHE_SIZE, DEFAULT_APP_CACHE_SIZE, LONG);

  public static final Long APP_SCHEMA_CACHE_SIZE =
      (Long)
          EnvironmentProperty.getParameter(
              org.molgenis.emx2.Constants.MOLGENIS_APP_SCHEMA_CACHE_SIZE,
              DEFAULT_APP_CACHE_SIZE,
              LONG);

  public static final Long APP_GQL_DB_CACHE_SIZE =
      (Long)
          EnvironmentProperty.getParameter(
              org.molgenis.emx2.Constants.MOLGENIS_APP_GQL_DB_CACHE_SIZE,
              DEFAULT_APP_CACHE_SIZE,
              LONG);

  public static final Long APP_GQL_SCHEMA_CACHE_SIZE =
      (Long)
          EnvironmentProperty.getParameter(
              org.molgenis.emx2.Constants.MOLGENIS_APP_GQL_SCHEMA_CACHE_SIZE,
              DEFAULT_APP_CACHE_SIZE,
              LONG);

  private record UserKey(Username userName) {
    public UserKey {
      if (userName == null) {
        throw new IllegalArgumentException("userName cannot be null");
      }
    }
  }

  private record UserSchemaKey(UserKey userKey, String schemaName) {
    public UserSchemaKey {
      if (schemaName == null || schemaName.isEmpty()) {
        throw new IllegalArgumentException("schemaName cannot be null or empty");
      }
    }
  }

  private static final Logger logger = LoggerFactory.getLogger(ApplicationCachePerUser.class);

  private final Cache<UserKey, Database> databaseCache;
  private final Cache<UserSchemaKey, Schema> schemaCache;
  private final Cache<UserKey, GraphqlExecutor> graphqlDatabaseCache;
  private final Cache<UserSchemaKey, GraphqlExecutor> graphqlSchemaCache;
  private final SqlDatabase tokenDatabase = new SqlDatabase(false);
  private static final ApplicationCachePerUser INSTANCE = new ApplicationCachePerUser();

  private ApplicationCachePerUser() {
    databaseCache =
        Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(APP_CACHE_DURATION))
            .maximumSize(APP_DB_CACHE_SIZE)
            .build();
    schemaCache =
        Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(APP_CACHE_DURATION))
            .maximumSize(APP_SCHEMA_CACHE_SIZE)
            .build();
    graphqlDatabaseCache =
        Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(APP_CACHE_DURATION))
            .maximumSize(APP_GQL_DB_CACHE_SIZE)
            .build();
    graphqlSchemaCache =
        Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(APP_CACHE_DURATION))
            .maximumSize(APP_GQL_SCHEMA_CACHE_SIZE)
            .build();
  }

  public static ApplicationCachePerUser getInstance() {
    return INSTANCE;
  }

  public Database getDatabaseForUser(Context ctx) {
    UserKey key = getUserKey(ctx);
    return getDatabaseForUser(key);
  }

  public Database getDatabaseForUser(Username username) {
    return getDatabaseForUser(new UserKey(username));
  }

  public Database getDatabaseForUser(UserKey key) {
    return databaseCache.get(
        key,
        userKey -> {
          logger.info("create database cache for user {}", key);
          SqlDatabase database = new SqlDatabase(false);
          if (!database.hasUser(userKey.userName)
              || !database.getUser(userKey.userName).getEnabled()) {
            throw new MolgenisException(
                "User " + userKey.userName + " does not exist or has been disabled");
          }
          database.setActiveUser(userKey.userName);
          database.addTableListener(new ScriptTableListener(TaskApi.taskSchedulerService));
          database.setBindings(JavaScriptBindings.getBindingsForUser(userKey.userName()));
          database.setListener(
              new DatabaseListener() {

                @Override
                public void onUserChange() {
                  // should never happen anymore
                  logger.error("user changed, that should never happen");
                  clearAllCaches();
                }

                @Override
                public void onSchemaChange() {
                  // just to make sure we now clear all caches
                  // we can make it smarter to only invalidate per schema
                  // nb this only fires after commit of schema changes, not of row updates
                  clearAllCaches();
                }
              });

          return database;
        });
  }

  public Schema getSchemaForUser(String schemaName, Username username) {
    return getSchemaForUser(schemaName, new UserKey(username));
  }

  public Schema getSchemaForUser(String schemaName, UserKey userKey) {
    UserSchemaKey key = new UserSchemaKey(userKey, schemaName);
    return schemaCache.get(
        key,
        k -> {
          logger.info("create schema '{}' cache for user {}", schemaName, userKey.userName());
          return getDatabaseForUser(userKey).getSchema(schemaName);
        });
  }

  public Schema getSchemaForUser(String schemaName, Context ctx) {
    UserKey userKey = getUserKey(ctx);
    return getSchemaForUser(schemaName, userKey);
  }

  public GraphqlExecutor getDatabaseGraphqlForUser(Context ctx) {
    return graphqlDatabaseCache.get(
        getUserKey(ctx),
        k -> {
          logger.info("create graphqlDatabaseApi cache for user {}", getUserKey(ctx));
          return new GraphqlExecutor(getDatabaseForUser(ctx), TaskApi.taskService);
        });
  }

  public GraphqlExecutor getSchemaGraphqlForUser(String schemaName, Username username) {
    UserKey userKey = new UserKey(username);
    return getSchemaGraphqlForUser(schemaName, userKey);
  }

  public GraphqlExecutor getSchemaGraphqlForUser(String schemaName, Context ctx) {
    UserKey userKey = getUserKey(ctx);
    return getSchemaGraphqlForUser(schemaName, userKey);
  }

  public GraphqlExecutor getSchemaGraphqlForUser(String schemaName, UserKey userKey) {
    return graphqlSchemaCache.get(
        new UserSchemaKey(userKey, schemaName),
        k -> {
          logger.info("create graphqlSchemaApi '{}' cache for user {}", schemaName, userKey);
          Schema schema = getSchemaForUser(schemaName, userKey);
          return new GraphqlExecutor(schema, TaskApi.taskService);
        });
  }

  private UserKey getUserKey(Context ctx) {
    HttpServletRequest request = ctx.req();

    // check if we are in a session
    HttpSession session = ctx.req().getSession(false);
    if (session != null) {
      String username = (String) session.getAttribute(USERNAME);
      logger.info("found a session for user {}", username);
      if (username != null && !username.isBlank()) {
        return new UserKey(new Username(username));
      }
    }

    // check if we have a token using local admin database
    String authTokenKey = findUsedAuthTokenKey(request);
    if (authTokenKey != null) {
      return new UserKey(
          JWTgenerator.getUserFromToken(tokenDatabase, request.getHeader(authTokenKey)));
    }

    String bearerToken = findBearerToken(request);
    if (bearerToken != null) {
      return new UserKey(
          JWTgenerator.findUserFromToken(tokenDatabase, bearerToken).orElse(SqlDatabase.ANONYMOUS));
    }

    // default user
    return new UserKey(SqlDatabase.ANONYMOUS);
  }

  private static String findBearerToken(HttpServletRequest request) {
    String header = request.getHeader(Constants.AUTHORIZATION);
    int prefixLength = Constants.BEARER_PREFIX.length();
    if (header != null && header.regionMatches(true, 0, Constants.BEARER_PREFIX, 0, prefixLength)) {
      return header.substring(prefixLength).trim();
    }
    return null;
  }

  public String findUsedAuthTokenKey(HttpServletRequest request) {
    for (String authTokenKey : Constants.MOLGENIS_TOKEN) {
      if (request.getHeader(authTokenKey) != null) {
        return authTokenKey;
      }
    }
    return null;
  }

  /**
   * this method is used to reset cache of all sessions, necessary when for example metadata changes
   */
  public void clearAllCaches() {
    oidcController.reloadConfig();
    databaseCache.invalidateAll();
    schemaCache.invalidateAll();
    graphqlSchemaCache.invalidateAll();
    graphqlDatabaseCache.invalidateAll();
    logger.info("cleared all caches");
  }
}
