package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import io.restassured.response.Response;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.datamodels.DataModels;

/** The route only. The counting rules are tested on the Schema in the lens module. */
class LensApiTest extends ApiTestBase {

  private static final String BETA = LensApiTest.class.getSimpleName();
  private static final String PLAIN = BETA + "_plain";

  @BeforeAll
  static void setupSchemas() {
    login(ADMIN_USER, ADMIN_USER.value());
    database.becomeAdmin();
    database.dropSchemaIfExists(BETA);
    database.dropSchemaIfExists(PLAIN);
    DataModels.Profile.PATIENT_REGISTRY_BETA.getImportTask(database, BETA, BETA, false).run();
    DataModels.Profile.PATIENT_REGISTRY.getImportTask(database, PLAIN, PLAIN, false).run();
  }

  private static Response post(String schema, String body) {
    return given().sessionId(sessionId).body(body).when().post("/" + schema + "/api/lens");
  }

  @Test
  void focusBodyAsPostAstWritesItIsAnsweredWithAnObjectThatStartsWithABrace() {
    String body =
        """
        {
          "ast": {
            "operand": "OR",
            "children": [
              {
                "operand": "AND",
                "children": [
                  {
                    "key": "genomic_variant",
                    "operand": "OR",
                    "children": [
                      {
                        "key": "genomic_variant",
                        "type": "EQUALS",
                        "value": "chr19:44908684:T:C"
                      }
                    ]
                  },
                  {
                    "key": "diagnosis",
                    "operand": "OR",
                    "children": [
                      {
                        "key": "diagnosis",
                        "type": "EQUALS",
                        "value": "A00.0"
                      },
                      {
                        "key": "diagnosis",
                        "type": "EQUALS",
                        "value": "A00"
                      }
                    ]
                  }
                ],
                "key": "main"
              }
            ],
            "key": "main"
          },
          "id": "ce21fa51-ea16-44d3-8522-ac37a29c3bcb"
        }
        """;
    Response response = post(BETA, body);
    assertEquals(200, response.getStatusCode(), response.asString());
    assertTrue(response.asString().startsWith("{"), response.asString());
    assertEquals(0, response.jsonPath().getInt("totals.patient"));
  }

  @Test
  void aQuestionTheEndpointCannotAnswerGetsHttp400AndANamedTerm() {
    Response response =
        post(
            BETA,
            "{\"ast\":{\"operand\":\"AND\",\"children\":[{\"key\":\"gender\",\"type\":\"NOT_EQUALS\","
                + "\"value\":\"male\"}]},\"id\":\"x\"}");
    assertEquals(400, response.getStatusCode());
    assertTrue(response.asString().contains("NOT_EQUALS"), response.asString());
  }

  @Test
  void schemaWithoutObservedVariantsGetsHttp400() {
    Response response = post(PLAIN, "{\"ast\":{\"operand\":\"AND\",\"children\":[]},\"id\":\"x\"}");
    assertEquals(400, response.getStatusCode());
    assertTrue(response.asString().contains("Observed variants"), response.asString());
  }
}
