package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.FILE;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.Constants.MATOMO_URL_ENV;
import static org.molgenis.emx2.Constants.MOLGENIS_METRICS_ENABLED;
import static org.molgenis.emx2.Constants.MOLGENIS_OIDC_CALLBACK_URL;
import static org.molgenis.emx2.Constants.MOLGENIS_OIDC_CLIENT_ID;
import static org.molgenis.emx2.Constants.MOLGENIS_OIDC_CLIENT_SECRET;
import static org.molgenis.emx2.Constants.MOLGENIS_OIDC_DISCOVERY_URI;
import static org.molgenis.emx2.Constants.MOLGENIS_SERVICE_URL;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.BinaryFileWrapper;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.rdf.RdfUtils;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

@ExtendWith(SystemStubsExtension.class)
class BasePathUrlsTest {

  private static final String BASE = "/a/b";
  private static final String SERVICE_URL = "https://example.org" + BASE;
  private static final String SCHEMA_NAME = BasePathUrlsTest.class.getSimpleName() + "Schema";
  private static final String BEACON_SCHEMA_NAME = SCHEMA_NAME + "Beacon";
  private static final String FILES = "Files";
  private static final String BIG = "Big";
  private static final String SCRIPT = BasePathUrlsTest.class.getSimpleName() + "Script";
  private static final String FILE_URL_PATH = "/" + SCHEMA_NAME + "/api/file/" + FILES + "/doc/";
  private static final String SIGNIN_ADMIN =
      "{\"query\":\"mutation{signin(email:\\\"admin\\\",password:\\\"admin\\\"){message}}\"}";
  private static final String FILES_QUERY = "{\"query\":\"{Files{id doc{url}}}\"}";
  private static final String CHAT_BOT = "ChatGPT-User";
  private static final String CALLBACK = "/_callback";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @SystemStub
  private static EnvironmentVariables env =
      new EnvironmentVariables(MOLGENIS_METRICS_ENABLED, Boolean.TRUE.toString());

  private static final List<URI> matomoRequests = Collections.synchronizedList(new ArrayList<>());

  private static HttpServer matomo;
  private static MolgenisWebservice service;
  private static MolgenisWebservice rootService;
  private static URL hostUrlBefore;

  @BeforeAll
  static void startServers() throws IOException {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropCreateSchema(SCHEMA_NAME);
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.addMember(new Username("anonymous"), "Viewer");
    schema.getMetadata().setSetting(RdfUtils.SETTING_RDF_CONFIG, "generator: EMX2");
    schema.create(table(FILES, column("id").setPkey(), column("doc").setType(FILE)));
    Table files = schema.getTable(FILES);
    files.insert(
        row("id", "f1", "doc", new BinaryFileWrapper("text/plain", "a.txt", "hello".getBytes())),
        row("id", "f2", "doc", new BinaryFileWrapper("text/plain", "b.txt", "world".getBytes())));
    schema.create(table(BIG, column("id").setPkey()));
    schema
        .getTable(BIG)
        .insert(IntStream.rangeClosed(0, 1000).mapToObj(i -> row("id", "b" + i)).toList());
    database.dropCreateSchema(BEACON_SCHEMA_NAME);
    Schema beacon = database.getSchema(BEACON_SCHEMA_NAME);
    beacon.addMember(new Username("anonymous"), "Viewer");
    beacon.create(
        table("Resources", column("id").setPkey()),
        table(
            "Datasets",
            column("id").setPkey(),
            column("resource").setType(REF).setRefTable("Resources")));
    beacon.getTable("Resources").insert(row("id", "r1"));
    beacon.getTable("Datasets").insert(row("id", "d1", "resource", "r1"));
    database
        .getSchema(SYSTEM_SCHEMA)
        .getTable("Scripts")
        .save(row("name", SCRIPT, "type", "bash", "script", "echo hello"));

    matomo = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    matomo.createContext(
        "/matomo.php",
        exchange -> {
          matomoRequests.add(exchange.getRequestURI());
          exchange.sendResponseHeaders(204, -1);
          exchange.close();
        });
    matomo.start();

    hostUrlBefore = MolgenisWebservice.hostUrl;
    env.set(MOLGENIS_SERVICE_URL, "");
    rootService = new MolgenisWebservice();
    rootService.start(0);
    env.set(MOLGENIS_SERVICE_URL, SERVICE_URL);
    env.set(MATOMO_URL_ENV, "http://localhost:" + matomo.getAddress().getPort());
    service = new MolgenisWebservice();
    service.start(0);
    env.remove(MATOMO_URL_ENV);
  }

  @AfterAll
  static void stop() {
    service.stop();
    rootService.stop();
    matomo.stop(0);
    MolgenisWebservice.hostUrl = hostUrlBefore;
    env.remove(MOLGENIS_SERVICE_URL);
    MolgenisWebservice.oidcController.reloadConfig();
  }

  private static RequestSpecification http(int port) {
    return given().baseUri("http://localhost").port(port).redirects().follow(false);
  }

  private static RequestSpecification http() {
    return http(service.getPort());
  }

  private static RequestSpecification root() {
    return http(rootService.getPort());
  }

  private static String adminSession() {
    return http().body(SIGNIN_ADMIN).post(BASE + "/api/graphql").sessionId();
  }

  @Test
  void fileUrlHoldsThePathOnceInGraphqlAndServesTheFile() throws IOException {
    Response response = http().body(FILES_QUERY).post(BASE + "/" + SCHEMA_NAME + "/graphql");
    String url = MAPPER.readTree(response.asString()).at("/data/Files/0/doc/url").asText();
    assertTrue(url.startsWith(BASE + FILE_URL_PATH), url);
    assertFalse(url.contains(BASE + BASE), url);
    assertEquals(200, http().get(url).statusCode());
    assertEquals("hello", http().get(url).asString());
  }

  @Test
  void fileUrlIsTheSameInJsonOutputAndStaysRootedAtTheRoot() throws IOException {
    JsonNode rows =
        MAPPER.readTree(http().get(BASE + "/" + SCHEMA_NAME + "/api/json/" + FILES).asString());
    assertTrue(rows.at("/0/doc/url").asText().startsWith(BASE + FILE_URL_PATH), rows.toString());
    String rootUrl;
    try {
      env.set(MOLGENIS_SERVICE_URL, "");
      rootUrl =
          MAPPER
              .readTree(root().body(FILES_QUERY).post("/" + SCHEMA_NAME + "/graphql").asString())
              .at("/data/Files/0/doc/url")
              .asText();
    } finally {
      env.set(MOLGENIS_SERVICE_URL, SERVICE_URL);
    }
    assertTrue(rootUrl.startsWith(FILE_URL_PATH), rootUrl);
  }

  @Test
  void rdfFileIriHoldsThePathOnce() {
    String turtle = http().get(BASE + "/" + SCHEMA_NAME + "/api/ttl/" + FILES).asString();
    String expected = "http://localhost:" + service.getPort() + BASE + FILE_URL_PATH;
    assertTrue(turtle.contains(expected), turtle);
    assertFalse(turtle.contains(BASE + BASE), turtle);
  }

  @Test
  void jsonNextLinkStaysUnderThePath() {
    String path = "/" + SCHEMA_NAME + "/api/json/" + FILES;
    assertTrue(http().get(BASE + path + "?limit=1").header("Link").startsWith("<" + BASE + path));
    assertTrue(root().get(path + "?limit=1").header("Link").startsWith("<" + path));
  }

  @Test
  void nextLinkOfTheWholeSchemaStaysUnderThePath() {
    String schemaPath = "/" + SCHEMA_NAME + "/api/json/";
    String underPath = http().get(BASE + schemaPath + "_data").header("Link");
    assertTrue(underPath.startsWith("<" + BASE + schemaPath + BIG + "?"), underPath);
    String atRoot = root().get(schemaPath + "_data").header("Link");
    assertTrue(atRoot.startsWith("<" + schemaPath + BIG + "?"), atRoot);
  }

  @Test
  void importTaskReferenceStaysUnderThePath() {
    Response response =
        http()
            .sessionId(adminSession())
            .header("fileName", BIG)
            .body("id\nb1\n")
            .post(BASE + "/" + SCHEMA_NAME + "/api/csv?async=true");
    JsonNode reference = parse(response.asString());
    assertEquals(
        BASE + "/" + SCHEMA_NAME + "/api/tasks/" + reference.get("id").asText(),
        reference.get("url").asText());
  }

  @Test
  void beaconMapHoldsThePathAndAtTheRootStaysTheSame() {
    String host = "http://localhost:" + service.getPort();
    String underPath = http().get(BASE + "/api/beacon/map").asString();
    assertTrue(underPath.contains(host + BASE + "/api/beacon/"), underPath);
    String rootHost = "http://localhost:" + rootService.getPort();
    String atRoot = root().get("/api/beacon/map").asString();
    assertTrue(atRoot.contains(rootHost + "/api/beacon/"), atRoot);
    assertFalse(atRoot.contains(BASE), atRoot);
  }

  @Test
  void beaconDatasetExternalUrlHoldsThePathAndAtTheRootStaysTheSame() throws IOException {
    String path = "/" + BEACON_SCHEMA_NAME + "/api/beacon/datasets";
    String tail = "/api/fdp/dataset/" + BEACON_SCHEMA_NAME + "/r1";
    assertEquals(
        "http://localhost:" + service.getPort() + BASE + tail,
        externalUrl(http().get(BASE + path)));
    assertEquals("http://localhost:" + rootService.getPort() + tail, externalUrl(root().get(path)));
  }

  private static String externalUrl(Response response) throws IOException {
    return MAPPER.readTree(response.asString()).at("/response/collections/0/externalUrl").asText();
  }

  @Test
  void openApiServersHoldThePathAndTheRootHasNone() {
    String underPath = http().get(BASE + "/" + SCHEMA_NAME + "/api/openapi.yaml").asString();
    assertTrue(underPath.contains("servers:"), underPath);
    assertTrue(underPath.contains("url: \"" + BASE + "\""), underPath);
    String atRoot = root().get("/" + SCHEMA_NAME + "/api/openapi.yaml").asString();
    assertFalse(atRoot.contains("servers:"), atRoot);
  }

  @Test
  void apiIndexLinksStayUnderThePath() {
    String underPath = http().get(BASE + "/api/openapi").asString();
    assertTrue(underPath.contains("href=\"" + BASE + "/api/graphql/\""), underPath);
    assertTrue(underPath.contains("href=\"" + BASE + "/" + SCHEMA_NAME + "/api/openapi\""));
    assertTrue(underPath.contains("schema=" + BASE + "/api/graphql"), underPath);
    String atRoot = root().get("/api/openapi").asString();
    assertTrue(atRoot.contains("href=\"/api/graphql/\""), atRoot);
    assertTrue(atRoot.contains("href=\"/" + SCHEMA_NAME + "/api/openapi\""), atRoot);
    assertFalse(atRoot.contains(BASE), atRoot);
  }

  @Test
  void taskReferenceAndScriptTaskServerUrlStayUnderThePath() {
    String session = adminSession();
    Response response = http().sessionId(session).body("{}").post(BASE + "/api/scripts/" + SCRIPT);
    JsonNode reference = parse(response.asString());
    assertEquals(
        BASE + "/api/tasks/" + reference.get("id").asText(), reference.get("url").asText());
    assertEquals(
        SERVICE_URL, TaskApi.taskService.getScript(SCRIPT).getServerUrl().toExternalForm());
  }

  private static JsonNode parse(String json) {
    try {
      return MAPPER.readTree(json);
    } catch (IOException e) {
      throw new IllegalStateException(json, e);
    }
  }

  @Test
  void matomoActionUrlHoldsThePathOnce() {
    matomoRequests.clear();
    http().header("User-Agent", CHAT_BOT).get(BASE + "/robots.txt");
    await().atMost(Duration.ofSeconds(8)).until(() -> matomoRequests.size() == 1);
    Matcher matcher = Pattern.compile("url=([^&]*)").matcher(matomoRequests.getFirst().getQuery());
    assertTrue(matcher.find());
    assertEquals("https://example.org" + BASE + "/robots.txt", matcher.group(1));
  }

  @Test
  void themeFontsHoldThePathAndTheRootKeepsItsOwn() {
    String theme = "/" + SCHEMA_NAME + "/theme.css";
    String font = "/apps/resources/webfonts/fa-solid-900";
    String underPath = http().get(BASE + theme).asString();
    String atRoot = root().get(theme).asString();
    String underPathAgain = http().get(BASE + theme + "?basePath=/evil").asString();
    assertTrue(underPath.contains(BASE + font), underPath);
    assertFalse(underPathAgain.contains("evil"), underPathAgain);
    assertFalse(underPath.contains(BASE + BASE));
    assertTrue(atRoot.contains(font), atRoot);
    assertFalse(atRoot.contains(BASE), atRoot);
    assertEquals(underPath, underPathAgain);
  }

  @ParameterizedTest
  @CsvSource(
      value = {
        "https://explicit.example.org/x,https://example.org/a/b,https://explicit.example.org/x",
        "NULL,https://example.org/a/b,https://example.org/a/b",
        "'',https://example.org/a/b,https://example.org/a/b",
        "'   ',https://example.org/a/b,https://example.org/a/b",
        "NULL,'',http://localhost:8080",
        "'   ',NULL,http://localhost:8080",
        "NULL,example.org,http://localhost:8080"
      },
      nullValues = "NULL")
  void callbackUrlFallsBackFromExplicitToServiceUrlToLocalhost(
      String explicit, String serviceUrl, String expectedBase) throws Exception {
    HttpServer discovery = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    discovery.createContext("/", BasePathUrlsTest::answerDiscovery);
    discovery.start();
    try {
      env.set(MOLGENIS_OIDC_CLIENT_ID, "BasePathUrlsTest");
      env.set(MOLGENIS_OIDC_CLIENT_SECRET, "secret");
      env.set(
          MOLGENIS_OIDC_DISCOVERY_URI,
          "http://localhost:" + discovery.getAddress().getPort() + "/.well-known/openid");
      setOrRemove(MOLGENIS_OIDC_CALLBACK_URL, explicit);
      setOrRemove(MOLGENIS_SERVICE_URL, serviceUrl);
      MolgenisWebservice.oidcController.reloadConfig();
      String location = http().get(BASE + "/_login").header("Location");
      assertNotNull(location);
      Matcher matcher = Pattern.compile("redirect_uri=([^&]*)").matcher(location);
      assertTrue(matcher.find(), location);
      String redirectUri = URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
      assertTrue(redirectUri.startsWith(expectedBase + CALLBACK + "?"), redirectUri);
    } finally {
      discovery.stop(0);
      env.remove(MOLGENIS_OIDC_CLIENT_ID);
      env.remove(MOLGENIS_OIDC_CLIENT_SECRET);
      env.remove(MOLGENIS_OIDC_DISCOVERY_URI);
      env.remove(MOLGENIS_OIDC_CALLBACK_URL);
      env.set(MOLGENIS_SERVICE_URL, SERVICE_URL);
      MolgenisWebservice.oidcController.reloadConfig();
    }
  }

  private static void setOrRemove(String name, String value) {
    if (value == null) {
      env.remove(name);
    } else {
      env.set(name, value);
    }
  }

  private static void answerDiscovery(HttpExchange exchange) throws IOException {
    String host = "http://localhost:" + exchange.getLocalAddress().getPort();
    String body =
        exchange.getRequestURI().getPath().endsWith("/jwks")
            ? "{\"keys\":[]}"
            : ("{\"issuer\":\"%1$s\",\"authorization_endpoint\":\"%1$s/auth\","
                    + "\"token_endpoint\":\"%1$s/token\",\"jwks_uri\":\"%1$s/jwks\","
                    + "\"subject_types_supported\":[\"public\"],"
                    + "\"response_types_supported\":[\"code\"],"
                    + "\"id_token_signing_alg_values_supported\":[\"RS256\"]}")
                .formatted(host);
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }
}
