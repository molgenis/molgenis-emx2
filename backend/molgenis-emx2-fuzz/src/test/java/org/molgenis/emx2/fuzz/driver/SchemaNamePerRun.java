package org.molgenis.emx2.fuzz.driver;

import java.util.HexFormat;
import java.util.Random;

/**
 * Gives each fuzz run its own schema names, so a schema left broken by an earlier run cannot block
 * a new one. The suffix is chosen once per JVM and kept apart from jqwik's random source, so it
 * does not change which inputs a seed generates.
 */
public final class SchemaNamePerRun {

  private static final String RUN_SUFFIX =
      HexFormat.of().toHexDigits((short) new Random().nextInt());

  private SchemaNamePerRun() {}

  /** For example {@code FuzzCrashFree_a3f9}. EMX2 allows at most 31 characters. */
  public static String of(String baseName) {
    return baseName + "_" + RUN_SUFFIX;
  }
}
