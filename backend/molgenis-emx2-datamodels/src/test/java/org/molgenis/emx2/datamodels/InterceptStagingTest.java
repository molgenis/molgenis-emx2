package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Collection;
import org.junit.jupiter.api.Test;

public class InterceptStagingTest extends TestLoaders {
  @Test
  public void interceptStagingDemoTestLoader() {
    Collection<String> tables = interceptStaging.getTableNames();
    assertEquals(17, tables.size());
    for (String table : tables) {
      assertFalse(
          interceptStaging.getTable(table).retrieveRows().isEmpty(), table + " holds no row");
    }
  }
}
