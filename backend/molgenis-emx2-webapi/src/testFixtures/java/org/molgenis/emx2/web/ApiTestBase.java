package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.molgenis.emx2.Constants.*;

import io.restassured.RestAssured;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

/**
 * Abstract base class for API integration tests that require a running Molgenis web service.
 *
 * <p>This class handles the lifecycle of a test web service instance, including:
 *
 * <ul>
 *   <li>Setting up a test database
 *   <li>Starting the Molgenis web service on a free port
 *   <li>Providing authentication utilities
 * </ul>
 *
 * <p>The web service is started once before all tests in the test class and stopped after all tests
 * complete, improving test performance by avoiding repeated service startups.
 *
 * <p>Also see StaticFileMapperTest for implementationdetails.
 *
 * <p><b>Usage:</b>
 *
 * <pre>{@code
 * public class MyApiTest extends ApiTestBase {
 *
 *   @Test
 *   void testSomething() {
 *     login("admin", "admin");
 *     // Make API calls using RestAssured
 *   }
 * }
 * }</pre>
 */
@ExtendWith(SystemStubsExtension.class)
public abstract class ApiTestBase {

  protected static String sessionId;
  protected static Database database;
  protected static int port;
  private static MolgenisWebservice service;

  @SystemStub
  protected static EnvironmentVariables env =
      new EnvironmentVariables(MOLGENIS_METRICS_ENABLED, Boolean.TRUE.toString());

  @BeforeAll
  static void setupService() throws Exception {
    database = TestDatabaseFactory.getTestDatabase();

    service = startWebservice();
    port = service.getPort();

    // set default rest assured settings
    RestAssured.port = port;
    RestAssured.baseURI = "http://localhost";
  }

  @BeforeEach
  void setUp() {
    ApplicationCachePerUser.getInstance().clearAllCaches();
  }

  static MolgenisWebservice startWebservice() throws IOException {
    MolgenisWebservice startedService = new MolgenisWebservice();
    startedService.start(findFreePort());
    return startedService;
  }

  /**
   * macOS lets the web service take a port that another program already holds on 127.0.0.1. That
   * program then answers the requests of the test. So this asks for a port that is free there.
   */
  private static int findFreePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      return socket.getLocalPort();
    }
  }

  @AfterAll
  static void tearDownService() {
    service.stop();
  }

  protected static void login(Username username, String password) {
    sessionId =
        given()
            .body(
                """
                {
                  "query":"mutation{signin(email:\\"%s\\",password:\\"%s\\"){message}}"
                }
                """
                    .formatted(username.value(), password))
            .when()
            .post("api/graphql")
            .sessionId();
  }

  protected static void logout() {
    given()
        .body(
            """
            {"query":"mutation{signout{status}}"}
            """)
        .when()
        .post("api/graphql")
        .sessionId();
    sessionId = null;
  }
}
