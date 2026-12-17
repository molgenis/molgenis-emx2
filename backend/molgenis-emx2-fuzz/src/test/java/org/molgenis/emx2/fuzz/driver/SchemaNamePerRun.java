package org.molgenis.emx2.fuzz.driver;

import java.util.HexFormat;
import java.util.Random;
import java.util.regex.Pattern;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gives each fuzz run its own schema names, so a schema left broken by an earlier run cannot block
 * a new one. The suffix is chosen once per JVM and kept apart from jqwik's random source, so it
 * does not change which inputs a seed generates.
 */
public final class SchemaNamePerRun {

  private static final Logger logger = LoggerFactory.getLogger(SchemaNamePerRun.class);

  private static final String RUN_SUFFIX =
      HexFormat.of().toHexDigits((short) new Random().nextInt());

  private SchemaNamePerRun() {}

  /** For example {@code FuzzCrashFree_a3f9}. EMX2 allows at most 31 characters. */
  public static String of(String baseName) {
    return baseName + "_" + RUN_SUFFIX;
  }

  /**
   * Drops the schemas of earlier runs for this base name, such as {@code FuzzCrashFree_c5ef}. A
   * schema that cannot be dropped is logged and skipped.
   */
  public static void dropEarlierRuns(Database database, String baseName) {
    Pattern earlierRun = Pattern.compile(Pattern.quote(baseName) + "_[0-9a-f]{4}");
    String currentRun = of(baseName);

    for (String schemaName : database.getSchemaNames()) {
      if (!earlierRun.matcher(schemaName).matches() || schemaName.equals(currentRun)) {
        continue;
      }

      try {
        database.dropSchemaIfExists(schemaName);
      } catch (MolgenisException e) {
        logger.warn(
            "Could not drop schema [{}] of an earlier fuzz run, likely an EMX2 bug: {}",
            schemaName,
            e.getMessage());
      }
    }
  }
}
