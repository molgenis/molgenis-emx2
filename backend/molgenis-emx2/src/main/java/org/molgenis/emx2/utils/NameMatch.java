package org.molgenis.emx2.utils;

import java.util.Locale;

public final class NameMatch {

  private NameMatch() {}

  public static String fold(String name) {
    return name.replace(" ", "").toLowerCase(Locale.ROOT);
  }

  public static boolean sameName(String first, String second) {
    return fold(first).equals(fold(second));
  }
}
