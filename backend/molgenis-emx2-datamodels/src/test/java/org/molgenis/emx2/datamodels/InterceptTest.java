package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Schema;

public class InterceptTest extends TestLoaders {
  @Test
  public void interceptDemoTestLoader() {
    for (String table : List.of("Participants", "Samples", "Relatives", "Q_DEMO_PROBAND")) {
      assertFalse(intercept.getTable(table).retrieveRows().isEmpty(), table + " holds no row");
    }
  }

  @Test
  public void interceptCatalogueDemoTestLoader() {
    Schema schema = interceptCatalogue;
    for (String table :
        List.of("Collections", "Networks", "Collection events", "Tables", "Variables")) {
      assertFalse(schema.getTable(table).retrieveRows().isEmpty(), table + " holds no row");
    }
    assertEquals(1, schema.getTable("Collections").retrieveRows().size());
  }
}
