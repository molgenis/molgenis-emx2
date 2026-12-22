package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.datamodels.DataModels;

/**
 * The rules of an interpretation that name an observation live in the model: the refLink to the
 * person, and a validation expression on the variant. These tests show that a CSV upload and a
 * GraphQL insert reach them.
 */
class VariantInterpretationApiTest extends ApiTestBase {

  private static final String SCHEMA_NAME = VariantInterpretationApiTest.class.getSimpleName();
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String DIFFERS = "The variant must be the variant of the observed variant";
  private static final String OBSERVED_SAMPLE =
      "data.VariantInterpretations[0].observedVariant.sample.id";
  private static final String CSV_HEADER =
      "id,individual,variant,observed variant.variant,observed variant.sample\n";
  private static final String READ =
      "{VariantInterpretations(filter:{id:{equals:\"%s\"}})"
          + "{id individual{id} variant{id} observedVariant{variant{id} sample{id}}}}";

  @BeforeAll
  static void setupSchema() {
    login(ADMIN_USER, ADMIN_USER.value());
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME);
    DataModels.Profile.PATIENT_REGISTRY_BETA
        .getImportTask(database, SCHEMA_NAME, SCHEMA_NAME, false)
        .run();
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.getTable("Individuals").insert(row("P1"), row("P2"));
    schema.getTable("Samples").insert(row("S1").setString("individuals", "P1"));
    schema.getTable("Genomic variants").insert(row("V1"), row("V2"));
    schema
        .getTable("Variant observations")
        .insert(
            new Row()
                .setString("individual", "P1")
                .setString("variant", "V1")
                .setString("sample", "S1"));
  }

  private static Row row(String id) {
    return new Row().setString("id", id);
  }

  @Test
  void csvUpload_acceptsAnObservationOfThePersonAndRefusesAnotherPersonOrAnotherVariant() {
    assertEquals(List.of(), interpretationIds("CSV1", "CSV2", "CSV3", "CSV4"));

    Response accepted = upload(CSV_HEADER + "CSV1,P1,V1,V1,S1\nCSV4,P2,V1,,\n");
    Response otherPerson = upload(CSV_HEADER + "CSV2,P2,V1,V1,S1\n");
    Response otherVariant = upload(CSV_HEADER + "CSV3,P1,V2,V1,S1\n");

    assertEquals(200, accepted.getStatusCode(), accepted.asString());
    assertEquals(400, otherPerson.getStatusCode(), otherPerson.asString());
    assertTrue(otherPerson.asString().contains("Variant observations"), otherPerson.asString());
    assertEquals(400, otherVariant.getStatusCode(), otherVariant.asString());
    assertTrue(otherVariant.asString().contains(DIFFERS), otherVariant.asString());
    assertEquals(List.of("CSV1", "CSV4"), interpretationIds("CSV1", "CSV2", "CSV3", "CSV4"));
    assertEquals("S1", read("CSV1").getString(OBSERVED_SAMPLE));
    assertEquals("P1", read("CSV1").getString("data.VariantInterpretations[0].individual.id"));
    assertNull(read("CSV4").getString(OBSERVED_SAMPLE));
    assertEquals("V1", read("CSV4").getString("data.VariantInterpretations[0].variant.id"));
  }

  @Test
  void graphqlInsert_acceptsAnObservationOfThePersonAndRefusesAnotherPersonOrAnotherVariant() {
    assertEquals(List.of(), interpretationIds("GQL1", "GQL2", "GQL3"));

    Response accepted = insert("GQL1", "P1", "V1", "V1", "S1");
    Response otherPerson = insert("GQL2", "P2", "V1", "V1", "S1");
    Response otherVariant = insert("GQL3", "P1", "V2", "V1", "S1");

    assertEquals(200, accepted.getStatusCode(), accepted.asString());
    assertFalse(accepted.asString().contains("\"errors\""), accepted.asString());
    assertTrue(otherPerson.asString().contains("Variant observations"), otherPerson.asString());
    assertTrue(otherVariant.asString().contains(DIFFERS), otherVariant.asString());
    assertEquals(List.of("GQL1"), interpretationIds("GQL1", "GQL2", "GQL3"));
    assertEquals("S1", read("GQL1").getString(OBSERVED_SAMPLE));
    assertEquals("V1", read("GQL1").getString("data.VariantInterpretations[0].variant.id"));
  }

  private static Response upload(String csv) {
    return given()
        .sessionId(sessionId)
        .body(csv)
        .when()
        .post("/" + SCHEMA_NAME + "/api/csv/Variant interpretations");
  }

  private static Response insert(
      String id, String person, String variant, String observedVariant, String observedSample) {
    Map<String, Object> input =
        Map.of(
            "id", id,
            "individual", Map.of("id", person),
            "variant", Map.of("id", variant),
            "observedVariant",
                Map.of(
                    "variant", Map.of("id", observedVariant),
                    "sample", Map.of("id", observedSample)));
    return graphql(
        "mutation($rows:[VariantInterpretationsInput]){insert(VariantInterpretations:$rows){message}}",
        Map.of("rows", List.of(input)));
  }

  private static JsonPath read(String id) {
    Response response = graphql(READ.formatted(id), null);
    assertNull(response.jsonPath().get("errors"), response.asString());
    return response.jsonPath();
  }

  private static List<String> interpretationIds(String... ids) {
    return List.of(ids).stream()
        .filter(id -> read(id).getString("data.VariantInterpretations[0].id") != null)
        .toList();
  }

  private static Response graphql(String query, Map<String, Object> variables) {
    try {
      Map<String, Object> request =
          variables == null
              ? Map.of("query", query)
              : Map.of("query", query, "variables", variables);
      return given()
          .sessionId(sessionId)
          .body(MAPPER.writeValueAsString(request))
          .post("/" + SCHEMA_NAME + "/api/graphql");
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }
}
