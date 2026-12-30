package org.molgenis.emx2;

import static org.molgenis.emx2.ColumnType.BOOL;

import java.util.function.UnaryOperator;
import org.molgenis.emx2.datamodels.BiobankDirectoryLoader;
import org.molgenis.emx2.datamodels.DataModels;
import org.molgenis.emx2.datamodels.PatientRegistryDemoLoader;
import org.molgenis.emx2.io.SchemaLoaderSettings;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.utils.BasePath;
import org.molgenis.emx2.utils.EnvironmentProperty;
import org.molgenis.emx2.utils.TypeUtils;
import org.molgenis.emx2.web.MolgenisWebservice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RunMolgenisEmx2 {

  public static final String CATALOGUE_DEMO = "catalogue-demo";
  public static final String DIRECTORY_DEMO = "directory-demo";
  public static final String PET_STORE = "pet store";
  public static final String MG_CMS = "cms";
  private static Logger logger = LoggerFactory.getLogger(RunMolgenisEmx2.class);

  public static final boolean INCLUDE_CATALOGUE_DEMO =
      (Boolean)
          EnvironmentProperty.getParameter(Constants.MOLGENIS_INCLUDE_CATALOGUE_DEMO, false, BOOL);
  public static final boolean INCLUDE_DIRECTORY_DEMO =
      (Boolean)
          EnvironmentProperty.getParameter(Constants.MOLGENIS_INCLUDE_DIRECTORY_DEMO, false, BOOL);
  public static final boolean EXCLUDE_PETSTORE_DEMO =
      (Boolean)
          EnvironmentProperty.getParameter(Constants.MOLGENIS_EXCLUDE_PETSTORE_DEMO, false, BOOL);
  public static final boolean INCLUDE_TYPE_TEST_DEMO =
      (Boolean)
          EnvironmentProperty.getParameter(Constants.MOLGENIS_INCLUDE_TYPE_TEST_DEMO, false, BOOL);
  public static final boolean INCLUDE_CMS =
      (Boolean) EnvironmentProperty.getParameter(Constants.MOLGENIS_INCLUDE_CMS, true, BOOL);
  public static final boolean INCLUDE_PATIENT_REGISTRY_DEMO =
      (Boolean)
          EnvironmentProperty.getParameter(
              Constants.MOLGENIS_INCLUDE_PATIENT_REGISTRY_DEMO, false, BOOL);

  public static final int DEFAULT_HTTP_PORT = 8080;

  public static String environmentLookup(String name) {
    return (String) EnvironmentProperty.getParameter(name, null, ColumnType.STRING);
  }

  public static int resolveHttpPort(String[] args, UnaryOperator<String> environmentLookup) {
    if (args.length >= 1) {
      try {
        return Integer.parseInt(args[0]);
      } catch (NumberFormatException nonNumericArgument) {
        logger.warn("Port number should be an integer, but was: {}", args[0]);
      }
    }
    String configuredPort = environmentLookup.apply(Constants.MOLGENIS_HTTP_PORT);
    if (configuredPort == null) {
      return DEFAULT_HTTP_PORT;
    }
    try {
      return TypeUtils.toInt(configuredPort);
    } catch (Exception unreadableConfiguredPort) {
      throw new MolgenisException(
          "Startup failed: could not read property/env variable " + Constants.MOLGENIS_HTTP_PORT,
          unreadableConfiguredPort);
    }
  }

  public static void main(String[] args) {
    logger.info("Starting MOLGENIS EMX2 Software Version=" + Version.getVersion());

    int port = resolveHttpPort(args, RunMolgenisEmx2::environmentLookup);

    logger.info(
        "with "
            + Constants.MOLGENIS_HTTP_PORT
            + "="
            + port
            + " (change either via java properties or via ENV variables)");

    // a path outside the allowed set must stop the start before the database is touched
    BasePath.get();

    // setup database
    Database database = new SqlDatabase(true);

    // elevate privileges for init
    database.tx(
        db -> {
          db.becomeAdmin();

          if (!EXCLUDE_PETSTORE_DEMO && db.getSchema(PET_STORE) == null) {
            DataModels.Profile.PET_STORE.getImportTask(db, PET_STORE, "", true).run();
            Schema schema = db.getSchema(PET_STORE);
            schema.getDatabase().setUserPassword(new Username("customer"), "customer");
            schema.getDatabase().setUserPassword(new Username("shopmanager"), "shopmanager");
            schema.getDatabase().setUserPassword(new Username("shopowner"), "shopowner");
            schema.getDatabase().setUserPassword(new Username("shopviewer"), "shopviewer");
          }

          if (INCLUDE_TYPE_TEST_DEMO && db.getSchema("type test") == null) {
            DataModels.Profile.TYPE_TEST.getImportTask(db, "type test", "", true).run();
          }

          if (INCLUDE_CATALOGUE_DEMO && db.getSchema(CATALOGUE_DEMO) == null) {
            DataModels.Profile.DATA_CATALOGUE
                .getImportTask(db, CATALOGUE_DEMO, "from DataCatalogue demo data loader", true)
                .run();
          }
          if (INCLUDE_DIRECTORY_DEMO && db.getSchema(DIRECTORY_DEMO) == null) {
            new BiobankDirectoryLoader(
                    new SchemaLoaderSettings(db, DIRECTORY_DEMO, "BBMRI-ERIC Directory Demo", true))
                .setStaging(false)
                .run();
          }

          if (INCLUDE_PATIENT_REGISTRY_DEMO && db.getSchema("patient registry demo") == null) {
            new PatientRegistryDemoLoader(
                    new SchemaLoaderSettings(db, "patient registry demo", "", true))
                .run();
          }

          if (INCLUDE_CMS && db.getSchema(MG_CMS) == null) {
            DataModels.Profile.MG_CMS.getImportTask(db, MG_CMS, "", true).run();
          }
        });

    // start
    new MolgenisWebservice().start(port);
  }
}
