package org.molgenis.emx2.fuzz.generator;

import net.jqwik.api.Arbitrary;
import org.molgenis.emx2.fuzz.model.FuzzCase;

/**
 * Generates fuzz cases: a table from {@link SchemaGenerator} with rows from {@link
 * DataRowGenerator}.
 */
public final class FuzzCaseGenerator {

  private FuzzCaseGenerator() {}

  public static Arbitrary<FuzzCase> fuzzCases() {
    return SchemaGenerator.tables()
        .flatMap(table -> DataRowGenerator.rows(table).map(rows -> new FuzzCase(table, rows)));
  }
}
