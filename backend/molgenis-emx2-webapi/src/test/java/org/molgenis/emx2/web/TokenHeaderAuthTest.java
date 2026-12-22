package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasKey;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.restassured.specification.RequestSpecification;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.User;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.JWTgenerator;
import org.molgenis.emx2.sql.SqlDatabase;

class TokenHeaderAuthTest extends ApiTestBase {

  private static final Username USER = new Username(TokenHeaderAuthTest.class.getSimpleName());
  private static final Username OTHER_USER = new Username(USER.value() + "_other");
  private static final String PASSWORD = "TokenHeaderAuthTestPassword";
  private static final String ANONYMOUS = "anonymous";
  private static final String SESSION_QUERY = "{\"query\":\"{_session{email}}\"}";
  private static final String TASKS_QUERY = "{\"query\":\"{_tasks{id}}\"}";
  private static final String AUTHORIZATION = "Authorization";
  private static final String BEARER = "Bearer ";
  private static final String ACCESS_TOKENS = "access-tokens";
  private static String token;
  private static String otherToken;

  @BeforeAll
  static void createUsersWithToken() {
    database.becomeAdmin();
    for (Username user : new Username[] {USER, OTHER_USER}) {
      if (!database.hasUser(user)) {
        database.addUser(user);
      }
    }
    database.setUserPassword(USER, PASSWORD);
    token = JWTgenerator.createTemporaryToken(database, USER);
    otherToken = JWTgenerator.createTemporaryToken(database, OTHER_USER);
  }

  @ParameterizedTest
  @CsvSource({
    "x-molgenis-token,",
    "auth-key,",
    "Authorization,'Bearer '",
    "Authorization,'bearer '"
  })
  void tokenHeader_authenticatesAsTokenUser(String header, String prefix) {
    assertSessionUser(USER.value(), given().header(header, (prefix == null ? "" : prefix) + token));
  }

  @ParameterizedTest
  @ValueSource(strings = {"x-molgenis-token", "auth-key"})
  void molgenisTokenHeader_goesBeforeBearer(String header) {
    assertSessionUser(
        USER.value(), given().header(header, token).header(AUTHORIZATION, BEARER + otherToken));
  }

  @Test
  void session_goesBeforeBearer() {
    login(USER, PASSWORD);

    assertSessionUser(
        USER.value(), given().sessionId(sessionId).header(AUTHORIZATION, BEARER + otherToken));
  }

  @ParameterizedTest
  @CsvSource({"x-molgenis-token,''", "Authorization,'Bearer '"})
  void listingAllTasks_isAllowedForAdminTokenOnly(String header, String prefix) {
    String adminToken = JWTgenerator.createTemporaryToken(database, SqlDatabase.ADMIN_USER);

    given()
        .header(header, prefix + adminToken)
        .body(TASKS_QUERY)
        .post("/api/graphql")
        .then()
        .statusCode(200)
        .body("data", hasKey("_tasks"));
    given()
        .header(header, prefix + token)
        .body(TASKS_QUERY)
        .post("/api/graphql")
        .then()
        .statusCode(400)
        .body(containsString("Listing all tasks is only allowed for admin users"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Basic dXNlcjpwYXNz", "Bearer garbage", "Bearer a.b.c", "Bearer "})
  void authorizationHeaderWithoutMolgenisToken_staysAnonymous(String value) {
    assertSessionUser(ANONYMOUS, given().header(AUTHORIZATION, value));
  }

  @Test
  void expiredBearer_isRejected() throws Exception {
    String expired =
        signedToken(
            JWSAlgorithm.HS256,
            new MACSigner(database.resolveJwtSharedSecret().getBytes()),
            Instant.now().minus(1, ChronoUnit.MINUTES));

    assertRejected(given().header(AUTHORIZATION, BEARER + expired));
  }

  @Test
  void deletedNamedTokenAsBearer_isRejected() {
    String named = JWTgenerator.createNamedTokenForUser(database, USER, "deletedNamedToken");
    assertSessionUser(USER.value(), given().header(AUTHORIZATION, BEARER + named));

    User user = database.getUser(USER);
    user.setSetting(ACCESS_TOKENS, "");
    database.saveUser(user);

    assertRejected(given().header(AUTHORIZATION, BEARER + named));
  }

  @Test
  void bearerOfOtherServer_staysAnonymous() throws Exception {
    JWSSigner otherServer =
        new RSASSASigner(KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate());
    String foreign =
        signedToken(JWSAlgorithm.RS256, otherServer, Instant.now().plus(10, ChronoUnit.MINUTES));

    assertSessionUser(ANONYMOUS, given().header(AUTHORIZATION, BEARER + foreign));
  }

  @Test
  void bearerOfOtherMolgenisServer_staysAnonymous() throws Exception {
    JWSSigner otherServer = new MACSigner(JWTgenerator.generateSharedSecret().getBytes());
    String foreign =
        signedToken(JWSAlgorithm.HS256, otherServer, Instant.now().plus(10, ChronoUnit.MINUTES));

    assertSessionUser(ANONYMOUS, given().header(AUTHORIZATION, BEARER + foreign));
  }

  private static String signedToken(JWSAlgorithm algorithm, JWSSigner signer, Instant expiration)
      throws Exception {
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader(algorithm),
            new JWTClaimsSet.Builder()
                .subject(USER.value())
                .jwtID("temporary")
                .expirationTime(Date.from(expiration))
                .build());
    jwt.sign(signer);
    return jwt.serialize();
  }

  private static void assertRejected(RequestSpecification request) {
    request
        .body(SESSION_QUERY)
        .post("/api/graphql")
        .then()
        .statusCode(400)
        .body(containsString("Invalid token or token expired"));
  }

  private static void assertSessionUser(String expected, RequestSpecification request) {
    String email =
        request
            .body(SESSION_QUERY)
            .post("/api/graphql")
            .then()
            .statusCode(200)
            .extract()
            .path("data._session.email");
    assertEquals(expected, email);
  }
}
