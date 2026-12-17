package org.molgenis.emx2.fuzz.generator;

import net.jqwik.api.Arbitrary;
import org.molgenis.emx2.fuzz.model.FuzzCase;
import org.molgenis.emx2.fuzz.model.FuzzTable;

/**
 * Generates fuzz cases: a table from {@link SchemaGenerator} with rows from {@link
 * DataRowGenerator}.
 */
public final class FuzzCaseGenerator {

  private FuzzCaseGenerator() {}

  public static Arbitrary<FuzzCase> fuzzCases() {
    return SchemaGenerator.tables().flatMap(FuzzCaseGenerator::withRows);
  }

  private static Arbitrary<FuzzCase> withRows(FuzzTable table) {
    return DataRowGenerator.rows(table).map(rows -> new FuzzCase(table, rows));
  }
}
