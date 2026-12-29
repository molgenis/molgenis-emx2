package org.molgenis.emx2.web.settings;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** The two answers derived from a definition: table metadata for forms, JSON Schema for editors. */
final class DefinitionViews {

  private static final String TYPE = "type";
  private static final String LABEL = "label";
  private static final String DESCRIPTION = "description";
  private static final String PROPERTIES = "properties";
  private static final String DEFS = "$defs";
  private static final String REF = "$ref";
  private static final String STRING = "string";

  private DefinitionViews() {}

  static ObjectNode tableMetadata(Definition definition, String schemaName) {
    ObjectNode result = JsonNodeFactory.instance.objectNode();
    result.put("root", definition.root().id());
    result.put("custom", definition.custom().id());
    ArrayNode tables = result.putArray("tables");
    for (SettingsTable table : definition.tables().values()) {
      ObjectNode node = tables.addObject();
      node.put("id", table.id());
      node.put("schemaId", schemaName);
      node.put("name", table.name());
      node.put(LABEL, table.name());
      node.put("tableType", "DATA");
      ArrayNode columns = node.putArray("columns");
      for (Setting setting : table.columns()) {
        column(columns.addObject(), definition, schemaName, setting)
            .put("position", columns.size());
      }
    }
    return result;
  }

  private static ObjectNode column(
      ObjectNode node, Definition definition, String schemaName, Setting setting) {
    node.put("id", setting.id());
    node.put("name", setting.name());
    node.put(LABEL, setting.label());
    node.put("columnType", setting.type().name());
    if (setting.description() != null) {
      node.put(DESCRIPTION, setting.description());
    }
    if (setting.heading() != null) {
      node.put("heading", setting.heading());
    }
    if (setting.required()) {
      node.put("required", true);
    }
    if (setting.defaultValue() != null) {
      node.put("defaultValue", setting.defaultValue());
    }
    if (!setting.values().isEmpty()) {
      setting.values().forEach(node.putArray("allowedValues")::add);
    }
    if (setting.refTable() != null) {
      node.put("refTableId", definition.tables().get(setting.refTable()).id());
      node.put("refSchemaId", schemaName);
    }
    return node;
  }

  static ObjectNode jsonSchema(Definition definition) {
    ObjectNode result = JsonNodeFactory.instance.objectNode();
    result.put("$schema", "https://json-schema.org/draft/2020-12/schema");
    object(result, definition, definition.root());
    ObjectNode custom = result.withObject("/" + PROPERTIES).putObject("custom");
    custom.put(REF, reference(definition.custom()));
    if (definition.custom().settings().stream().anyMatch(Setting::required)) {
      result.withArray("/required").add("custom");
    }
    ObjectNode defs = result.putObject(DEFS);
    definition.tables().values().stream()
        .filter(table -> !table.equals(definition.root()))
        .forEach(table -> object(defs.putObject(table.id()), definition, table));
    return result;
  }

  private static String reference(SettingsTable table) {
    return "#/" + DEFS + "/" + table.id();
  }

  private static void object(ObjectNode node, Definition definition, SettingsTable table) {
    node.put("title", table.name());
    node.put(TYPE, "object");
    node.put("additionalProperties", false);
    ObjectNode properties = node.putObject(PROPERTIES);
    for (Setting setting : table.settings()) {
      property(properties.putObject(setting.name()), definition, setting);
      if (setting.required()) {
        node.withArray("/required").add(setting.name());
      }
    }
  }

  private static void property(ObjectNode node, Definition definition, Setting setting) {
    node.put("title", setting.label());
    if (setting.description() != null) {
      node.put(DESCRIPTION, setting.description());
    }
    switch (setting.type()) {
      case STRING, TEXT -> node.put(TYPE, STRING);
      case INT -> node.put(TYPE, "integer");
      case BOOL -> node.put(TYPE, "boolean");
      case EMAIL -> node.put(TYPE, STRING).put("format", "email");
      case HYPERLINK -> node.put(TYPE, STRING).put("format", "uri");
      case ENUM -> setting.values().forEach(node.put(TYPE, STRING).putArray("enum")::add);
      case PARTS ->
          node.put(TYPE, "array")
              .putObject("items")
              .put(REF, reference(definition.tables().get(setting.refTable())));
      case HEADING -> throw new IllegalStateException("A heading holds no value");
    }
    if (setting.defaultValue() != null) {
      ValueCheck.fromText(setting).ifPresent(value -> node.set("default", value));
    }
  }
}
