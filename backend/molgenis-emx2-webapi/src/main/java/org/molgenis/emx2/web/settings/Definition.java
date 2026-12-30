package org.molgenis.emx2.web.settings;

import static org.molgenis.emx2.web.settings.ParsedText.child;
import static org.molgenis.emx2.web.settings.ParsedText.item;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.molgenis.emx2.MolgenisException;

/** The platform's tables plus the table Custom of one schema, keyed by table name. */
record Definition(Map<String, SettingsTable> tables) {

  static final String ROOT = "Settings";
  static final String CUSTOM = "Custom";

  private static final String PLATFORM_RESOURCE = "/settings/platform-settings.yaml";
  private static final String TABLES = "tables";
  private static final String COLUMNS = "columns";
  private static final String NAME = "name";
  private static final String TYPE = "type";
  private static final String LABEL = "label";
  private static final String DESCRIPTION = "description";
  private static final String REQUIRED = "required";
  private static final String VALUES = "values";
  private static final String DEFAULT_VALUE = "defaultValue";
  private static final String REF_TABLE = "refTable";
  private static final String HEADING = "heading";
  private static final Set<String> COLUMN_KEYS =
      Set.of(NAME, TYPE, LABEL, DESCRIPTION, REQUIRED, VALUES, DEFAULT_VALUE, REF_TABLE);
  private static final Set<String> HEADING_KEYS = Set.of(HEADING, LABEL, DESCRIPTION);
  private static final Pattern VALID_NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9 _]*");

  SettingsTable root() {
    return tables.get(ROOT);
  }

  SettingsTable custom() {
    return tables.get(CUSTOM);
  }

  static Definition withCustom(ParsedText custom) {
    ParsedText platform = ParsedText.yaml(readPlatform());
    List<SettingsError> errors = new ArrayList<>();
    Map<String, SettingsTable> tables = new LinkedHashMap<>();
    int index = 0;
    for (JsonNode table : platform.root().path(TABLES)) {
      String name = table.path(NAME).asText();
      String path = child(item(TABLES, index), COLUMNS);
      index++;
      tables.put(
          name, new SettingsTable(name, columns(platform, table.path(COLUMNS), path, errors)));
    }
    checkKeys(custom, custom.root(), "", Set.of(COLUMNS), errors);
    tables.put(
        CUSTOM,
        new SettingsTable(CUSTOM, columns(custom, custom.root().path(COLUMNS), COLUMNS, errors)));
    checkReferences(custom, tables, errors);
    if (!errors.isEmpty()) {
      throw new SettingsException(errors);
    }
    return new Definition(tables);
  }

  private static String readPlatform() {
    try (InputStream stream = Definition.class.getResourceAsStream(PLATFORM_RESOURCE)) {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new MolgenisException("Cannot read " + PLATFORM_RESOURCE, e);
    }
  }

  private static List<Setting> columns(
      ParsedText text, JsonNode list, String path, List<SettingsError> errors) {
    List<Setting> result = new ArrayList<>();
    if (!list.isMissingNode() && !list.isArray()) {
      errors.add(text.error(path, "Expected a list of columns"));
    }
    Set<String> ids = new HashSet<>();
    String heading = null;
    for (int i = 0; i < list.size(); i++) {
      JsonNode entry = list.get(i);
      String entryPath = item(path, i);
      boolean isHeading = entry.has(HEADING);
      checkKeys(text, entry, entryPath, isHeading ? HEADING_KEYS : COLUMN_KEYS, errors);
      String name = entry.path(isHeading ? HEADING : NAME).asText();
      if (!VALID_NAME.matcher(name).matches()) {
        errors.add(
            text.error(
                entryPath,
                "A name starts with a letter and has letters, digits, spaces or underscores"));
        continue;
      }
      Setting setting =
          isHeading ? heading(entry, name) : column(text, entry, entryPath, name, heading, errors);
      if (!ids.add(setting.id())) {
        errors.add(text.error(entryPath, "Another entry already has the id " + setting.id()));
      }
      if (isHeading) {
        heading = setting.id();
      }
      result.add(setting);
    }
    return result;
  }

  private static Setting heading(JsonNode entry, String name) {
    return new Setting(
        name,
        SettingType.HEADING,
        entry.path(LABEL).asText(name),
        entry.path(DESCRIPTION).asText(null),
        false,
        List.of(),
        null,
        null,
        null);
  }

  private static Setting column(
      ParsedText text,
      JsonNode entry,
      String path,
      String name,
      String heading,
      List<SettingsError> errors) {
    String typeName = entry.path(TYPE).asText("string");
    SettingType type = SettingType.of(typeName).orElse(null);
    if (type == null) {
      errors.add(text.error(child(path, TYPE), "Unknown type " + typeName));
      type = SettingType.STRING;
    }
    List<String> values = new ArrayList<>();
    entry.path(VALUES).forEach(value -> values.add(value.asText()));
    Setting setting =
        new Setting(
            name,
            type,
            entry.path(LABEL).asText(name),
            entry.path(DESCRIPTION).asText(null),
            entry.path(REQUIRED).asBoolean(false),
            values,
            entry.path(DEFAULT_VALUE).asText(null),
            entry.path(REF_TABLE).asText(null),
            heading);
    checkColumn(text, entry, path, setting, errors);
    return setting;
  }

  private static void checkColumn(
      ParsedText text, JsonNode entry, String path, Setting setting, List<SettingsError> errors) {
    if (entry.has(REQUIRED) && !entry.get(REQUIRED).isBoolean()) {
      errors.add(text.error(child(path, REQUIRED), "required is true or false"));
    }
    if (setting.type() == SettingType.ENUM == setting.values().isEmpty()) {
      errors.add(text.error(path, "An enum, and only an enum, lists its values"));
    }
    if (setting.type() == SettingType.PARTS == (setting.refTable() == null)) {
      errors.add(text.error(path, "Parts, and only parts, name a refTable"));
    }
    if (setting.defaultValue() != null && ValueCheck.fromText(setting).isEmpty()) {
      errors.add(text.error(child(path, DEFAULT_VALUE), "The default does not fit the type"));
    }
  }

  private static void checkKeys(
      ParsedText text,
      JsonNode node,
      String path,
      Set<String> allowed,
      List<SettingsError> errors) {
    node.fieldNames()
        .forEachRemaining(
            key -> {
              if (!allowed.contains(key)) {
                errors.add(text.error(child(path, key), "Unknown key " + key));
              }
            });
  }

  private static void checkReferences(
      ParsedText custom, Map<String, SettingsTable> tables, List<SettingsError> errors) {
    JsonNode columns = custom.root().path(COLUMNS);
    for (int i = 0; i < columns.size(); i++) {
      String refTable = columns.get(i).path(REF_TABLE).asText(null);
      if (refTable != null && !tables.containsKey(refTable)) {
        errors.add(custom.error(child(item(COLUMNS, i), REF_TABLE), "Unknown table " + refTable));
      }
    }
  }
}
