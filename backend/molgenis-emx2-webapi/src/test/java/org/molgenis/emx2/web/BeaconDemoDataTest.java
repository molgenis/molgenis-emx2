package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import io.restassured.response.Response;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.datamodels.DataModels;

class BeaconDemoDataTest extends ApiTestBase {

  private static final String SCHEMA_NAME = BeaconDemoDataTest.class.getSimpleName();
  private static final String STUDY = "EGAD00001008392";
  private static final String EXAMPLE = "EMX2 API";
  private static final String APOE_E4 =
      "referenceName=19&start=44908683&referenceBases=T&alternateBases=C";
  private static final String CFTR_F508DEL =
      "referenceName=7&start=117559589&referenceBases=ATCT&alternateBases=A";
  private static final String CFTR_REGION = "referenceName=7&start=117287119&end=117715971";
  private static final String BRCA1_5382INSC =
      "referenceName=17&start=43057061&referenceBases=T&alternateBases=TG";

  @BeforeAll
  static void createRegistryWithDemoData() {
    login(ADMIN_USER, ADMIN_USER.value());
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME);
    DataModels.Profile.PATIENT_REGISTRY_BETA
        .getImportTask(database, SCHEMA_NAME, SCHEMA_NAME, true)
        .run();
  }

  @Test
  void variantQuestionCountsPeopleAndSamplesPerDataset() {
    assertCount("individuals", APOE_E4, 9, Map.of(STUDY, 7, EXAMPLE, 2));
    assertCount("biosamples", APOE_E4, 9, Map.of(STUDY, 7, EXAMPLE, 2));
    assertCount("individuals", CFTR_F508DEL, 6, Map.of(STUDY, 5, EXAMPLE, 1));
  }

  @Test
  void failedCallCountsOnlyWhenAsked() {
    assertCount("individuals", APOE_E4 + "&includeFiltered=true", 10, Map.of(STUDY, 8, EXAMPLE, 2));
  }

  @Test
  void regionQuestionFindsEveryoneWithAVariantInTheGene() {
    assertCount("individuals", CFTR_REGION, 9, Map.of(STUDY, 8, EXAMPLE, 1));
  }

  @Test
  void cohortRoleSplitsACommonVariantAndLeavesARareOneWithTheCases() {
    assertCount(
        "individuals", APOE_E4 + "&filters=cohort_role:case", 6, Map.of(STUDY, 5, EXAMPLE, 1));
    assertCount(
        "individuals", APOE_E4 + "&filters=cohort_role:control", 3, Map.of(STUDY, 2, EXAMPLE, 1));
    assertCount("individuals", BRCA1_5382INSC + "&filters=cohort_role:control", 0, Map.of());
  }

  @Test
  void diagnosisNarrowsTheCountOfAVariant() {
    assertCount("individuals", BRCA1_5382INSC, 3, Map.of(STUDY, 3));
    assertCount("individuals", BRCA1_5382INSC + "&filters=ICD10:C50", 2, Map.of(STUDY, 2));
  }

  private static void assertCount(
      String entry, String question, int total, Map<String, Integer> perDataset) {
    Response response =
        given()
            .sessionId(sessionId)
            .when()
            .get("/" + SCHEMA_NAME + "/api/beacon/" + entry + "?" + question);
    assertEquals(200, response.getStatusCode(), entry + " " + question + response.asString());
    Map<String, Integer> found = new TreeMap<>();
    for (Map<String, Object> set :
        response.jsonPath().<Map<String, Object>>getList("response.resultSets")) {
      found.put((String) set.get("id"), (Integer) set.get("resultsCount"));
    }
    assertEquals(new TreeMap<>(perDataset), found, entry + " " + question);
    assertEquals(total, response.jsonPath().getInt("responseSummary.numTotalResults"), question);
  }
}
