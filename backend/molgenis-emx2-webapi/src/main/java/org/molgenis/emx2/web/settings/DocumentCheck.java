package org.molgenis.emx2.web.settings;

import static org.molgenis.emx2.web.settings.ParsedText.child;
import static org.molgenis.emx2.web.settings.ParsedText.item;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Checks a document against the definition and returns it keyed by id. */
final class DocumentCheck {

  private final Definition definition;
  private final ParsedText text;
  private final Keys keys;
  private final boolean checkRequired;
  private final List<SettingsError> errors = new ArrayList<>();

  private DocumentCheck(Definition definition, ParsedText text, Keys keys, boolean checkRequired) {
    this.definition = definition;
    this.text = text;
    this.keys = keys;
    this.checkRequired = checkRequired;
  }

  /** A whole document, the platform's settings and the own values under custom. */
  static ObjectNode document(Definition definition, ParsedText text, Keys keys) {
    DocumentCheck check = new DocumentCheck(definition, text, keys, true);
    ObjectNode platform = text.root().deepCopy();
    JsonNode custom = platform.remove(SettingsDocument.CUSTOM_KEY);
    ObjectNode result = check.table(platform, definition.root(), "");
    ObjectNode own = check.custom(custom);
    if (!own.isEmpty()) {
      result.set(SettingsDocument.CUSTOM_KEY, own);
    }
    return check.orRefuse(result);
  }

  /** Stored own values against a changed definition; a new required setting does not refuse it. */
  static void storedCustom(Definition definition, ParsedText stored) {
    DocumentCheck check = new DocumentCheck(definition, stored, Keys.ID, false);
    check.orRefuse(check.custom(stored.root().get(SettingsDocument.CUSTOM_KEY)));
  }

  private ObjectNode orRefuse(ObjectNode result) {
    if (!errors.isEmpty()) {
      throw new SettingsException(errors);
    }
    return result;
  }

  private ObjectNode custom(JsonNode node) {
    JsonNode value = node == null || node.isNull() ? JsonNodeFactory.instance.objectNode() : node;
    return object(value, definition.custom(), SettingsDocument.CUSTOM_KEY);
  }

  private ObjectNode object(JsonNode node, SettingsTable table, String path) {
    if (node instanceof ObjectNode object) {
      return table(object, table, path);
    }
    errors.add(text.error(path, "Expected names with values"));
    return JsonNodeFactory.instance.objectNode();
  }

  private ObjectNode table(ObjectNode input, SettingsTable table, String path) {
    ObjectNode result = JsonNodeFactory.instance.objectNode();
    input
        .fields()
        .forEachRemaining(
            entry -> {
              String entryPath = child(path, entry.getKey());
              Optional<Setting> setting = table.find(keys, entry.getKey());
              if (setting.isEmpty()) {
                errors.add(text.error(entryPath, "Unknown setting " + entry.getKey()));
              } else if (!isLeftOut(entry.getValue())) {
                result.set(setting.get().id(), value(setting.get(), entry.getValue(), entryPath));
              }
            });
    if (checkRequired) {
      checkRequired(input, table, path);
    }
    return result;
  }

  private void checkRequired(ObjectNode input, SettingsTable table, String path) {
    for (Setting setting : table.settings()) {
      if (setting.required() && isLeftOut(input.get(keys.of(setting)))) {
        String missing = child(path, keys.of(setting));
        errors.add(new SettingsError(missing, text.lines().get(path), "Required"));
      }
    }
  }

  private static boolean isLeftOut(JsonNode value) {
    return value == null || value.isNull() || (value.isTextual() && value.asText().isBlank());
  }

  private JsonNode value(Setting setting, JsonNode value, String path) {
    if (setting.type() == SettingType.PARTS) {
      return parts(setting, value, path);
    }
    ValueCheck.problem(setting, value).ifPresent(message -> errors.add(text.error(path, message)));
    return value;
  }

  private ArrayNode parts(Setting setting, JsonNode value, String path) {
    ArrayNode result = JsonNodeFactory.instance.arrayNode();
    if (!value.isArray()) {
      errors.add(text.error(path, "Expected a list"));
      return result;
    }
    SettingsTable table = definition.tables().get(setting.refTable());
    for (int i = 0; i < value.size(); i++) {
      result.add(object(value.get(i), table, item(path, i)));
    }
    return result;
  }
}
