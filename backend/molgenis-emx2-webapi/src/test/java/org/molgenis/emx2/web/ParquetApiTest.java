package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.Constants.ADMIN_USER;
import static org.molgenis.emx2.Constants.MG_DRAFT;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.web.Constants.ACCEPT_PARQUET;

import io.restassured.response.Response;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.molgenis.emx2.*;
import org.molgenis.emx2.datamodels.util.CompareTools;
import org.molgenis.emx2.io.tablestore.TableStoreForParquet;

class ParquetApiTest extends ApiTestBase {

  private static final String SCHEMA_NAME = ParquetApiTest.class.getSimpleName();
  private static final String TABLE_NAME = "Animals";
  private static final Username VIEWER = new Username("parquetapi_viewer");
  private Schema schema;

  @TempDir Path downloadDir;

  @BeforeEach
  void setupSchema() {
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(table(TABLE_NAME, column("name", STRING).setPkey(), column("legs", INT)));
    schema
        .getTable(TABLE_NAME)
        .insert(row("name", "cat", "legs", 4), row("name", "bird", "legs", 2));

    login(ADMIN_USER, "admin");
  }

  @Nested
  class GetTableTest {

    @Test
    void shouldDownloadTableAsParquet() throws IOException {
      Response response = get("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME);

      assertEquals(200, response.getStatusCode());
      assertEquals(ACCEPT_PARQUET, response.getContentType());
      assertEquals(
          "attachment; filename=\"" + TABLE_NAME + ".parquet\"",
          response.getHeader("Content-Disposition"));

      CompareTools.assertEquals(
          List.of(
              row("name", "cat", "legs", 4, MG_DRAFT, null),
              row("name", "bird", "legs", 2, MG_DRAFT, null)),
          readParquet(response));
    }

    @Test
    void shouldOnlyIncludeRequestedColumns() throws IOException {
      Response response = get("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME + "?columns=name");

      assertEquals(200, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(row("name", "cat"), row("name", "bird")), readParquet(response));
    }

    @Test
    void shouldResolveComputedValues() throws IOException {
      // the computed column is added after inserting, so no computed value is stored and the
      // download has to resolve it
      schema
          .getTable(TABLE_NAME)
          .getMetadata()
          .add(column("description").setComputed("name + ' has ' + legs + ' legs'"));

      Response response = get("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME);

      assertEquals(200, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(
              row("name", "cat", "legs", 4, "description", "cat has 4 legs", MG_DRAFT, null),
              row("name", "bird", "legs", 2, "description", "bird has 2 legs", MG_DRAFT, null)),
          readParquet(response));
    }

    @Test
    void shouldFilterOnEquals() throws IOException {
      Response response = getWithFilter("{\"name\":{\"equals\":\"cat\"}}");

      assertEquals(200, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(row("name", "cat", "legs", 4, MG_DRAFT, null)), readParquet(response));
    }

    @Test
    void shouldFilterOnRange() throws IOException {
      Response response = getWithFilter("{\"legs\":{\"between\":[1,3]}}");

      assertEquals(200, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(row("name", "bird", "legs", 2, MG_DRAFT, null)), readParquet(response));
    }

    @Test
    void shouldCombineFiltersOnMultipleColumns() throws IOException {
      Response response =
          getWithFilter("{\"name\":{\"equals\":\"cat\"},\"legs\":{\"between\":[1,3]}}");

      assertEquals(200, response.getStatusCode());
      CompareTools.assertEquals(List.of(), readParquet(response));
    }

    @Test
    void shouldRejectMalformedFilter() {
      Response response = getWithFilter("{\"name\":");

      assertEquals(400, response.getStatusCode());
      assertTrue(response.getBody().asString().contains("Unexpected end-of-input"));
    }

    @Test
    void shouldRejectFilterOnUnknownColumn() {
      Response response = getWithFilter("{\"unknown\":{\"equals\":\"cat\"}}");

      assertEquals(400, response.getStatusCode());
      assertTrue(
          response.getBody().asString().contains("Column unknown unknown in table " + TABLE_NAME));
    }

    @Test
    void shouldRejectUnknownTable() {
      Response response = get("/" + SCHEMA_NAME + "/api/parquet/unknown");

      assertEquals(400, response.getStatusCode());
      assertTrue(response.getBody().asString().contains("Table unknown unknown"));
    }

    @Test
    void shouldRejectUserWithoutAccess() {
      Response response = given().when().get("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME);

      assertEquals(400, response.getStatusCode());
      assertTrue(response.getBody().asString().contains("Schema " + SCHEMA_NAME + " unknown"));
    }

    private static Response get(String path) {
      return given().sessionId(sessionId).when().get(path);
    }

    private static Response getWithFilter(String filter) {
      return given()
          .sessionId(sessionId)
          .queryParam("filter", filter)
          .when()
          .get("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME);
    }

    private List<Row> readParquet(Response response) throws IOException {
      Files.write(downloadDir.resolve(TABLE_NAME + ".parquet"), response.asByteArray());
      List<Row> rows = new ArrayList<>();
      new TableStoreForParquet(downloadDir, schema.getMetadata())
          .readTable(TABLE_NAME)
          .forEach(rows::add);
      return rows;
    }
  }

  @Nested
  class UpdateTable {

    private final SchemaMetadata uploadSchema =
        new SchemaMetadata(SCHEMA_NAME)
            .create(table(TABLE_NAME, column("name", STRING), column("legs", STRING)))
            .getSchema();

    @Test
    void shouldInsertUploadedRows() throws IOException {
      Response response = upload(row("name", "spider", "legs", 8));

      assertEquals(200, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(
              row("name", "cat", "legs", 4),
              row("name", "bird", "legs", 2),
              row("name", "spider", "legs", 8)),
          storedRows());
    }

    @Test
    void shouldRespondWithModifiedRowCount() throws IOException {
      Response response = upload(row("name", "spider", "legs", 8), row("name", "bird", "legs", 3));

      assertEquals(200, response.getStatusCode());
      assertTrue(response.getContentType().startsWith("text/plain"));
      assertEquals("2", response.getBody().asString());
    }

    @Test
    void shouldUpdateExistingRowsOnPrimaryKey() throws IOException {
      Response response = upload(row("name", "bird", "legs", 3));

      assertEquals(200, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(row("name", "cat", "legs", 4), row("name", "bird", "legs", 3)), storedRows());
    }

    @Test
    void shouldRejectUploadWithInvalidValue() throws IOException {
      Response response = upload(row("name", "snake", "legs", "none"));

      assertEquals(400, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(row("name", "cat", "legs", 4), row("name", "bird", "legs", 2)), storedRows());
    }

    @Test
    void shouldRejectEmptyUpload() {
      Response response = post("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME, new byte[0]);

      assertEquals(400, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(row("name", "cat", "legs", 4), row("name", "bird", "legs", 2)), storedRows());
    }

    @Test
    void shouldRejectUploadToUnknownTable() throws IOException {
      Response response =
          post("/" + SCHEMA_NAME + "/api/parquet/unknown", parquetBytes(row("name", "spider")));

      assertEquals(400, response.getStatusCode());
      assertTrue(response.getBody().asString().contains("Table unknown unknown"));
    }

    @Test
    void shouldRejectUploadFromUserWithoutAccess() throws IOException {
      Response response =
          given()
              .body(parquetBytes(row("name", "spider", "legs", 8)))
              .when()
              .post("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME);

      assertEquals(400, response.getStatusCode());
      assertTrue(response.getBody().asString().contains("Schema " + SCHEMA_NAME + " unknown"));
      CompareTools.assertEquals(
          List.of(row("name", "cat", "legs", 4), row("name", "bird", "legs", 2)), storedRows());
    }

    @Test
    void shouldKeepOmittedColumnsInUpdateMode() throws IOException {
      Response response =
          given()
              .sessionId(sessionId)
              .queryParam("mode", "update")
              .body(parquetBytes(row("name", "bird")))
              .when()
              .post("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME);

      assertEquals(200, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(row("name", "cat", "legs", 4), row("name", "bird", "legs", 2)), storedRows());
    }

    @Test
    void shouldRejectUploadLargerThanRequestLimit() {
      byte[] body = new byte[Math.toIntExact(MolgenisWebservice.MAX_REQUEST_SIZE) + 1];

      Response response = post("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME, body);

      assertEquals(413, response.getStatusCode());
    }

    @Test
    void shouldRejectUploadFromViewer() throws IOException {
      database.setUserPassword(VIEWER, VIEWER.value());
      schema.addMember(VIEWER, Privileges.VIEWER.toString());
      login(VIEWER, VIEWER.value());

      Response response = upload(row("name", "spider", "legs", 8));

      assertEquals(400, response.getStatusCode());
      CompareTools.assertEquals(
          List.of(row("name", "cat", "legs", 4), row("name", "bird", "legs", 2)), storedRows());
    }

    private List<Row> storedRows() {
      return schema.getTable(TABLE_NAME).select(s("name"), s("legs")).retrieveRows();
    }

    private static Response post(String path, byte[] body) {
      return given().sessionId(sessionId).body(body).when().post(path);
    }

    private Response upload(Row... rows) throws IOException {
      return post("/" + SCHEMA_NAME + "/api/parquet/" + TABLE_NAME, parquetBytes(rows));
    }

    private byte[] parquetBytes(Row... rows) throws IOException {
      Path uploadDir = Files.createDirectory(downloadDir.resolve("upload"));
      new TableStoreForParquet(uploadDir, uploadSchema)
          .writeTable(TABLE_NAME, List.copyOf(rows[0].getColumnNames()), List.of(rows));
      return Files.readAllBytes(uploadDir.resolve(TABLE_NAME + ".parquet"));
    }
  }
}
