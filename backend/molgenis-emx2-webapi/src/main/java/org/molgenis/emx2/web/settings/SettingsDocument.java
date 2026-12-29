package org.molgenis.emx2.web.settings;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.util.Optional;
import org.molgenis.emx2.MolgenisException;

/** The settings of one schema, from and to the two stored JSON texts. */
final class SettingsDocument {

  static final String CUSTOM_KEY = "custom";

  private static final YAMLMapper YAML =
      new YAMLMapper(
          YAMLFactory.builder()
              .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
              .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES)
              .enable(YAMLGenerator.Feature.ALWAYS_QUOTE_NUMBERS_AS_STRINGS)
              .enable(YAMLGenerator.Feature.INDENT_ARRAYS_WITH_INDICATOR)
              .build());

  private SettingsDocument() {}

  static Definition definition(String storedDefinition) {
    return Definition.withCustom(ParsedText.json(storedDefinition));
  }

  static String fromYaml(Definition definition, String yaml) {
    return DocumentCheck.document(definition, ParsedText.yaml(yaml), Keys.NAME).toString();
  }

  static String fromJson(Definition definition, String json) {
    return DocumentCheck.document(definition, ParsedText.json(json), Keys.ID).toString();
  }

  static ObjectNode toJson(String storedDocument) {
    return ParsedText.json(storedDocument).root();
  }

  static String toYaml(Definition definition, String storedDocument) {
    ObjectNode byId = toJson(storedDocument);
    JsonNode custom = byId.remove(CUSTOM_KEY);
    ObjectNode byName = named(definition, byId, definition.root());
    if (custom instanceof ObjectNode own) {
      byName.set(CUSTOM_KEY, named(definition, own, definition.custom()));
    }
    return write(byName);
  }

  static String definitionToYaml(String storedDefinition) {
    return write(ParsedText.json(storedDefinition).root());
  }

  /** The definition as JSON text to store, empty when there is none. */
  static String changeDefinition(String yaml, String storedDocument) {
    ParsedText custom = ParsedText.yaml(yaml);
    DocumentCheck.storedCustom(Definition.withCustom(custom), ParsedText.json(storedDocument));
    return custom.root().isEmpty() ? "" : custom.root().toString();
  }

  private static String write(ObjectNode node) {
    if (node.isEmpty()) {
      return "";
    }
    try {
      return YAML.writeValueAsString(node);
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot write YAML", e);
    }
  }

  /** Keys the definition no longer knows stay as they are. */
  private static ObjectNode named(Definition definition, ObjectNode byId, SettingsTable table) {
    ObjectNode result = JsonNodeFactory.instance.objectNode();
    byId.fields()
        .forEachRemaining(
            entry -> {
              Optional<Setting> setting = table.find(Keys.ID, entry.getKey());
              if (setting.isEmpty()) {
                result.set(entry.getKey(), entry.getValue());
              } else if (setting.get().type() == SettingType.PARTS) {
                SettingsTable parts = definition.tables().get(setting.get().refTable());
                result.set(setting.get().name(), namedItems(definition, entry.getValue(), parts));
              } else {
                result.set(setting.get().name(), entry.getValue());
              }
            });
    return result;
  }

  private static ArrayNode namedItems(Definition definition, JsonNode items, SettingsTable table) {
    ArrayNode result = JsonNodeFactory.instance.arrayNode();
    for (JsonNode item : items) {
      result.add(item instanceof ObjectNode object ? named(definition, object, table) : item);
    }
    return result;
  }
}
