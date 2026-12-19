package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnDisplay;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.datamodels.profiles.SchemaFromProfile;

class DataCatalogueColumnDisplayTest {

  @Test
  void dataCatalogueModelDeclaresDisplaysAndSubclassesInheritThem() {
    SchemaMetadata schema = new SchemaFromProfile("_profiles/DataCatalogue.yaml").create();

    assertEquals(
        ColumnDisplay.TITLE, schema.getTableMetadata("Resources").getColumn("name").getDisplay());
    assertEquals(
        ColumnDisplay.TITLE, schema.getTableMetadata("Collections").getColumn("name").getDisplay());
  }
}
