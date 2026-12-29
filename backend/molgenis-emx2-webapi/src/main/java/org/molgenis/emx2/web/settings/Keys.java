package org.molgenis.emx2.web.settings;

/** What a document is keyed by: names in YAML, ids in JSON. */
enum Keys {
  NAME,
  ID;

  String of(Setting setting) {
    return this == NAME ? setting.name() : setting.id();
  }
}
