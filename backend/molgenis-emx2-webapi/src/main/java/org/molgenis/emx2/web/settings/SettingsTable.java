package org.molgenis.emx2.web.settings;

import static org.molgenis.emx2.utils.TypeUtils.convertToPascalCase;

import java.util.List;
import java.util.Optional;

record SettingsTable(String name, List<Setting> columns) {

  String id() {
    return convertToPascalCase(name);
  }

  List<Setting> settings() {
    return columns.stream().filter(column -> !column.isHeading()).toList();
  }

  Optional<Setting> find(Keys keys, String key) {
    return settings().stream().filter(setting -> keys.of(setting).equals(key)).findFirst();
  }
}
