package org.molgenis.emx2.datamodels;

import org.junit.jupiter.api.*;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.TestDatabaseFactory;

@TestMethodOrder(MethodOrderer.MethodName.class)
@Tag("slow")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TestLoaders {

  public static final String DATA_CATALOGUE = "catalogue";
  public static final String COHORT_STAGING = "CohortStaging";
  public static final String NETWORK_STAGING = "NetworkStaging";
  public static final String RWE_STAGING = "RWEStaging";
  public static final String DATA_CATALOGUE_AGGREGATES = "AggregatesTest";
  public static final String DIRECTORY_TEST = "DirectoryTest";
  public static final String DIRECTORY_STAGING = "DirectoryStaging";
  public static final String FAIR_GENOMES = "FAIRGenomesTest";
  public static final String PORTAL_TEST = "PortalTest";
  public static final String PROJECT_MANAGER = "ProjectManager";
  public static final String CATALOGUE_ONTOLOGIES = "CatalogueOntologies";
  public static final String DIRECTORY_ONTOLOGIES = "DirectoryOntologies";
  public static final String DASHBOARD_TEST = "UiDashboardTest";
  public static final String PATIENT_REGISTRY_DEMO = "patientRegistryDemo";
  public static final String PATIENT_REGISTRY = "patientRegistry";
  public static final String PAGES_SCHEMA = "pagesSchema";
  public static final String PATIENT_REGISTRY_BETA_TEST = "PatientRegistryBetaTest";
  public static final String PATIENT_REGISTRY_BETA_TEST_JOIN = PATIENT_REGISTRY_BETA_TEST + "_join";
  public static final String PATIENT_REGISTRY_BETA_TEST_COPY = PATIENT_REGISTRY_BETA_TEST + "_copy";
  public static final String VCF_API_TEST = "VcfApiTest";
  public static final String VCF_API_TEST_PLAIN = VCF_API_TEST + "_plain";
  public static final String BEACON_COUNTS_TEST = "BeaconCountsTest";
  public static final String BEACON_COUNTS_TEST_PLAIN = BEACON_COUNTS_TEST + "_plain";
  public static final String BEACON_COUNTS_TEST_LOAD = BEACON_COUNTS_TEST + "_load";
  public static final String BEACON_COUNTS_TEST_ODD = BEACON_COUNTS_TEST + "_odd";
  public static final String BEACON_COUNTS_TEST_REGION = BEACON_COUNTS_TEST + "_region";
  public static final String BEACON_COUNTS_TEST_NOSTOP = BEACON_COUNTS_TEST + "_nostop";

  public static final String LENS_API_TEST = "LensApiTest";
  public static final String LENS_API_TEST_PLAIN = LENS_API_TEST + "_plain";
  public static final String LENS_COUNTS_TEST = "LensCountsTest";
  public static final String LENS_COUNTS_TEST_DEMO = LENS_COUNTS_TEST + "_demo";

  protected static Database database;

  protected static Schema dataCatalogue;
  protected static Schema cohortStaging;
  protected static Schema networkStaging;
  protected static Schema rweStaging;
  protected static Schema directory;
  protected static Schema FAIRGenomesSchema;
  protected static Schema projectManagerSchema;
  protected static Schema directoryStaging;
  protected static Schema dashboard;
  protected static Schema patientRegistryDemo;
  protected static Schema patientRegistry;
  protected static Schema pagesSchema;

  @BeforeAll
  public void setup() {
    if (database == null) {

      database = TestDatabaseFactory.getTestDatabase();
      // prevent previous dangling test results
      database.dropSchemaIfExists(PORTAL_TEST);
      database.dropSchemaIfExists(COHORT_STAGING);
      database.dropSchemaIfExists(NETWORK_STAGING);
      database.dropSchemaIfExists(RWE_STAGING);
      database.dropSchemaIfExists(DATA_CATALOGUE);
      database.dropSchemaIfExists(DATA_CATALOGUE_AGGREGATES);
      database.dropSchemaIfExists(DIRECTORY_TEST);
      database.dropSchemaIfExists(DIRECTORY_STAGING);
      database.dropSchemaIfExists(FAIR_GENOMES);
      database.dropSchemaIfExists(PROJECT_MANAGER);
      database.dropSchemaIfExists(DASHBOARD_TEST);
      database.dropSchemaIfExists(PATIENT_REGISTRY_DEMO);
      database.dropSchemaIfExists(PATIENT_REGISTRY);
      database.dropSchemaIfExists(PAGES_SCHEMA);
      database.dropSchemaIfExists(PATIENT_REGISTRY_BETA_TEST);
      database.dropSchemaIfExists(PATIENT_REGISTRY_BETA_TEST_JOIN);
      database.dropSchemaIfExists(PATIENT_REGISTRY_BETA_TEST_COPY);
      database.dropSchemaIfExists(VCF_API_TEST);
      database.dropSchemaIfExists(VCF_API_TEST_PLAIN);
      for (int i = 0; i < 3; i++) {
        database.dropSchemaIfExists(VCF_API_TEST + "_odd" + i);
      }
      database.dropSchemaIfExists(BEACON_COUNTS_TEST);
      database.dropSchemaIfExists(BEACON_COUNTS_TEST_PLAIN);
      database.dropSchemaIfExists(BEACON_COUNTS_TEST_LOAD);
      database.dropSchemaIfExists(BEACON_COUNTS_TEST_ODD);
      database.dropSchemaIfExists(BEACON_COUNTS_TEST_REGION);
      database.dropSchemaIfExists(BEACON_COUNTS_TEST_NOSTOP);
      database.dropSchemaIfExists("BeaconDemoDataTest");
      database.dropSchemaIfExists(LENS_API_TEST);
      database.dropSchemaIfExists(LENS_API_TEST_PLAIN);
      database.dropSchemaIfExists(LENS_COUNTS_TEST);
      database.dropSchemaIfExists(LENS_COUNTS_TEST_DEMO);

      // delete ontologies last
      database.dropSchemaIfExists(DIRECTORY_ONTOLOGIES);
      database.dropSchemaIfExists(CATALOGUE_ONTOLOGIES);

      DataModels.Profile.DATA_CATALOGUE.getImportTask(database, DATA_CATALOGUE, "test", true).run();
      dataCatalogue = database.getSchema(DATA_CATALOGUE);
      DataModels.Profile.DATA_CATALOGUE_COHORT_STAGING
          .getImportTask(database, COHORT_STAGING, "test", true)
          .run();
      cohortStaging = database.getSchema(COHORT_STAGING);
      DataModels.Profile.DATA_CATALOGUE_NETWORK_STAGING
          .getImportTask(database, NETWORK_STAGING, "test", true)
          .run();
      networkStaging = database.getSchema(NETWORK_STAGING);
      DataModels.Profile.DATA_CATALOGUE_RWE_STAGING
          .getImportTask(database, RWE_STAGING, "test", true)
          .run();
      rweStaging = database.getSchema(RWE_STAGING);
      DataModels.Regular.PROJECTMANAGER
          .getImportTask(database, PROJECT_MANAGER, "test", true)
          .run();
      projectManagerSchema = database.getSchema(PROJECT_MANAGER);
      DataModels.Regular.BIOBANK_DIRECTORY
          .getImportTask(database, DIRECTORY_TEST, "test", true)
          .run();
      directory = database.getSchema(DIRECTORY_TEST);
      DataModels.Regular.BIOBANK_DIRECTORY_STAGING
          .getImportTask(database, DIRECTORY_STAGING, "test", false)
          .run();
      directoryStaging = database.getSchema(DIRECTORY_STAGING);
      DataModels.Profile.UI_DASHBOARD.getImportTask(database, DASHBOARD_TEST, "test", true).run();
      dashboard = database.getSchema(DASHBOARD_TEST);
      DataModels.Profile.PATIENT_REGISTRY
          .getImportTask(database, PATIENT_REGISTRY, "test", true)
          .run();
      patientRegistry = database.getSchema(PATIENT_REGISTRY);
      DataModels.Regular.PATIENT_REGISTRY_DEMO
          .getImportTask(database, PATIENT_REGISTRY_DEMO, "test", true)
          .run();
      patientRegistryDemo = database.getSchema(PATIENT_REGISTRY_DEMO);
      DataModels.Profile.MG_CMS.getImportTask(database, PAGES_SCHEMA, "test", true).run();
      pagesSchema = database.getSchema(PAGES_SCHEMA);
      // This profile is broken
      //      FAIRGenomesSchema = database.createSchema(FAIR_GENOMES);
      //      DataModels.Profile.FAIR_GENOMES.getImportTask(FAIRGenomesSchema, true).run();
    }
  }
}
