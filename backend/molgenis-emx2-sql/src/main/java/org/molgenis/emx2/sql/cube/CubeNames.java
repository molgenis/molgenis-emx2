package org.molgenis.emx2.sql.cube;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** Gives each SQL name once: a name used twice, or over 63 bytes, gets a number suffix. */
class CubeNames {

  private static final int MAX_BYTES = 63;

  private final Set<String> used = new HashSet<>();

  String unique(String name) {
    String result = name;
    for (int number = 2; bytes(result) > MAX_BYTES || !used.add(result); number++) {
      String suffix = "_" + number;
      String start = name;
      while (bytes(start + suffix) > MAX_BYTES) {
        start = start.substring(0, start.length() - 1);
      }
      result = start + suffix;
    }
    return result;
  }

  private static int bytes(String name) {
    return name.getBytes(StandardCharsets.UTF_8).length;
  }
}
