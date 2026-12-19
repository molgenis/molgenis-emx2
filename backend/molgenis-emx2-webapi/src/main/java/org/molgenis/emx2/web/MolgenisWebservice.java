package org.molgenis.emx2.web;

import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.json.JsonExceptionMapper.molgenisExceptionToJson;
import static org.molgenis.emx2.web.Constants.*;
import static org.molgenis.emx2.web.Constants.TABLE;
import static org.molgenis.emx2.web.util.EncodingHelpers.encodePathSegment;

import com.fasterxml.jackson.databind.SerializationFeature;
import io.javalin.Javalin;
import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.HttpResponseException;
import io.javalin.json.JavalinJackson;
import io.prometheus.metrics.instrumentation.jvm.JvmMetrics;
import io.swagger.util.Yaml;
import io.swagger.v3.oas.models.OpenAPI;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.util.*;
import org.eclipse.jetty.http.HttpCookie;
import org.eclipse.jetty.servlet.FilterHolder;
import org.molgenis.emx2.*;
import org.molgenis.emx2.json.JsonUtil;
import org.molgenis.emx2.utils.BasePath;
import org.molgenis.emx2.utils.EnvironmentProperty;
import org.molgenis.emx2.utils.URIUtils;
import org.molgenis.emx2.web.controllers.MetricsController;
import org.molgenis.emx2.web.controllers.OIDCController;
import org.molgenis.emx2.web.matomo.MatomoTrackingService;
import org.molgenis.emx2.web.util.SchemaMenu;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MolgenisWebservice {

  public static final String SCHEMA = "schema";
  public static final long MAX_REQUEST_SIZE = 10_000_000L;

  static final String TEMPFILES_DELETE_ON_EXIT = "tempfiles-delete-on-exit";
  static final Logger logger = LoggerFactory.getLogger(MolgenisWebservice.class);

  public static final String NUXT_OIDC_LOGOUT_PATH =
      "oidc-login"; // in nuxt '_' indicates a dynamic route
  private static final String ROBOTS_TXT = "robots.txt";
  private static final String USER_AGENT_ALLOW = "User-agent: *\nAllow: /";

  private static final ApplicationCachePerUser APPLICATION_CACHE =
      ApplicationCachePerUser.getInstance();
  public static final OIDCController oidcController = new OIDCController();

  private final Javalin app;
  private final boolean hostUrlFromEnvironment;
  static URL hostUrl;

  public MolgenisWebservice() {
    app =
        Javalin.create(
            config -> {
              config.http.maxRequestSize = MAX_REQUEST_SIZE; // Javalin limit
              config.router.ignoreTrailingSlashes = true;
              config.router.treatMultipleSlashesAsSingleSlash = true;
              String basePath = BasePath.get();
              if (!basePath.isEmpty()) {
                config.router.contextPath = basePath;
              }
              config.jsonMapper(
                  new JavalinJackson()
                      .updateMapper(mapper -> mapper.registerModule(JsonUtil.getJooqJsonModule())));
              config.jetty.modifyServletContextHandler(
                  context -> {
                    context.setMaxFormContentSize(Math.toIntExact(MAX_REQUEST_SIZE)); // Jetty limit
                    // keep the session cookie off cross-site posts (CSRF)
                    context.getSessionHandler().setSameSite(HttpCookie.SameSite.LAX);
                    if (!basePath.isEmpty()) {
                      context.setAllowNullPathInfo(true);
                      context.addFilter(
                          new FilterHolder(redirectBasePathToSlash(basePath)),
                          "/*",
                          EnumSet.of(DispatcherType.REQUEST));
                    }
                  });
            });

    hostUrlFromEnvironment = setServiceUrl();
  }

  public void start(int port) {
    app.start(port);

    if (!hostUrlFromEnvironment) {
      try {
        hostUrl = new URL(URIUtils.extractHost(app.jettyServer().server().getURI()));
      } catch (Exception ignored) {
        // should we handle this?
      }
    }

    addMatomoHandlerIfEnabled();

    if (MetricsController.METRICS_ENABLED) {
      logger.info("Enabling metrics endpoint /{}", MetricsController.METRICS_PATH);
      JvmMetrics.builder().register();
      MetricsController metricsController = new MetricsController();
      app.get("/" + MetricsController.METRICS_PATH, metricsController::handleRequest);
    }

    app.before(CsrfFilter::check);

    MessageApi.create(app);

    app.get("/" + OIDC_CALLBACK_PATH, MolgenisWebservice::handleLoginCallback);
    app.get("/" + OIDC_LOGIN_PATH, oidcController::handleLoginRequest);
    app.get("/" + NUXT_OIDC_LOGOUT_PATH, oidcController::handleLoginRequest);
    app.get("/" + ROBOTS_TXT, MolgenisWebservice::robotsDotTxt);

    app.get(
        "/",
        ctx -> {
          // check for setting
          String landingPagePath =
              APPLICATION_CACHE.getDatabaseForUser(ctx).getSetting(LANDING_PAGE);
          if (landingPagePath != null) {
            ctx.redirect(landingPagePath);
          } else {
            ctx.redirect(BasePath.get() + "/apps/central/");
          }
        });

    app.get(
        "/api",
        ctx -> {
          ctx.contentType("text/html");
          ctx.result("Welcome to MOLGENIS EMX2 POC <br/>" + listSchemas(ctx));
        });

    // documentation operations
    app.get("/api/openapi", ctx -> ctx.result(listSchemas(ctx)));
    // docs per schema
    app.get("/{schema}/api/openapi", OpenApiUiFactory::getOpenApiUserInterface);
    app.get("/{schema}/api/openapi.yaml", MolgenisWebservice::openApiYaml);
    app.get(
        "/{schema}/api",
        ctx -> ctx.result("Welcome to schema api. Check <a href=\"api/openapi\">openapi</a>"));

    SiteMapService.create(app);
    CsvApi.create(app);
    ZipApi.create(app);
    ExcelApi.create(app);
    JsonApi.create(app);
    FileApi.create(app);
    JsonYamlApi.create(app);
    JsonRowsApi.create(app);
    TaskApi.create(app);
    GraphqlApi.createGraphqlService(app);
    RDFApi.create(app);
    BeaconApi.create(app);
    CafeVariomeApi.create(app);
    BootstrapThemeService.create(app);
    ProfilesApi.create(app);
    AnalyticsApi.create(app);

    app.get("/{schema}", MolgenisWebservice::redirectSchemaToFirstMenuItem);
    app.get("/{schema}/", MolgenisWebservice::redirectSchemaToFirstMenuItem);
    app.get("/{schema}/index", MolgenisWebservice::redirectSchemaToFirstMenuItem);

    // greedy proxy stuff, always put last!
    StaticFileMapper.create(app);

    // schema members operations

    // handling of EMX2 exceptions
    app.exception(
        Exception.class,
        (e, ctx) -> {
          logger.error(e.getMessage(), e);
          ctx.status(400);
          ctx.json(molgenisExceptionToJson(e));
        });

    // handling of Javalin exceptions
    // Override default behavior for more consistency with EMX2 exceptions.
    // See also: https://javalin.io/documentation#default-responses
    app.exception(
        HttpResponseException.class,
        (e, ctx) -> {
          ctx.contentType(ContentType.JSON);
          ctx.status(e.getStatus());
          ctx.json(molgenisExceptionToJson(e));
        });
  }

  private static Filter redirectBasePathToSlash(String basePath) {
    String relativeLocation = basePath.substring(basePath.lastIndexOf('/') + 1) + "/";
    return (request, response, chain) -> {
      if (basePath.equals(((HttpServletRequest) request).getRequestURI())) {
        HttpServletResponse httpResponse = (HttpServletResponse) response;
        httpResponse.setStatus(HttpServletResponse.SC_FOUND);
        httpResponse.setHeader("Location", relativeLocation);
      } else {
        chain.doFilter(request, response);
      }
    };
  }

  private static boolean setServiceUrl() {
    String serviceUrlParameter = null;
    try {
      serviceUrlParameter =
          (String) EnvironmentProperty.getParameter(MOLGENIS_SERVICE_URL, null, ColumnType.STRING);

      if (serviceUrlParameter == null || serviceUrlParameter.isBlank()) {
        return false;
      }

      URI uri = new URI(serviceUrlParameter);

      if (uri.getScheme() != null && uri.getHost() != null) {
        hostUrl = uri.toURL();
        logger.info("Using provided service URL: {}", serviceUrlParameter);
        return true;
      }

      logger.warn(
          "Ignoring MOLGENIS_SERVICE_URL '{}': it has no scheme and host, so EMX2 runs at the root",
          serviceUrlParameter);
      return false;
    } catch (Exception e) {
      throw new MolgenisException(
          "Invalid MOLGENIS_SERVICE_URL '%s': must include scheme and host"
              .formatted(serviceUrlParameter));
    }
  }

  public void stop() {
    app.stop();
  }

  public int getPort() {
    return app.port();
  }

  private void addMatomoHandlerIfEnabled() {
    String matomoUrl =
        (String) EnvironmentProperty.getParameter(MATOMO_URL_ENV, null, ColumnType.STRING);
    if (matomoUrl != null) {
      app.before(MatomoTrackingService.fromEnvironment(hostUrl.toString())::track);
    }
  }

  private static void handleLoginCallback(Context ctx) {
    oidcController.handleLoginCallback(ctx);
  }

  private static void robotsDotTxt(Context ctx) {
    ctx.contentType("text/plain;charset=UTF-8");
    ctx.result(USER_AGENT_ALLOW);
  }

  private static void redirectSchemaToFirstMenuItem(Context ctx) {
    try {
      Schema schema = getSchema(ctx);
      if (schema == null) {
        throw new MolgenisException("Cannot redirectSchemaToFirstMenuItem, schema is null");
      }
      Username currentUser = new MolgenisSessionHandler(ctx.req()).getCurrentUser();
      String role = schema.getRoleForActiveUser();

      SchemaMenu schemaMenu = SchemaMenu.fromSchema(schema);
      if (schemaMenu.isEmpty()) {
        ctx.redirect(BasePath.get() + "/" + encodePathSegment(ctx.pathParam(SCHEMA)) + "/tables");
        return;
      }

      SchemaMenu menuForRole;
      if (ANONYMOUS_USER.equals(currentUser)) {
        menuForRole = schemaMenu.menuForAnonymousAndRole(role);
      } else {
        menuForRole = schemaMenu.menuForRole(role);
      }

      if (menuForRole.isEmpty()) {
        logger.warn("No menu available for current user");
        boolean userHasAnyRole =
            schema.getMembers().stream().anyMatch(m -> m.getUsername().equals(currentUser));
        if (userHasAnyRole) {
          ctx.redirect(BasePath.get() + "/" + encodePathSegment(ctx.pathParam(SCHEMA)) + "/tables");
        } else {
          ctx.redirect(BasePath.get() + "/");
        }
        return;
      }

      String location =
          BasePath.get()
              + "/"
              + encodePathSegment(ctx.pathParam(SCHEMA))
              + "/"
              + menuForRole.items().getFirst().href().replace("../", "");
      ctx.redirect(location);
    } catch (Exception e) {
      logger.debug(e.getMessage());
      ctx.redirect(BasePath.get() + "/");
    }
  }

  private static String listSchemas(Context ctx) {
    StringBuilder result = new StringBuilder();
    result.append("Schema independent API:");
    result.append(
        "graphql: <a href=\"/api/graphql/\">/api/graphql    </a> <a href=\"/api/playground.html?schema=/api/graphql\">playground</a>");

    result.append("<p/>Schema APIs:<ul>");
    for (String name : APPLICATION_CACHE.getDatabaseForUser(ctx).getSchemaNames()) {
      result.append("<li>").append(name);
      result.append(" <a href=\"/" + name + "/api/openapi\">openapi</a>");
      result.append(
          " graphql: <a href=\"/"
              + name
              + "/graphql\">endpoint</a> <a href=\"/api/playground.html?schema=/"
              + name
              + "/graphql\">playground</a>");
      result.append("</li>");
    }
    result.append("</ul>");
    result.append("Version: " + Version.getVersion());
    return result.toString();
  }

  private static void openApiYaml(Context ctx) throws IOException {
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema is null");
    }
    OpenAPI api = OpenApiYamlGenerator.createOpenApi(schema.getMetadata());
    ctx.status(200);
    ctx.contentType(ACCEPT_YAML);
    ctx.result(
        Yaml.mapper()
            .configure(SerializationFeature.WRITE_ENUMS_USING_TO_STRING, true)
            .writeValueAsString(api));
  }

  /**
   * Get the table specified in the request parameter "table".
   *
   * @param ctx the request
   * @return the table object corresponding to the table id. Never null.
   * @throws MolgenisException if the table or the schema is not found or accessible.
   */
  public static Table getTableByIdOrName(Context ctx) {
    return getTableByIdOrName(ctx, ctx.pathParam(TABLE));
  }

  /**
   * Get the table by its id.
   *
   * @param ctx the request
   * @return the table object corresponding to the table id or name. Never null.
   * @throws MolgenisException if the schema is not found or accessible.
   */
  public static Table getTableByIdOrName(Context ctx, String tableName) {
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema " + ctx.pathParam(SCHEMA) + " unknown");
    }
    Table table = schema.getTableByNameOrIdCaseInsensitive(tableName);
    if (table == null) {
      throw new MolgenisException("Table " + tableName + " unknown");
    }
    return table;
  }

  public static String sanitize(String string) {
    if (string != null) {
      return string.replaceAll("[\n|\r|\t]", "_");
    } else {
      return null;
    }
  }

  public static Schema getSchema(Context ctx) {
    String schemaName = ctx.pathParamMap().get(SCHEMA);
    if (schemaName == null) {
      return null;
    }
    return APPLICATION_CACHE.getSchemaForUser(sanitize(schemaName), ctx);
  }

  public static Collection<String> getSchemaNames(Context ctx) {
    return APPLICATION_CACHE.getDatabaseForUser(ctx).getSchemaNames();
  }
}
