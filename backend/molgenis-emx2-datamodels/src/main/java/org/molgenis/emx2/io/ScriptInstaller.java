package org.molgenis.emx2.io;

import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import org.molgenis.emx2.BinaryFileWrapper;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvFilesClasspath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Upserts the rows of a classpath {@code Scripts.csv} into the Scripts table of the system schema.
 */
final class ScriptInstaller {
  private static final Logger logger = LoggerFactory.getLogger(ScriptInstaller.class);
  private static final String SCRIPTS = "Scripts";
  private static final String EXTRA_FILE = "extraFile";
  private static final String ZIP_MIMETYPE = "application/zip";

  private ScriptInstaller() {}

  static void install(Database database, String location) {
    if (!database.hasSchema(SYSTEM_SCHEMA)
        || !database.getSchema(SYSTEM_SCHEMA).getTableNames().contains(SCRIPTS)) {
      logger.info(
          "No {} table in {}, so the scripts in {} are not installed",
          SCRIPTS,
          SYSTEM_SCHEMA,
          location);
      return;
    }
    TableStoreForCsvFilesClasspath store = new TableStoreForCsvFilesClasspath(location);
    database.tx(
        db -> {
          db.becomeAdmin();
          Table scripts = db.getSchema(SYSTEM_SCHEMA).getTable(SCRIPTS);
          for (Row row : store.readTable(SCRIPTS)) {
            String file = row.getString(EXTRA_FILE);
            row.set(
                EXTRA_FILE, new BinaryFileWrapper(ZIP_MIMETYPE, file, read(location + "/" + file)));
            scripts.save(row);
          }
        });
  }

  private static byte[] read(String path) {
    try (InputStream stream = ScriptInstaller.class.getResourceAsStream("/" + path)) {
      return Objects.requireNonNull(stream, path + " is not on the classpath").readAllBytes();
    } catch (IOException | NullPointerException e) {
      throw new MolgenisException("Reading " + path + " failed: " + e.getMessage(), e);
    }
  }
}
