package org.molgenis.emx2.web.settings;

import static org.molgenis.emx2.utils.TypeUtils.convertToCamelCase;

import java.util.List;

record Setting(
    String name,
    SettingType type,
    String label,
    String description,
    boolean required,
    List<String> values,
    String defaultValue,
    String refTable,
    String heading) {

  String id() {
    return convertToCamelCase(name);
  }

  boolean isHeading() {
    return type == SettingType.HEADING;
  }
}
