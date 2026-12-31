package org.molgenis.emx2.datamodels.beacon.entrytypes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.datamodels.beacon.BeaconTestUtil.mockIndividualsPostRequestRegular;
import static org.molgenis.emx2.sql.SqlDatabase.ANONYMOUS;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.beaconv2.EntryType;
import org.molgenis.emx2.beaconv2.QueryEntryType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class BeaconCountRangeTest {

  private static final String SCHEMA_NAME = BeaconCountRangeTest.class.getSimpleName();
  private static final String INDIVIDUALS = EntryType.INDIVIDUALS.getId();
  private static final String READER = "Reader";
  private static final Username USER = new Username(SCHEMA_NAME + "_user");
  private static final int NUMBER_OF_INDIVIDUALS = 27;

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    if (!database.hasUser(USER)) {
      database.addUser(USER);
    }
  }

  @Test
  void rangeWithSelectOnTheTable_getsAnExactCountWithoutARange() throws JsonProcessingException {
    Schema schema = createSchema("_select");
    schema.createRole(READER);
    schema.grant(READER, new TablePermission(INDIVIDUALS).select(true));
    schema.addMember(USER, READER);
    schema.addMember(USER, Privileges.RANGE.toString());

    assertExactCount(countAsUser(schema));
  }

  @Test
  void rangeWithViewerThroughAnonymous_getsAnExactCountWithoutARange()
      throws JsonProcessingException {
    Schema schema = createSchema("_viewer");
    schema.addMember(USER, Privileges.RANGE.toString());
    schema.addMember(ANONYMOUS, Privileges.VIEWER.toString());

    assertExactCount(countAsUser(schema));
  }

  @Test
  void rangeThroughAnonymous_getsARoundedCountWithItsRange() throws JsonProcessingException {
    Schema schema = createSchema("_anonymous");
    schema.addMember(ANONYMOUS, Privileges.RANGE.toString());

    JsonNode resultSet = countAsUser(schema);

    assertEquals(30, resultSet.get("resultsCount").intValue());
    JsonNode range = resultSet.at("/info/resultCountDescription");
    assertEquals(21, range.path("minRange").intValue(), resultSet.toString());
    assertEquals(30, range.path("maxRange").intValue(), resultSet.toString());
  }

  private static Schema createSchema(String suffix) {
    Schema schema = database.dropCreateSchema(SCHEMA_NAME + suffix);
    schema.create(table(INDIVIDUALS, column("id").setPkey()));
    schema
        .getTable(INDIVIDUALS)
        .insert(
            IntStream.range(0, NUMBER_OF_INDIVIDUALS)
                .mapToObj(number -> row("id", "individual" + number))
                .toArray(Row[]::new));
    return schema;
  }

  private static JsonNode countAsUser(Schema schema) throws JsonProcessingException {
    QueryEntryType query =
        new QueryEntryType(
            mockIndividualsPostRequestRegular(
                """
                { "query": { "requestedGranularity": "count" } }"""));
    try {
      database.setActiveUser(USER);
      return query.query(database.getSchema(schema.getName())).at("/response/resultSets/0");
    } finally {
      database.becomeAdmin();
    }
  }

  private static void assertExactCount(JsonNode resultSet) {
    assertEquals(NUMBER_OF_INDIVIDUALS, resultSet.get("resultsCount").intValue());
    assertTrue(resultSet.at("/info/resultCountDescription").isMissingNode(), resultSet.toString());
  }
}
