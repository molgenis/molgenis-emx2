package org.molgenis.emx2.datamodels;

import org.molgenis.emx2.io.ImportDataModelTask;
import org.molgenis.emx2.io.MolgenisIO;
import org.molgenis.emx2.io.SchemaLoaderSettings;

public class OmopDemoLoader extends ImportDataModelTask {

  private static final String DEMO = "_demodata/applications/omop_synthea_derived";

  public OmopDemoLoader(SchemaLoaderSettings schemaLoaderSettings) {
    super(schemaLoaderSettings);
  }

  @Override
  public void run() {
    this.start();
    MolgenisIO.fromClasspathDirectory(DEMO, getSchema(), false);
    this.complete();
  }
}
