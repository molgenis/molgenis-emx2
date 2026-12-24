package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Constants.MOLGENIS_METRICS_ENABLED;
import static org.molgenis.emx2.Constants.MOLGENIS_OIDC_CLIENT_ID;
import static org.molgenis.emx2.Constants.MOLGENIS_OIDC_CLIENT_SECRET;
import static org.molgenis.emx2.Constants.MOLGENIS_OIDC_DISCOVERY_URI;
import static org.molgenis.emx2.Constants.MOLGENIS_SERVICE_URL;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

@ExtendWith(SystemStubsExtension.class)
class BasePathServerTest {

  private static final String BASE = "/a/b";
  private static final String SERVICE_URL = "https://example.org" + BASE;
  private static final String RELATIVE_APP = "base-path-relative";
  private static final String SCHEMA_NAME = BasePathServerTest.class.getSimpleName() + "Schema";
  private static final String MENU_SCHEMA_NAME = SCHEMA_NAME + "Menu";
  private static final String LANDING_PAGE_SETTING = "LANDING_PAGE";
  private static final String PLACEHOLDER_LINK = "{basePath}/apps/central/";
  private static final String SESSION_COOKIE = "JSESSIONID";
  private static final String SIGNIN =
      "{\"query\":\"mutation{signin(email:\\\"BasePathServerTest\\\",password:\\\"testtest\\\"){message}}\"}";

  @SystemStub
  private static EnvironmentVariables env =
      new EnvironmentVariables(MOLGENIS_METRICS_ENABLED, Boolean.TRUE.toString());

  private static MolgenisWebservice service;
  private static MolgenisWebservice rootService;
  private static URL hostUrlBefore;
  private static Database database;

  @BeforeAll
  static void startUnderPath() {
    database = TestDatabaseFactory.getTestDatabase();
    database.setUserPassword(new Username("BasePathServerTest"), "testtest");
    database.dropCreateSchema(SCHEMA_NAME);
    database.getSchema(SCHEMA_NAME).addMember(new Username("anonymous"), "Viewer");
    database.dropCreateSchema(MENU_SCHEMA_NAME);
    database.getSchema(MENU_SCHEMA_NAME).addMember(new Username("anonymous"), "Viewer");
    hostUrlBefore = MolgenisWebservice.hostUrl;
    env.set(MOLGENIS_SERVICE_URL, "");
    rootService = new MolgenisWebservice();
    rootService.start(0);
    env.set(MOLGENIS_SERVICE_URL, SERVICE_URL);
    service = new MolgenisWebservice();
    service.start(0);
  }

  @AfterAll
  static void stop() {
    service.stop();
    rootService.stop();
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

  @Test
  void rootAndApiAnswer404OutsideThePath() {
    assertEquals(404, http().get("/").statusCode());
    assertEquals(404, http().get("/api/graphql").statusCode());
    assertEquals(404, http().get("/apps/" + RELATIVE_APP + "/").statusCode());
  }

  @Test
  void pathWithoutTrailingSlashRedirectsWithoutHost() {
    Response response = http().get(BASE);
    assertEquals(302, response.statusCode());
    assertEquals(BASE + "/", response.header("Location"));
  }

  @Test
  void pathWithoutTrailingSlashKeepsTheQueryString() {
    Response response = http().get(BASE + "?redirect=x&y=1");
    assertEquals(302, response.statusCode());
    assertEquals(BASE + "/?redirect=x&y=1", response.header("Location"));
  }

  @Test
  void landingRedirectStaysUnderThePath() {
    Response response = http().get(BASE + "/");
    assertEquals(302, response.statusCode());
    assertEquals(BASE + "/apps/central/", response.header("Location"));
  }

  @Test
  void schemaRedirectStaysUnderThePath() {
    Response response = http().get(BASE + "/" + SCHEMA_NAME);
    assertEquals(302, response.statusCode());
    assertEquals(BASE + "/" + SCHEMA_NAME + "/tables", response.header("Location"));
  }

  private static String atTheRoot(Supplier<String> request) {
    env.set(MOLGENIS_SERVICE_URL, "");
    try {
      return request.get();
    } finally {
      env.set(MOLGENIS_SERVICE_URL, SERVICE_URL);
    }
  }

  private static String landingLocation(
      RequestSpecification http, String prefix, String landingPage) {
    String before = database.getSetting(LANDING_PAGE_SETTING);
    try {
      database.setSetting(LANDING_PAGE_SETTING, landingPage);
      ApplicationCachePerUser.getInstance().clearAllCaches();
      return http.get(prefix + "/").header("Location");
    } finally {
      if (before == null) {
        database.removeSetting(LANDING_PAGE_SETTING);
      } else {
        database.setSetting(LANDING_PAGE_SETTING, before);
      }
      ApplicationCachePerUser.getInstance().clearAllCaches();
    }
  }

  @Test
  void landingPageWithThePlaceholderGetsThePath() {
    assertEquals(BASE + "/apps/central/", landingLocation(http(), BASE, PLACEHOLDER_LINK));
  }

  @Test
  void landingPageWithThePlaceholderLosesItAtTheRoot() {
    assertEquals(
        "/apps/central/",
        atTheRoot(() -> landingLocation(http(rootService.getPort()), "", PLACEHOLDER_LINK)));
  }

  @Test
  void landingPageThatStartsWithASlashStaysAsWritten() {
    assertEquals("/other-app/", landingLocation(http(), BASE, "/other-app/"));
    assertEquals(
        "/other-app/",
        atTheRoot(() -> landingLocation(http(rootService.getPort()), "", "/other-app/")));
  }

  private static String schemaLocation(RequestSpecification http, String prefix, String href) {
    database
        .getSchema(MENU_SCHEMA_NAME)
        .getMetadata()
        .setSetting(
            "menu", "[{\"label\":\"First\",\"href\":\"%s\",\"submenu\":[]}]".formatted(href));
    ApplicationCachePerUser.getInstance().clearAllCaches();
    return http.get(prefix + "/" + MENU_SCHEMA_NAME).header("Location");
  }

  @Test
  void schemaRedirectGoesToAFirstMenuItemWithThePlaceholderWithoutTheSchema() {
    assertEquals(BASE + "/apps/central/", schemaLocation(http(), BASE, PLACEHOLDER_LINK));
  }

  @Test
  void schemaRedirectLosesThePlaceholderAtTheRoot() {
    assertEquals(
        "/apps/central/", schemaLocation(http(rootService.getPort()), "", PLACEHOLDER_LINK));
  }

  @ParameterizedTest
  @CsvSource({
    "{basePath},/",
    "{basePath}//evil.example/,/evil.example/",
    "{basePath}/\\\\evil.example/,/evil.example/",
    "{basePath}/\\t/evil.example/,/evil.example/",
    "{basePath}https://evil.example/,/https://evil.example/"
  })
  void schemaRedirectToThePlaceholderNeverLeavesTheSite(String href, String expected) {
    assertEquals(BASE + expected, schemaLocation(http(), BASE, href));
    assertEquals(expected, schemaLocation(http(rootService.getPort()), "", href));
  }

  @Test
  void schemaRedirectKeepsAFirstMenuItemThatStartsWithASlashAtTheRoot() {
    assertEquals(
        "/" + MENU_SCHEMA_NAME + "//other-app/",
        schemaLocation(http(rootService.getPort()), "", "/other-app/"));
  }

  @Test
  void failedOidcCallbackRedirectsToTheFrontDoorUnderThePath() throws Exception {
    HttpServer discovery = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    discovery.createContext("/", BasePathServerTest::answerDiscovery);
    discovery.start();
    try {
      env.set(MOLGENIS_OIDC_CLIENT_ID, "BasePathServerTest");
      env.set(MOLGENIS_OIDC_CLIENT_SECRET, "secret");
      env.set(
          MOLGENIS_OIDC_DISCOVERY_URI,
          "http://localhost:" + discovery.getAddress().getPort() + "/.well-known/openid");
      MolgenisWebservice.oidcController.reloadConfig();
      Response login = http().get(BASE + "/_login");
      String state = login.header("Location").replaceAll(".*[?&]state=([^&]*).*", "$1");
      Response response =
          http()
              .sessionId(login.sessionId())
              .queryParam("error", "access_denied")
              .queryParam("state", state)
              .get(BASE + "/_callback");
      assertEquals(BASE + "/", response.header("Location"));
    } finally {
      discovery.stop(0);
      env.remove(MOLGENIS_OIDC_CLIENT_ID);
      env.remove(MOLGENIS_OIDC_CLIENT_SECRET);
      env.remove(MOLGENIS_OIDC_DISCOVERY_URI);
      MolgenisWebservice.oidcController.reloadConfig();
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

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/apps/" + RELATIVE_APP,
        "/apps/" + RELATIVE_APP + "/",
        "/someSchema/" + RELATIVE_APP,
        "/someSchema/" + RELATIVE_APP + "/"
      })
  void relativeUrlsResolveToTheAppFolderUnderThePath(String page) {
    Response response = http().get(BASE + page);
    assertEquals(200, response.statusCode());
    String html = response.asString();
    String folder = BASE + "/apps/" + RELATIVE_APP + "/";
    assertTrue(html.contains("<head><script>window.MOLGENIS_BASE_PATH=\"" + BASE + "\";</script>"));
    assertTrue(html.contains("src=\"" + folder + "assets/index-xVOx49kQ.js\""), html);
    assertTrue(html.contains("href=\"" + folder + "assets/index-DaLNDt5Y.css\""), html);
    assertTrue(html.contains("href=\"" + folder + "assets/favicon-WzH5AOLq.ico\""), html);
    assertTrue(html.contains("\"" + folder + "monacoeditorwork/json.worker.bundle.js\""), html);
    assertTrue(html.contains("href=\"theme.css\""));
    assertTrue(html.contains("'/*' + label"));
    assertFalse(html.contains("\"./"));
  }

  @Test
  void rootUrlsGetThePathPrefix() {
    String html = http().get(BASE + "/apps/base-path-root/").asString();
    assertTrue(html.contains("src=\"" + BASE + "/apps/tables/assets/index-DIVOhMgM.js\""), html);
    assertTrue(html.contains("href=\"" + BASE + "/apps/tables/favicon.ico\""), html);
    assertTrue(html.contains("href=\"theme.css\""));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/apps/ui", "/apps/ui/", "/apps/ui/pet%20store/Order", "/pet%20store/ui"})
  void uiPagesAndDeepLinksGetThePathInImportMapAndBaseUrl(String page) {
    Response response = http().get(BASE + page);
    assertEquals(200, response.statusCode());
    String html = response.asString();
    assertTrue(html.contains("\"#entry\":\"" + BASE + "/apps/ui/_nuxt/DR2guyrY.js\""), html);
    assertTrue(html.contains("baseURL:\"" + BASE + "/apps/ui/\""), html);
    assertTrue(html.contains("buildAssetsDir:\"/_nuxt/\""), html);
    assertTrue(html.contains("href=\"" + BASE + "/apps/ui/_nuxt/entry.DEVt7sb2.css\""), html);
    assertFalse(html.contains(BASE + BASE));
  }

  @Test
  void customAppGetsThePathToo() {
    String html = http().get(BASE + "/apps/example-app").asString();
    assertTrue(html.contains("src=\"" + BASE + "/apps/example-app/app.js\""), html);
    assertTrue(html.contains("<head><script>window.MOLGENIS_BASE_PATH=\"" + BASE + "\";</script>"));
  }

  @Test
  void assetsOfAnAppAreServedUnderThePath() {
    Response response = http().get(BASE + "/apps/test-app/test-assets/styling.css");
    assertEquals(200, response.statusCode());
    assertEquals("text/css", response.header("Content-Type"));
  }

  @Test
  void sessionCookieIsLimitedToThePath() {
    Response response = http().body(SIGNIN).post(BASE + "/api/graphql");
    assertNotNull(response.detailedCookie(SESSION_COOKIE));
    assertEquals(BASE, response.detailedCookie(SESSION_COOKIE).getPath());
  }

  @Test
  void sessionCookieIsLimitedToTheRootWithoutPath() {
    Response response = http(rootService.getPort()).body(SIGNIN).post("/api/graphql");
    assertEquals("/", response.detailedCookie(SESSION_COOKIE).getPath());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/apps/" + RELATIVE_APP,
        "/apps/" + RELATIVE_APP + "/",
        "/someSchema/" + RELATIVE_APP,
        "/someSchema/" + RELATIVE_APP + "/"
      })
  void atTheRootRelativeUrlsResolveToTheAppFolderAndTheBasePathIsEmpty(String page) {
    Response response = http(rootService.getPort()).get(page);
    assertEquals(200, response.statusCode());
    String html = response.asString();
    String folder = "/apps/" + RELATIVE_APP + "/";
    assertTrue(html.contains("<head><script>window.MOLGENIS_BASE_PATH=\"\";</script>"), html);
    assertTrue(html.contains("src=\"" + folder + "assets/index-xVOx49kQ.js\""), html);
    assertTrue(html.contains("\"" + folder + "monacoeditorwork/json.worker.bundle.js\""), html);
    assertTrue(html.contains("href=\"theme.css\""));
    assertFalse(html.contains("\"./"));
  }

  @Test
  void relativeUrlsOfTheSchemaStayTheSame() {
    List<String> pages =
        List.of(
            http(rootService.getPort()).get("/someSchema/base-path-root").asString(),
            http().get(BASE + "/someSchema/base-path-root").asString());
    for (String html : pages) {
      assertTrue(html.contains("href=\"./theme.css\""), html);
      assertTrue(html.contains("fetch(\"./graphql\")"), html);
      assertTrue(html.contains("fetch(\"./api/csv\")"), html);
      assertTrue(html.contains("/apps/base-path-root/graphql-client.js\""), html);
      assertTrue(html.contains("<a href=\"./\">"), html);
      assertTrue(html.contains("<a href=\"./#/x\">"), html);
      assertTrue(html.contains("<a href=\"./../tables/\">"), html);
      assertTrue(html.contains("<form action=\"./\">"), html);
      assertTrue(html.contains("\"./#/y\""), html);
    }
  }

  @Test
  void atTheRootUrlsThatStartWithASlashStayTheSame() {
    String html = http(rootService.getPort()).get("/apps/base-path-root/").asString();
    assertTrue(html.contains("src=\"/apps/tables/assets/index-DIVOhMgM.js\""), html);
    assertTrue(html.contains("href=\"/apps/tables/favicon.ico\""), html);
  }

  @Test
  void serverRefusesToStartOnAPathOutsideTheAllowedSet() {
    try {
      env.set(MOLGENIS_SERVICE_URL, "https://example.org/a'b");
      assertThrows(MolgenisException.class, MolgenisWebservice::new);
    } finally {
      env.set(MOLGENIS_SERVICE_URL, SERVICE_URL);
    }
  }

  @Test
  void relativeUrlsResolveToTheFolderOfTheServedIndex() {
    String page = "/apps/base-path-sub/sub/";
    String underPath = http().get(BASE + page).asString();
    String atRoot = http(rootService.getPort()).get(page).asString();
    assertTrue(underPath.contains("src=\"" + BASE + page + "sub.js\""), underPath);
    assertTrue(atRoot.contains("src=\"" + page + "sub.js\""), atRoot);
  }

  @Test
  void aRawRequestPathNeverReachesTheHtml() throws Exception {
    String raw = BASE + "/apps/x\"onerror=\"alert(1)/../" + RELATIVE_APP + "/";
    String response = rawGet(service.getPort(), raw);
    assertTrue(response.contains("src=\"" + BASE + "/apps/" + RELATIVE_APP + "/assets/"), response);
    assertFalse(response.contains("onerror"), response);
  }

  private static String rawGet(int port, String rawPath) throws IOException {
    try (Socket socket = new Socket("localhost", port)) {
      socket
          .getOutputStream()
          .write(
              ("GET " + rawPath + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                  .getBytes(StandardCharsets.ISO_8859_1));
      return new String(socket.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
    }
  }

  @Test
  void aPageWithoutHeadGetsTheScriptAfterTheDoctype() {
    String html = http().get(BASE + "/apps/base-path-nohead/").asString();
    assertTrue(
        html.startsWith(
            "<!DOCTYPE html><script>window.MOLGENIS_BASE_PATH=\"" + BASE + "\";</script>"),
        html);
    assertTrue(html.contains("<header><a HREF=\"" + BASE + "/x\">"), html);
    assertTrue(html.contains("SRC=\"" + BASE + "/apps/base-path-nohead/a.js\""), html);
  }

  @Test
  void aPageThatIsNotUtf8KeepsEveryByte() {
    byte[] bytes = http().get(BASE + "/apps/base-path-latin1/").asByteArray();
    String html = new String(bytes, StandardCharsets.ISO_8859_1);
    assertTrue(html.contains("caf\u00e9</body>"), html);
    assertTrue(html.contains("src=\"" + BASE + "/apps/base-path-latin1/l.js\""), html);
  }

  @Test
  void theDocsIndexIsFilledToo() {
    String html = http().get(BASE + "/apps/docs/index.html").asString();
    assertTrue(html.contains("href=\"" + BASE + "/apps/docs/docs.css\""), html);
  }
}
