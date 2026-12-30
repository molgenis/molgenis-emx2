package org.molgenis.emx2.web.settings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.util.Optional;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;

/** Whether one value fits a setting that is not a list of parts. */
final class ValueCheck {

  private ValueCheck() {}

  static Optional<String> problem(Setting setting, JsonNode value) {
    return switch (setting.type()) {
      case STRING, TEXT -> expect(value.isTextual(), "Expected text");
      case INT -> expect(value.isIntegralNumber() && value.canConvertToInt(), "Expected a number");
      case BOOL -> expect(value.isBoolean(), "Expected true or false");
      case EMAIL -> matches(ColumnType.EMAIL, value, "Expected an email address");
      case HYPERLINK -> matches(ColumnType.HYPERLINK, value, "Expected a http or https address");
      case ENUM ->
          expect(
              value.isTextual() && setting.values().contains(value.asText()),
              "Expected one of " + String.join(", ", setting.values()));
      case PARTS, HEADING -> Optional.of("Cannot hold a single value");
    };
  }

  /** The default of a definition is text; empty when it does not fit the type. */
  static Optional<JsonNode> fromText(Setting setting) {
    String text = setting.defaultValue();
    JsonNodeFactory nodes = JsonNodeFactory.instance;
    JsonNode value = nodes.textNode(text);
    if (setting.type() == SettingType.BOOL && ("true".equals(text) || "false".equals(text))) {
      value = nodes.booleanNode(Boolean.parseBoolean(text));
    } else if (setting.type() == SettingType.INT && text.matches("-?\\d{1,9}")) {
      value = nodes.numberNode(Integer.parseInt(text));
    }
    return problem(setting, value).isEmpty() ? Optional.of(value) : Optional.empty();
  }

  private static Optional<String> expect(boolean fits, String message) {
    return fits ? Optional.empty() : Optional.of(message);
  }

  private static Optional<String> matches(ColumnType type, JsonNode value, String message) {
    if (!value.isTextual()) {
      return Optional.of(message);
    }
    try {
      type.validate(value.asText());
      return Optional.empty();
    } catch (MolgenisException e) {
      return Optional.of(message);
    }
  }
}
