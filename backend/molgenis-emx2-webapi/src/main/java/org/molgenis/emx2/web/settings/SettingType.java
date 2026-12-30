package org.molgenis.emx2.web.settings;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

enum SettingType {
  STRING,
  TEXT,
  INT,
  BOOL,
  EMAIL,
  HYPERLINK,
  ENUM,
  PARTS,
  HEADING;

  /** The types a definition may give a setting; a heading is its own kind of entry. */
  static Optional<SettingType> of(String typeName) {
    return Arrays.stream(values())
        .filter(type -> type != HEADING)
        .filter(type -> type.name().toLowerCase(Locale.ROOT).equals(typeName))
        .findFirst();
  }
}
