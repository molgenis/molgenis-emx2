package org.molgenis.emx2.web.lens;

import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.not;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.FilterBean.referencedBy;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.http.BadRequestResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.utils.TypeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The query of a Lens AST, in the keys of a mapping */
final class LensQuery {
  private static final Logger logger = LoggerFactory.getLogger(LensQuery.class);
  private static final ObjectMapper JSON =
      new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private static final String OPERAND = "operand";
  private static final String FILTER_KEY = "filter key '";

  private sealed interface Node {}

  private record Group(Operator operator, List<Node> children) implements Node {}

  private record Criterion(LensMapping.Key key, List<String> terms) implements Node {}

  private final LensMapping mapping;
  private final Node root;

  private LensQuery(LensMapping mapping, Node root) {
    this.mapping = mapping;
    this.root = root;
  }

  static LensQuery parse(String body, LensMapping mapping) {
    try {
      JsonNode json = JSON.readTree(body);
      JsonNode ast = json.has("ast") ? json.get("ast") : json;
      return new LensQuery(mapping, node(ast, mapping));
    } catch (JsonProcessingException e) {
      logger.debug("Cannot read the query", e);
      throw new BadRequestResponse("The body is not JSON");
    }
  }

  /** The filter on the rows of the table of a block; empty when every row matches */
  Optional<Filter> filter(String block) {
    return filter(root, block);
  }

  Stream<LensMapping.Key> keys() {
    return keys(root);
  }

  private static Stream<LensMapping.Key> keys(Node node) {
    return switch (node) {
      case Group group -> group.children().stream().flatMap(LensQuery::keys);
      case Criterion criterion -> Stream.of(criterion.key());
    };
  }

  private Optional<Filter> filter(Node node, String block) {
    return switch (node) {
      case Group group -> {
        List<Filter> children =
            group.children().stream().flatMap(child -> filter(child, block).stream()).toList();
        if (children.isEmpty()) {
          yield Optional.empty();
        }
        yield Optional.of(group.operator() == Operator.AND ? and(children) : or(children));
      }
      case Criterion criterion -> Optional.of(seenFrom(block, criterion));
    };
  }

  private Filter seenFrom(String block, Criterion criterion) {
    Filter own = ownFilter(criterion);
    String source = criterion.key().block();
    if (source.equals(block)) {
      return own;
    }
    LensMapping.Block from = mapping.blocks().get(source);
    Filter ofPatient =
        from.patient() == null ? own : referencedBy(from.table(), from.patient(), own);
    String patientColumn = mapping.blocks().get(block).patient();
    return patientColumn == null ? ofPatient : f(patientColumn, ofPatient);
  }

  private static Filter ownFilter(Criterion criterion) {
    List<String> path = criterion.key().path();
    Object[] present = criterion.terms().stream().filter(Objects::nonNull).toArray();
    List<Filter> anyOf = new ArrayList<>();
    if (present.length > 0) {
      anyOf.add(along(path, EQUALS, present));
    }
    if (present.length < criterion.terms().size()) {
      anyOf.add(not(along(path, IS_NULL, false)));
    }
    return anyOf.size() == 1 ? anyOf.getFirst() : or(anyOf);
  }

  private static Filter along(List<String> path, Operator operator, Object... values) {
    Filter filter = f(path.getLast(), operator, values);
    for (int step = path.size() - 2; step >= 0; step--) {
      filter = f(path.get(step), filter);
    }
    return filter;
  }

  private static Node node(JsonNode json, LensMapping mapping) {
    if (!json.has(OPERAND)) {
      return criterion(json, mapping);
    }
    if (json.has("key")) {
      throw new BadRequestResponse("A node needs an 'operand' or a 'key', not both");
    }
    String operand = json.path(OPERAND).asText();
    Operator operator =
        switch (operand) {
          case "AND" -> Operator.AND;
          case "OR" -> Operator.OR;
          default -> throw new BadRequestResponse("Unsupported operand '" + operand + "'");
        };
    if (!json.path("children").isArray()) {
      throw new BadRequestResponse("A group needs an array 'children'");
    }
    List<Node> children = new ArrayList<>();
    json.get("children").forEach(child -> children.add(node(child, mapping)));
    return new Group(operator, operator == Operator.OR ? mergedByKey(children) : children);
  }

  /** One criterion per key: a long OR of single values is slow, one list of values is not */
  private static List<Node> mergedByKey(List<Node> children) {
    List<Node> merged = new ArrayList<>();
    Map<String, Criterion> byKey = new LinkedHashMap<>();
    for (Node child : children) {
      if (child instanceof Criterion criterion) {
        byKey
            .computeIfAbsent(
                criterion.key().name(), name -> new Criterion(criterion.key(), new ArrayList<>()))
            .terms()
            .addAll(criterion.terms());
      } else {
        merged.add(child);
      }
    }
    merged.addAll(byKey.values());
    return merged;
  }

  private static Criterion criterion(JsonNode json, LensMapping mapping) {
    if (!json.path("key").isTextual()) {
      throw new BadRequestResponse("A node needs an 'operand' or a 'key'");
    }
    String name = json.get("key").asText();
    LensMapping.Key key = mapping.filters().get(name);
    if (key == null) {
      throw new BadRequestResponse("unknown " + FILTER_KEY + name + "'");
    }
    if (key.definition().type() != null) {
      throw new BadRequestResponse(
          FILTER_KEY + name + "' of type " + key.definition().type() + " is not supported yet");
    }
    String type = json.path("type").asText();
    if (!EQUALS.name().equals(type)) {
      throw new BadRequestResponse(
          "Unsupported type '" + type + "' for " + FILTER_KEY + name + "'");
    }
    List<String> terms =
        codes(json.path("value"), name).stream()
            .flatMap(code -> key.values().getOrDefault(code, List.of(code)).stream())
            .toList();
    terms.stream().filter(Objects::nonNull).forEach(term -> checkType(key, term));
    return new Criterion(key, terms);
  }

  private static List<String> codes(JsonNode value, String name) {
    List<JsonNode> items = new ArrayList<>();
    if (value.isArray()) {
      value.forEach(items::add);
    } else {
      items.add(value);
    }
    if (items.isEmpty() || !items.stream().allMatch(JsonNode::isTextual)) {
      throw new BadRequestResponse(
          "The value of " + FILTER_KEY + name + "' must be a string or a list of strings");
    }
    return items.stream().map(JsonNode::asText).toList();
  }

  private static void checkType(LensMapping.Key key, String term) {
    if (term.indexOf(0) >= 0) {
      throw new BadRequestResponse(
          "A value of " + FILTER_KEY + key.name() + "' holds a NUL character");
    }
    ColumnType type = key.end().getPrimitiveColumnType();
    ColumnType arrayType = type.isArray() ? type : TypeUtils.getArrayType(type);
    try {
      TypeUtils.getTypedValue(new String[] {term}, arrayType);
    } catch (RuntimeException e) {
      logger.debug("Value of the wrong type", e);
      throw new BadRequestResponse(
          "Value '" + term + "' of " + FILTER_KEY + key.name() + "' is not a " + type);
    }
  }
}
