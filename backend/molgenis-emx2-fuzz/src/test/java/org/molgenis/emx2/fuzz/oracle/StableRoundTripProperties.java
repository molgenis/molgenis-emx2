package org.molgenis.emx2.fuzz.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tag;
import net.jqwik.api.lifecycle.BeforeContainer;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.fuzz.driver.GraphqlDriver;
import org.molgenis.emx2.fuzz.driver.GraphqlResponse;
import org.molgenis.emx2.fuzz.driver.SchemaNamePerRun;
import org.molgenis.emx2.fuzz.generator.FuzzCaseGenerator;
import org.molgenis.emx2.fuzz.model.FuzzCase;
import org.molgenis.emx2.fuzz.model.FuzzTable;
import org.molgenis.emx2.sql.TestDatabaseFactory;

/**
 * After one round trip through EMX2 the data is stable: writing the rows that were read back into a
 * fresh schema, and reading again, gives exactly the same rows. EMX2 may convert values on the
 * first write; it must not keep changing them.
 */
@Tag("fuzz")
class StableRoundTripProperties {

  private static final String BASE_NAME = "FuzzStableRoundTrip";

  private static GraphqlDriver driver;

  @BeforeContainer
  static void createDriver() {
    Database database = TestDatabaseFactory.getTestDatabase();
    SchemaNamePerRun.dropEarlierRuns(database, BASE_NAME);
    driver = new GraphqlDriver(database, SchemaNamePerRun.of(BASE_NAME));
  }

  @Property
  void writingReadBackRowsAgainChangesNothing(@ForAll("fuzzCases") FuzzCase fuzzCase) {
    FuzzTable table = fuzzCase.table();

    List<Map<String, Object>> firstRead = roundTrip(table, fuzzCase.rows());
    List<Map<String, Object>> secondRead = roundTrip(table, firstRead);

    assertEquals(firstRead, secondRead);
  }

  /** Writes the rows into a freshly created schema and reads them back. */
  private static List<Map<String, Object>> roundTrip(
      FuzzTable table, List<Map<String, Object>> rows) {
    driver.createSchema(table);

    GraphqlResponse insert = driver.insert(table, rows);
    assertEquals(List.of(), insert.errorMessages(), "valid rows were rejected");

    GraphqlResponse read = driver.read(table);
    assertEquals(List.of(), read.errorMessages(), "reading the rows failed");

    return read.rows(table);
  }

  @Provide
  Arbitrary<FuzzCase> fuzzCases() {
    return FuzzCaseGenerator.fuzzCases();
  }
}
