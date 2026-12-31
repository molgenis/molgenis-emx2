package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.FILE;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.MODULE_ARRAY;
import static org.molgenis.emx2.Constants.ADMIN_USER;
import static org.molgenis.emx2.Constants.MG_ROLES;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.response.Response;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.*;

/**
 * Sample has subclass Biopsy. Modules: Blood and Dna (extends Blood), each with a file column. The
 * reader sees the rows of TeamA only.
 */
class ModuleApiTest extends ApiTestBase {

  private static final String SCHEMA_NAME = ModuleApiTest.class.getSimpleName();
  private static final Username READER = new Username("moduleapi_reader");
  private static final String SAMPLE = "Sample";
  private static final String BIOPSY = "Biopsy";
  private static final String TEAM_A = "TeamA";
  private static final String TEAM_B = "TeamB";
  private static final String PLAIN_ID = "plain";
  private static final String BIOPSY_ID = "biopsy";
  private static final String HIDDEN_ID = "hidden";
  private static final String KIND = "kind";

  @BeforeAll
  static void setupSchema() {
    database.becomeAdmin();
    database.setUserPassword(READER, READER.value());
    database.dropSchemaIfExists(SCHEMA_NAME);
    Schema schema = database.createSchema(SCHEMA_NAME);
    SchemaMetadata model = new SchemaMetadata();
    model.create(
        table(SAMPLE, column("id").setPkey(), column(KIND, MODULE_ARRAY)),
        table(BIOPSY, column("depth", INT)).setInheritNames(SAMPLE),
        module("Blood", SAMPLE, column("report", FILE)),
        module("Dna", "Blood", column("chart", FILE)));
    schema.migrate(model);
    schema.createRole(TEAM_A);
    schema.createRole(TEAM_B);
    schema.grant(TEAM_A, new TablePermission(SAMPLE).select(true).rowLevel(true));
    schema.addMember(READER, TEAM_A);
    schema.getTable(SAMPLE).insert(withFiles(PLAIN_ID, TEAM_A), withFiles(HIDDEN_ID, TEAM_B));
    schema.getTable(BIOPSY).insert(withFiles(BIOPSY_ID, TEAM_A));
  }

  private static TableMetadata module(String name, String parent, Column... columns) {
    TableMetadata result = table(name, columns).setTableType(TableType.MODULE);
    result.setInheritNames(parent);
    return result;
  }

  private static Row withFiles(String id, String team) {
    Row result = row("id", id, KIND, "Dna", MG_ROLES, team);
    for (String file : List.of("report", "chart")) {
      byte[] content = (id + " " + file).getBytes(StandardCharsets.UTF_8);
      result.setBinary(file, new BinaryFileWrapper("text/plain", file + ".txt", content));
    }
    return result;
  }

  private static String fileId(String rowId, String columnName) {
    database.becomeAdmin();
    return database.getSchema(SCHEMA_NAME).getTable(SAMPLE).retrieveRows().stream()
        .filter(r -> rowId.equals(r.getString("id")))
        .findFirst()
        .orElseThrow()
        .getString(columnName);
  }

  private static Response download(String tableName, String columnName, String rowId) {
    String path = "/%s/api/file/%s/%s/%s";
    String id = fileId(rowId, columnName);
    return given()
        .sessionId(sessionId)
        .when()
        .get(path.formatted(SCHEMA_NAME, tableName, columnName, id));
  }

  private static void assertServed(String tableName, String columnName, String rowId) {
    Response response = download(tableName, columnName, rowId);
    assertEquals(200, response.statusCode(), response.asString());
    assertEquals(rowId + " " + columnName, response.asString());
  }

  private static void assertRefused(String tableName, String columnName, String rowId) {
    Response response = download(tableName, columnName, rowId);
    assertEquals(400, response.statusCode(), response.asString());
    assertTrue(
        response.asString().contains("not found in table " + tableName), response.asString());
  }

  @BeforeEach
  void asAdmin() {
    login(ADMIN_USER, ADMIN_USER.value());
  }

  @ParameterizedTest
  @CsvSource({"Sample,report", "Sample,chart", "Biopsy,report", "Biopsy,chart"})
  void theFileRouteServesAFileOfAModuleColumn(String tableName, String columnName) {
    assertServed(tableName, columnName, BIOPSY_ID);
  }

  @Test
  void theFileRouteOfASubclassServesNoFileOfAnotherRow() {
    assertRefused(BIOPSY, "report", PLAIN_ID);
  }

  @ParameterizedTest
  @CsvSource({"Sample,report", "Sample,chart", "Biopsy,report"})
  void theFileRouteServesNoFileOfARowTheUserCannotSee(String tableName, String columnName) {
    login(READER, READER.value());

    assertServed(tableName, columnName, BIOPSY_ID);
    assertRefused(tableName, columnName, HIDDEN_ID);
  }

  @Test
  void jsonDataHasNoEntryForAModuleAndCanBeWrittenBack() throws JsonProcessingException {
    String url = "/" + SCHEMA_NAME + "/api/json/_data";
    String body = given().sessionId(sessionId).when().get(url).asString();

    JsonNode data = new ObjectMapper().readTree(body);
    assertTrue(data.has(SAMPLE), body);
    assertFalse(data.has("Blood"), body);
    assertFalse(data.has("Dna"), body);
    Response put = given().sessionId(sessionId).contentType("application/json").body(body).put(url);
    assertEquals(200, put.statusCode(), put.asString());
    assertEquals(body, given().sessionId(sessionId).when().get(url).asString());
  }
}
