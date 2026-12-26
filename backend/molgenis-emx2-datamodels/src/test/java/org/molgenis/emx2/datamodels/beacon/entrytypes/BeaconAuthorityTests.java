package org.molgenis.emx2.datamodels.beacon.entrytypes;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.Privileges.*;
import static org.molgenis.emx2.Privileges.RANGE;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.datamodels.beacon.BeaconTestUtil.mockEntryTypeRequestRegular;
import static org.molgenis.emx2.datamodels.beacon.BeaconTestUtil.mockIndividualsPostRequestRegular;
import static org.molgenis.emx2.datamodels.beacon.BeaconTestUtil.mockIndividualsPostRequestVp;
import static org.molgenis.emx2.sql.SqlDatabase.ANONYMOUS;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import io.javalin.http.Context;
import java.util.HashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.beaconv2.EntryType;
import org.molgenis.emx2.beaconv2.QueryEntryType;
import org.molgenis.emx2.beaconv2.requests.BeaconRequestBody;
import org.molgenis.emx2.datamodels.TestLoaders;

class BeaconAuthorityTests extends TestLoaders {

  static final Username VIEWER_TEST_USER = new Username("VIEWER_TEST_USER");
  static final Username AGGREGATOR_TEST_USER = new Username("AGGREGATOR_TEST_USER");
  static final Username COUNT_TEST_USER = new Username("COUNT_TEST_USER");
  static final Username EXISTS_TEST_USER = new Username("EXISTS_TEST_USER");
  static final Username INDIVIDUALS_TEST_USER = new Username("INDIVIDUALS_TEST_USER");
  static final String INDIVIDUALS_READER = "IndividualsReader";
  static final Username RANGE_TEST_USER = new Username("RANGE_TEST_USER");

  @BeforeAll
  void addTestUsers() {
    patientRegistry.addMember(VIEWER_TEST_USER, VIEWER.toString());
    patientRegistry.addMember(AGGREGATOR_TEST_USER, AGGREGATOR.toString());
    patientRegistry.addMember(COUNT_TEST_USER, COUNT.toString());
    patientRegistry.addMember(EXISTS_TEST_USER, EXISTS.toString());
    patientRegistry.addMember(RANGE_TEST_USER, RANGE.toString());
    patientRegistry.removeMember(ANONYMOUS);
    database.setActiveUser(VIEWER_TEST_USER);
  }

  @AfterAll
  void after() {
    database.becomeAdmin();
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    patientRegistry.addMember(ANONYMOUS, VIEWER.toString());
  }

  @Test
  void testRecordQueryAsViewerUser_tenRecords() {
    database.setActiveUser(VIEWER_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    Context request = mockEntryTypeRequestRegular(EntryType.INDIVIDUALS.getId(), new HashMap<>());
    BeaconRequestBody requestBody = new BeaconRequestBody(request);

    QueryEntryType queryEntryType = new QueryEntryType(requestBody);
    JsonNode json = queryEntryType.query(patientRegistry);
    JsonNode results = json.get("response").get("resultSets").get(0).get("results");

    assertEquals(10, results.size());
  }

  @Test
  void queryRestoresSharedDatabase() {
    database.setActiveUser(VIEWER_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    assertFalse(database.isAdmin());

    Context request = mockEntryTypeRequestRegular(EntryType.INDIVIDUALS.getId(), new HashMap<>());
    QueryEntryType queryEntryType = new QueryEntryType(new BeaconRequestBody(request));
    queryEntryType.query(patientRegistry);

    assertEquals(VIEWER_TEST_USER, database.getActiveUsername());
  }

  @Test
  void templateLookupRunsInsideTransaction() {
    database.becomeAdmin();
    Schema spySchema = spy(database.getSchema(PATIENT_REGISTRY));
    Database spyDatabase = spy(spySchema.getDatabase());
    doReturn(spyDatabase).when(spySchema).getDatabase();

    Context request = mockEntryTypeRequestRegular(EntryType.INDIVIDUALS.getId(), new HashMap<>());
    new QueryEntryType(new BeaconRequestBody(request)).query(spySchema);

    verify(spyDatabase, atLeastOnce()).tx(any());
  }

  @Test
  void queryUsesTemplateMatchingSchemaAndEndpoint() {
    database.becomeAdmin();
    Table templates = database.getSchema(SYSTEM_SCHEMA).getTable("Templates");
    Row otherSchema =
        row(
            "endpoint", "beacon_individuals",
            "schema", "otherSchema",
            "template", "{\"applied\": \"otherSchema\"}");
    Row otherEndpoint =
        row(
            "endpoint", "beacon_cohorts",
            "schema", PATIENT_REGISTRY,
            "template", "{\"applied\": \"otherEndpoint\"}");
    Row matching =
        row(
            "endpoint", "beacon_individuals",
            "schema", PATIENT_REGISTRY,
            "template", "{\"applied\": \"schemaTemplate\"}");
    templates.insert(otherSchema, otherEndpoint, matching);
    try {
      patientRegistry = database.getSchema(PATIENT_REGISTRY);
      Context request = mockEntryTypeRequestRegular(EntryType.INDIVIDUALS.getId(), new HashMap<>());
      JsonNode json = new QueryEntryType(new BeaconRequestBody(request)).query(patientRegistry);

      assertEquals("schemaTemplate", json.get("applied").textValue());
    } finally {
      templates.delete(otherSchema, otherEndpoint, matching);
    }
  }

  @Test
  void testRecordQueryAsAggregateUser_noRecords() {
    database.setActiveUser(AGGREGATOR_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    Context request = mockEntryTypeRequestRegular(EntryType.INDIVIDUALS.getId(), new HashMap<>());
    BeaconRequestBody requestBody = new BeaconRequestBody(request);

    QueryEntryType queryEntryType = new QueryEntryType(requestBody);
    JsonNode json = queryEntryType.query(patientRegistry);
    JsonNode resultsSets = json.get("response").get("resultSets");

    assertEquals(0, resultsSets.size());
  }

  @Test
  void testCountQueryAsAggregatorUser() throws JsonProcessingException {
    database.setActiveUser(AGGREGATOR_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    BeaconRequestBody beaconRequest =
        mockIndividualsPostRequestRegular(
            """
                          {
                            "query": {
                              "requestedGranularity": "count"
                            }
                          }""");
    QueryEntryType queryEntryType = new QueryEntryType(beaconRequest);
    JsonNode json = queryEntryType.query(patientRegistry);
    assertTrue(json.get("responseSummary").get("exists").booleanValue());
    JsonNode resultSet = json.get("response").get("resultSets").get(0);
    assertEquals(30, resultSet.get("resultsCount").intValue());
    assertEquals(
        21, resultSet.get("info").get("resultCountDescription").get("minRange").intValue());
    assertNull(resultSet.get("results"));
  }

  @Test
  void aFilterOnALinkedTable_countsForAnAggregator_andSkipsTheSchemaWithoutARoleOnThatTable()
      throws JsonProcessingException {
    assertEquals(10, countDiagnosedAtTheAgeOfTwoAs(AGGREGATOR_TEST_USER, "count"));

    database.becomeAdmin();
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    patientRegistry.createRole(INDIVIDUALS_READER);
    try {
      patientRegistry.grant(
          INDIVIDUALS_READER, new TablePermission(EntryType.INDIVIDUALS.getId()).select(true));
      patientRegistry.addMember(INDIVIDUALS_TEST_USER, INDIVIDUALS_READER);
      assertEquals(0, countDiagnosedAtTheAgeOfTwoAs(INDIVIDUALS_TEST_USER, "count"));
      database.becomeAdmin();
      database.getSchema(PATIENT_REGISTRY).addMember(INDIVIDUALS_TEST_USER, COUNT.toString());
      assertEquals(2, countDiagnosedAtTheAgeOfTwoAs(INDIVIDUALS_TEST_USER, "count"));
      assertEquals(0, countDiagnosedAtTheAgeOfTwoAs(INDIVIDUALS_TEST_USER, "record"));
    } finally {
      database.becomeAdmin();
      patientRegistry = database.getSchema(PATIENT_REGISTRY);
      patientRegistry.removeMember(INDIVIDUALS_TEST_USER);
      patientRegistry.deleteRole(INDIVIDUALS_READER);
    }
  }

  @Test
  void aFilterOnAColumnThatTheSchemaDoesNotHave_isAnError_andNotZeroFound()
      throws JsonProcessingException {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(BeaconAuthorityTests.class.getSimpleName());
    schema.create(TableMetadata.table(EntryType.INDIVIDUALS.getId(), new Column("id").setPkey()));
    QueryEntryType query = new QueryEntryType(diagnosedAtTheAgeOfTwo("count"));
    MolgenisException failure = assertThrows(MolgenisException.class, () -> query.query(schema));
    assertTrue(failure.getMessage().contains("Validation error"), failure.getMessage());
  }

  private int countDiagnosedAtTheAgeOfTwoAs(Username user, String granularity)
      throws JsonProcessingException {
    database.setActiveUser(user);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    JsonNode json = new QueryEntryType(diagnosedAtTheAgeOfTwo(granularity)).query(patientRegistry);
    return json.get("responseSummary").get("numTotalResults").intValue();
  }

  private static BeaconRequestBody diagnosedAtTheAgeOfTwo(String granularity)
      throws JsonProcessingException {
    return mockIndividualsPostRequestVp(
        """
          {
            "query": {
              "requestedGranularity": "%s",
              "filters": [{ "id": "ncit:C156420", "value": 2, "operator": "=" }]
            }
          }"""
            .formatted(granularity));
  }

  @Test
  void testCountQueryAsExistsUser_noRecords() throws JsonProcessingException {
    database.setActiveUser(EXISTS_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    BeaconRequestBody beaconRequest =
        mockIndividualsPostRequestRegular(
            """
                          {
                            "query": {
                              "requestedGranularity": "count"
                            }
                          }""");
    QueryEntryType queryEntryType = new QueryEntryType(beaconRequest);
    JsonNode json = queryEntryType.query(patientRegistry);
    assertFalse(json.get("responseSummary").get("exists").booleanValue());
    assertEquals(0, json.get("responseSummary").get("numTotalResults").intValue());
  }

  @Test
  void testExistsQueryAsExistsUser_true() throws JsonProcessingException {
    database.setActiveUser(EXISTS_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    BeaconRequestBody beaconRequest =
        mockIndividualsPostRequestRegular(
            """
                          {
                            "query": {
                              "requestedGranularity": "boolean"
                            }
                          }""");
    QueryEntryType queryEntryType = new QueryEntryType(beaconRequest);
    JsonNode json = queryEntryType.query(patientRegistry);
    assertTrue(json.get("responseSummary").get("exists").booleanValue());
    assertFalse(json.get("response").get("resultSets").get(0).has("resultsCount"));
    assertTrue(json.get("response").get("resultSets").get(0).get("exists").booleanValue());
  }

  @Test
  void testRecordQueryAsExistsUser_noRecords() {
    database.setActiveUser(EXISTS_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    Context request = mockEntryTypeRequestRegular(EntryType.INDIVIDUALS.getId(), new HashMap<>());
    BeaconRequestBody requestBody = new BeaconRequestBody(request);

    QueryEntryType queryEntryType = new QueryEntryType(requestBody);
    JsonNode json = queryEntryType.query(patientRegistry);
    JsonNode resultsSets = json.get("response").get("resultSets");

    assertEquals(0, resultsSets.size());
  }

  @Test
  void testCountQueryAsRangeUser_range() throws JsonProcessingException {
    database.setActiveUser(RANGE_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    BeaconRequestBody beaconRequestBody =
        mockIndividualsPostRequestRegular(
            """
              {
                "query": {
                  "requestedGranularity": "count"
                }
              }""");
    QueryEntryType queryEntryType = new QueryEntryType(beaconRequestBody);
    JsonNode json = queryEntryType.query(patientRegistry);
    assertTrue(json.get("responseSummary").get("exists").booleanValue());
    JsonNode resultSet = json.get("response").get("resultSets").get(0);
    assertTrue(resultSet.has("resultsCount"));
    assertEquals(30, resultSet.get("resultsCount").intValue());
    assertEquals(
        30, resultSet.get("info").get("resultCountDescription").get("maxRange").intValue());
    assertEquals(
        21, resultSet.get("info").get("resultCountDescription").get("minRange").intValue());
  }

  @Test
  void testCountQueryAsCountUser_fiveResults() throws JsonProcessingException {
    database.setActiveUser(COUNT_TEST_USER);
    patientRegistry = database.getSchema(PATIENT_REGISTRY);
    BeaconRequestBody beaconRequestBody =
        mockIndividualsPostRequestRegular(
            """
              {
                "query": {
                  "requestedGranularity": "count"
                }
              }""");
    QueryEntryType queryEntryType = new QueryEntryType(beaconRequestBody);
    JsonNode json = queryEntryType.query(patientRegistry);
    assertTrue(json.get("responseSummary").get("exists").booleanValue());
    JsonNode resultSet = json.get("response").get("resultSets").get(0);
    assertTrue(resultSet.has("resultsCount"));
    assertEquals(23, resultSet.get("resultsCount").intValue());
  }
}
