package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.rdf.CustomAssertions.adheresToShacl;

import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;

public class CatalogueTest extends TestLoaders {

  @Test
  void test06DataCatalogueLoader() throws Exception {
    assertEquals(30, dataCatalogue.getTableNames().size());

    Column rwdType = dataCatalogue.getTable("Collections").getMetadata().getColumn("rwd type");
    assertEquals("rwdType", rwdType.getIdentifier());
    assertEquals("RWD type", rwdType.getLabel());
    assertEquals(ColumnType.ONTOLOGY, rwdType.getColumnType());
    assertEquals("RWD types", rwdType.getRefTableName());

    // check compliance - when compliant, add: DCAT_AP_SHACL_FILES and HEALTH_RI_V2_SHACL_FILES
    adheresToShacl(dataCatalogue, "ejp-rd-vp");
    adheresToShacl(dataCatalogue, "hri-v2.1.0");
  }

  @Test
  public void test07DataCatalogueCohortStagingLoader() {
    assertEquals(23, cohortStaging.getTableNames().size());
  }

  @Test
  public void test08DataCatalogueRWEStagingLoader() {
    assertEquals(21, rweStaging.getTableNames().size());
  }

  @Test
  public void test08DataCatalogueNetworkStagingLoader() {
    assertEquals(16, networkStaging.getTableNames().size());
  }
}
