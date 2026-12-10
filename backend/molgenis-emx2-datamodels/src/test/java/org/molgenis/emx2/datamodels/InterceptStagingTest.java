package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import org.junit.jupiter.api.Test;

public class InterceptStagingTest extends TestLoaders {
  @Test
  public void interceptStagingDemoTestLoader() {
    Collection<String> tables = interceptStaging.getTableNames();
    assertEquals(17, tables.size());
    for (String table : tables) {
      assertTrue(
          interceptStaging.getTable(table).retrieveRows().size() > 0, table + " holds no row");
    }
  }
}
