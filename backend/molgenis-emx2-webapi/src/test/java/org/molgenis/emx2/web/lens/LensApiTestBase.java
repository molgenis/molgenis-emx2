package org.molgenis.emx2.web.lens;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.web.ApiTestBase;
import org.molgenis.emx2.web.ApplicationCachePerUser;

abstract class LensApiTestBase extends ApiTestBase {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  static void addUser(String userName) {
    database.setUserPassword(new Username(userName), userName);
  }

  static String signIn(String userName) {
    login(new Username(userName), userName);
    return sessionId;
  }

  static void configure(String schemaName, String lensConfig) {
    database.becomeAdmin();
    database.getSchema(schemaName).getMetadata().setSetting("lens_config", lensConfig);
    ApplicationCachePerUser.getInstance().clearAllCaches();
  }

  static Map<String, Object> is(String key, Object value) {
    return Map.of("key", key, "type", "EQUALS", "system", "", "value", value);
  }

  static Map<String, Object> between(String key, Object min, Object max) {
    Map<String, Object> range = new HashMap<>();
    if (min != null) {
      range.put("min", min);
    }
    if (max != null) {
      range.put("max", max);
    }
    return Map.of("key", key, "type", "BETWEEN", "system", "", "value", range);
  }

  static Map<String, Object> and(Object... children) {
    return Map.of("operand", "AND", "children", List.of(children));
  }

  static Map<String, Object> or(Object... children) {
    return Map.of("operand", "OR", "children", List.of(children));
  }

  static String json(Object value) {
    try {
      return MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  static Response post(String schemaName, String session, String body) {
    RequestSpecification request = given().body(body);
    if (session != null) {
      request.sessionId(session);
    }
    return request.when().post("/{schema}/api/lens", schemaName);
  }

  static Map<String, Object> answer(String schemaName, String session, Object query) {
    Response response = post(schemaName, session, json(query));
    assertEquals(200, response.statusCode(), response.asString());
    return response.jsonPath().getMap("$");
  }

  static void assertRefused(Response response, int status, String... named) {
    String text = response.asString();
    assertEquals(status, response.statusCode(), text);
    for (String part : named) {
      assertTrue(text.contains(part), "expected '" + part + "' in " + text);
    }
  }
}
