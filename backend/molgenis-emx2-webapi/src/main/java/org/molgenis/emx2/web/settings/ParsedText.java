package org.molgenis.emx2.web.settings;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLParser;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A YAML or JSON text as a tree, with the line of each path in it. */
record ParsedText(ObjectNode root, Map<String, Integer> lines) {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

  static ParsedText yaml(String text) {
    return parse(YAML, text);
  }

  /** Without lines, because nobody typed this text and a line in it means nothing to the reader. */
  static ParsedText json(String text) {
    return new ParsedText(parse(JSON, text).root(), Map.of());
  }

  static String child(String path, String key) {
    return path.isEmpty() ? key : path + "." + key;
  }

  static String item(String path, int index) {
    return path + "[" + index + "]";
  }

  SettingsError error(String path, String message) {
    return new SettingsError(path, lines.get(path), message);
  }

  private static ParsedText parse(ObjectMapper mapper, String text) {
    Map<String, Integer> lines = new HashMap<>();
    if (text == null || text.isBlank()) {
      return new ParsedText(mapper.createObjectNode(), lines);
    }
    try {
      readLines(mapper.getFactory(), text, lines);
      JsonNode tree = mapper.readTree(text);
      if (tree.isNull()) {
        return new ParsedText(mapper.createObjectNode(), lines);
      }
      if (tree instanceof ObjectNode object) {
        return new ParsedText(object, lines);
      }
      throw refuse(null, "Expected names with values");
    } catch (JsonProcessingException e) {
      Integer line = e.getLocation() == null ? null : e.getLocation().getLineNr();
      throw refuse(line, e.getOriginalMessage());
    } catch (IOException e) {
      throw refuse(null, e.getMessage());
    }
  }

  private static SettingsException refuse(Integer line, String message) {
    return new SettingsException(List.of(new SettingsError("", line, message)));
  }

  private static void readLines(JsonFactory factory, String text, Map<String, Integer> lines)
      throws IOException {
    try (JsonParser parser =
        factory.createParser(text).enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)) {
      if (parser.nextToken() == null) {
        return;
      }
      readValue(parser, "", lines);
      if (parser.nextToken() != null) {
        throw refuse(parser.currentTokenLocation().getLineNr(), "Only one document is allowed");
      }
    }
  }

  private static void readValue(JsonParser parser, String path, Map<String, Integer> lines)
      throws IOException {
    // Jackson reads a YAML alias as the text of the anchor name, so it must be refused here
    if (parser instanceof YAMLParser yaml && yaml.isCurrentAlias()) {
      throw refuse(
          parser.currentTokenLocation().getLineNr(), "YAML anchors and aliases are not supported");
    }
    if (parser.currentToken() == JsonToken.START_OBJECT) {
      while (parser.nextToken() == JsonToken.FIELD_NAME) {
        String key = child(path, parser.currentName());
        lines.put(key, parser.currentTokenLocation().getLineNr());
        parser.nextToken();
        readValue(parser, key, lines);
      }
    } else if (parser.currentToken() == JsonToken.START_ARRAY) {
      int index = 0;
      while (parser.nextToken() != JsonToken.END_ARRAY) {
        String key = item(path, index);
        index++;
        lines.put(key, parser.currentTokenLocation().getLineNr());
        readValue(parser, key, lines);
      }
    }
  }
}
