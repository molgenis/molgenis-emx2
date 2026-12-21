package org.molgenis.emx2.web;

import static org.apache.http.HttpHeaders.AUTHORIZATION;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.web.Constants.ACCEPT_FORM_URL_ENC;
import static org.molgenis.emx2.web.Constants.CONTENT_TYPE;
import static org.molgenis.emx2.web.MolgenisWebservice.SCHEMA;
import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;
import static org.molgenis.emx2.web.MolgenisWebservice.sanitize;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.UnauthorizedResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.cafevariome.QueryRecord;
import org.molgenis.emx2.utils.EnvironmentProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CafeVariomeApi {
  private static final Logger logger = LoggerFactory.getLogger(CafeVariomeApi.class);

  private static final String DEFAULT_CLIENT_ID = "MolgenisAuth";
  private static final String DEFAULT_INTROSPECT_URI =
      "https://auth1.molgenis.net/realms/Cafe-Variome/protocol/openid-connect/token/introspect";
  private static final String BEARER_PREFIX = "Bearer ";
  private static final String KEYCLOAK_USER = "cafeVariomeKeycloakUser";
  public static final ApplicationCachePerUser APPLICATION_CACHE =
      ApplicationCachePerUser.getInstance();

  private CafeVariomeApi() {
    // no instances
  }

  public static void create(Javalin app) {
    app.before(
        "/{schema}/api/cafevariome/record", CafeVariomeApi::signInKeycloakUserForThisRequest);
    app.post("/{schema}/api/cafevariome/record", CafeVariomeApi::postRecord);
    app.before(
        "/{schema}/api/cafevariome/record-index", CafeVariomeApi::signInKeycloakUserForThisRequest);
    app.get("/{schema}/api/cafevariome/record-index", CafeVariomeApi::getRecordIndex);
  }

  private static void signInKeycloakUserForThisRequest(Context ctx)
      throws IOException, InterruptedException {
    Database database = APPLICATION_CACHE.getDatabaseForUser(ctx);
    if (!database.isAnonymous() || !hasKeycloakConfiguration()) {
      return;
    }
    Username user = introspect(bearerToken(ctx));
    if (!database.hasUser(user)) {
      logger.info("Add new user({}) to database", user);
      database.addUser(user);
    }
    ctx.attribute(KEYCLOAK_USER, user);
    logger.info("Sign in for user: {}", user);
  }

  private static String bearerToken(Context ctx) {
    String header = ctx.header(AUTHORIZATION);
    if (header == null
        || !header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())
        || header.substring(BEARER_PREFIX.length()).isBlank()) {
      throw new UnauthorizedResponse("Sign in with a Cafe Variome token as Authorization: Bearer");
    }
    return header.substring(BEARER_PREFIX.length()).trim();
  }

  private static Username introspect(String accessToken) throws IOException, InterruptedException {
    String formData =
        "client_id="
            + URLEncoder.encode(clientId(), StandardCharsets.UTF_8)
            + "&client_secret="
            + URLEncoder.encode(clientSecret(), StandardCharsets.UTF_8)
            + "&token="
            + URLEncoder.encode(accessToken, StandardCharsets.UTF_8);
    HttpRequest request =
        HttpRequest.newBuilder()
            .header(CONTENT_TYPE, ACCEPT_FORM_URL_ENC)
            .uri(URI.create(introspectUri()))
            .POST(HttpRequest.BodyPublishers.ofString(formData))
            .build();
    HttpResponse<String> response;
    try (HttpClient client = HttpClient.newHttpClient()) {
      response = client.send(request, HttpResponse.BodyHandlers.ofString());
    }
    if (response.statusCode() != 200) {
      logger.warn("Cafe Variome token check failed with HTTP {}", response.statusCode());
      throw new UnauthorizedResponse("Cafe Variome token could not be checked");
    }
    JsonNode body = new ObjectMapper().readTree(response.body());
    JsonNode email = body.path("email");
    if (!body.path("active").asBoolean(false) || !email.isTextual() || email.asText().isBlank()) {
      throw new UnauthorizedResponse("Cafe Variome token is not valid or has expired");
    }
    return new Username(email.asText());
  }

  private static boolean hasKeycloakConfiguration() {
    return clientSecret() != null && clientId() != null && introspectUri() != null;
  }

  private static String clientSecret() {
    return (String) EnvironmentProperty.getParameter(Constants.CV_CLIENT_SECRET, null, STRING);
  }

  private static String clientId() {
    return (String)
        EnvironmentProperty.getParameter(Constants.CV_CLIENT_ID, DEFAULT_CLIENT_ID, STRING);
  }

  private static String introspectUri() {
    return (String)
        EnvironmentProperty.getParameter(
            Constants.CV_INTROSPECT_URI, DEFAULT_INTROSPECT_URI, STRING);
  }

  private static Database databaseForRequest(Context ctx) {
    Username user = ctx.attribute(KEYCLOAK_USER);
    return user == null
        ? APPLICATION_CACHE.getDatabaseForUser(ctx)
        : APPLICATION_CACHE.getDatabaseForUser(user);
  }

  private static Schema schemaForRequest(Context ctx) {
    Username user = ctx.attribute(KEYCLOAK_USER);
    return user == null
        ? getSchema(ctx)
        : APPLICATION_CACHE.getSchemaForUser(sanitize(ctx.pathParam(SCHEMA)), user);
  }

  private static void postRecord(Context ctx) throws JsonProcessingException {
    Schema schema = schemaForRequest(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema " + ctx.pathParam(SCHEMA) + " unknown");
    }

    ctx.json(QueryRecord.post(schema, ctx.body()));
  }

  private static void getRecordIndex(Context ctx) {
    Schema schema = schemaForRequest(ctx);
    Database database = databaseForRequest(ctx);
    ctx.json(QueryRecord.getRecordIndex(database, schema));
  }
}
