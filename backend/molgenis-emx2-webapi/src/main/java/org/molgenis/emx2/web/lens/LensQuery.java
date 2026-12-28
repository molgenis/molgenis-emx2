package org.molgenis.emx2.web.lens;

import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.BETWEEN;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IN_BIN;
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
  private static final int QUOTED_LENGTH = 100;

  private sealed interface Node {}

  private record Group(Operator operator, List<Node> children) implements Node {}

  private record Criterion(LensMapping.Key key, List<LensMatch> matches) implements Node {}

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
      case Group(Operator operator, List<Node> nodes) -> {
        List<Filter> children =
            nodes.stream().flatMap(child -> filter(child, block).stream()).toList();
        if (children.isEmpty()) {
          yield Optional.empty();
        }
        yield Optional.of(operator == Operator.AND ? and(children) : or(children));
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
    LensMapping.Refback samples = mapping.refbacks().get(source);
    Filter ofPatient =
        samples == null ? own : f(samples.column(), withinTable(samples, criterion, own));
    String patientColumn = mapping.blocks().get(block).patient();
    return patientColumn == null ? ofPatient : f(patientColumn, ofPatient);
  }

  /**
   * A refback to a parent table also leads to rows of its other subtables. Only a value in a column
   * of the own table proves that a row is not one of those.
   */
  private static Filter withinTable(
      LensMapping.Refback samples, Criterion criterion, Filter filter) {
    boolean asksForNoValue = criterion.matches().contains(new LensMatch.Term(null));
    if (samples.tableClasses().isEmpty()
        || (!asksForNoValue && !samples.isInherited(criterion.key()))) {
      return filter;
    }
    return and(f(MG_TABLECLASS, EQUALS, samples.tableClasses().toArray()), filter);
  }

  private static Filter ownFilter(Criterion criterion) {
    LensMapping.Key key = criterion.key();
    List<String> terms = new ArrayList<>();
    List<Object> rangeEnds = new ArrayList<>();
    List<Filter> periods = new ArrayList<>();
    List<Filter> variants = new ArrayList<>();
    for (LensMatch match : criterion.matches()) {
      switch (match) {
        case LensMatch.Term(String value) -> terms.add(value);
        case LensRange range -> {
          rangeEnds.add(range.from());
          rangeEnds.add(range.to());
        }
        case LensMatch.Years years -> periods.add(f(key.path().getLast(), IN_BIN, years.bin()));
        case LensPosition position -> variants.add(position.filter(key.definition().columns()));
      }
    }
    List<Filter> anyOf = new ArrayList<>(termFilters(key.path(), terms));
    if (!rangeEnds.isEmpty()) {
      anyOf.add(along(key.path(), BETWEEN, rangeEnds.toArray()));
    }
    if (!periods.isEmpty()) {
      anyOf.add(nested(key.path().subList(0, key.path().size() - 1), or(periods)));
    }
    if (!variants.isEmpty()) {
      anyOf.add(nested(key.path(), or(variants)));
    }
    return anyOf.size() == 1 ? anyOf.getFirst() : or(anyOf);
  }

  private static List<Filter> termFilters(List<String> path, List<String> terms) {
    List<Filter> anyOf = new ArrayList<>();
    Object[] present = terms.stream().filter(Objects::nonNull).toArray();
    if (present.length > 0) {
      anyOf.add(along(path, EQUALS, present));
    }
    if (present.length < terms.size()) {
      anyOf.add(along(path, IS_NULL, true));
    }
    return anyOf;
  }

  private static Filter along(List<String> path, Operator operator, Object... values) {
    return nested(path.subList(0, path.size() - 1), f(path.getLast(), operator, values));
  }

  private static Filter nested(List<String> path, Filter filter) {
    Filter outer = filter;
    for (int step = path.size() - 1; step >= 0; step--) {
      outer = f(path.get(step), outer);
    }
    return outer;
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
          default ->
              throw new BadRequestResponse("Unsupported operand '" + shortened(operand) + "'");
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
      if (child instanceof Criterion(LensMapping.Key key, List<LensMatch> matches)) {
        byKey
            .computeIfAbsent(key.name(), name -> new Criterion(key, new ArrayList<>()))
            .matches()
            .addAll(matches);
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
      throw new BadRequestResponse("unknown " + FILTER_KEY + shortened(name) + "'");
    }
    String type = json.path("type").asText();
    JsonNode value = json.path("value");
    if (BETWEEN.name().equals(type)) {
      return new Criterion(key, List.of(LensRange.parse(value, key)));
    }
    if (!EQUALS.name().equals(type) || key.kind() == LensMapping.Kind.AGE) {
      throw unsupportedType(type, name);
    }
    return new Criterion(key, equalTo(key, codes(value, name)));
  }

  private static BadRequestResponse unsupportedType(String type, String name) {
    return new BadRequestResponse(
        "Unsupported type '" + shortened(type) + "' for " + FILTER_KEY + name + "'");
  }

  private static List<LensMatch> equalTo(LensMapping.Key key, List<String> codes) {
    if (key.kind() == LensMapping.Kind.POSITION) {
      return codes.stream().<LensMatch>map(code -> LensPosition.parse(code, key)).toList();
    }
    List<String> terms =
        codes.stream()
            .flatMap(code -> key.values().getOrDefault(code, List.of(code)).stream())
            .toList();
    if (key.kind() == LensMapping.Kind.PERIOD && terms.stream().anyMatch(Objects::nonNull)) {
      throw unsupportedType(EQUALS.name(), key.name());
    }
    terms.stream().filter(Objects::nonNull).forEach(term -> checkType(key, term));
    return terms.stream().<LensMatch>map(LensMatch.Term::new).toList();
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

  /** Text of the caller as an error message repeats it */
  static String shortened(String text) {
    if (text.codePointCount(0, text.length()) <= QUOTED_LENGTH) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, QUOTED_LENGTH)) + "...";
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
          "Value '" + shortened(term) + "' of " + FILTER_KEY + key.name() + "' is not a " + type);
    }
  }
}
