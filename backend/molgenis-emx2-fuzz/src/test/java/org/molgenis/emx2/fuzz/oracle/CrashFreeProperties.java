package org.molgenis.emx2.fuzz.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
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
import org.molgenis.emx2.sql.TestDatabaseFactory;

/**
 * EMX2 either accepts a fuzz case or rejects it with its own error; it never fails with an
 * exception it did not handle. The text of error messages is not checked yet.
 */
@Tag("fuzz")
class CrashFreeProperties {

  private static final String BASE_NAME = "FuzzCrashFree";

  private static GraphqlDriver driver;

  @BeforeContainer
  static void createDriver() {
    Database database = TestDatabaseFactory.getTestDatabase();
    SchemaNamePerRun.dropEarlierRuns(database, BASE_NAME);
    driver = new GraphqlDriver(database, SchemaNamePerRun.of(BASE_NAME));
  }

  @Property
  void insertAndReadHandleEveryException(@ForAll("fuzzCases") FuzzCase fuzzCase) {
    driver.createSchema(fuzzCase.table());

    GraphqlResponse insert = driver.insert(fuzzCase.table(), fuzzCase.rows());
    assertEquals(List.of(), insert.unhandledExceptions(), "insert");

    GraphqlResponse read = driver.read(fuzzCase.table());
    assertEquals(List.of(), read.unhandledExceptions(), "read");
  }

  @Provide
  Arbitrary<FuzzCase> fuzzCases() {
    return FuzzCaseGenerator.fuzzCases();
  }
}
