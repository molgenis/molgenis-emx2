package org.molgenis.emx2.lens;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.beaconv2.CountsQuestion.Variant;
import org.molgenis.emx2.utils.VariantForm;

/**
 * Reads the body that Focus posts, {@code {ast, id}}, into alternatives: an OR of terms, each term
 * an AND of atoms. Every key, operator and value is checked here, before any SQL is built.
 */
final class LensTree {

  /** The keys of the BBMRI catalogue that the endpoint answers, with where each one is read. */
  enum Key {
    GENOMIC_VARIANT("genomic_variant", true, "EQUALS"),
    DIAGNOSIS("diagnosis", true, "EQUALS"),
    GENDER("gender", true, "EQUALS"),
    DONOR_AGE("donor_age", true, "BETWEEN"),
    DIAGNOSIS_AGE_DONOR("diagnosis_age_donor", true, "BETWEEN"),
    DATE_OF_DIAGNOSIS("date_of_diagnosis", true, "BETWEEN"),
    SAMPLE_KIND("sample_kind", false, "EQUALS"),
    SAMPLING_DATE("sampling_date", false, "BETWEEN"),
    STORAGE_TEMPERATURE("storage_temperature", false, "EQUALS");

    final String id;
    final boolean onPerson;
    final String operator;

    Key(String id, boolean onPerson, String operator) {
      this.id = id;
      this.onPerson = onPerson;
      this.operator = operator;
    }

    static Optional<Key> of(String id) {
      return Arrays.stream(values()).filter(key -> key.id.equals(id)).findFirst();
    }
  }

  /** The bounds of a BETWEEN, where null is an open bound. */
  record Range<T>(T min, T max) {}

  /** The values of one key that are alternatives of each other. */
  record Atom(Key key, List<Object> values) {}

  /** Atoms that must all hold, for the person and for one sample. */
  record Term(List<Atom> atoms) {}

  static final int MAX_TERMS = 500;

  private static final String OPERAND = "operand";
  private static final String CHILDREN = "children";
  private static final String BETWEEN = "BETWEEN";
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Pattern ICD10 = Pattern.compile("[A-Z][0-9][0-9A-Z](\\.[0-9A-Z]{1,4})?");
  private static final Pattern WHOLE = Pattern.compile("[0-9]{1,15}");
  private static final Set<String> CHROMOSOMES =
      Set.of(
          "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16",
          "17", "18", "19", "20", "21", "22", "X", "Y", "M", "MT");
  private static final Set<String> GENDERS = Set.of("male", "female", "other", "sex_uncharted");
  private static final Set<String> SAMPLE_KINDS =
      Set.of(
          "blood-serum",
          "tissue-frozen",
          "whole-blood",
          "blood-plasma",
          "derivative-other",
          "tissue-other",
          "peripheral-blood-cells-vital",
          "urine",
          "rna",
          "liquid-other",
          "buffy-coat",
          "dna",
          "csf-liquor",
          "stool-faeces",
          "bone-marrow",
          "tissue-ffpe",
          "saliva",
          "ascites",
          "swab",
          "dried-whole-blood");
  private static final Set<String> STORAGE =
      Set.of(
          "temperatureRoom",
          "temperature2to10",
          "four_degrees",
          "temperature-18to-35",
          "temperature-60to-85",
          "temperatureGN",
          "temperatureLN",
          "temperatureOther",
          "storage_temperature_uncharted");
  private static final Map<Key, Set<String>> VOCABULARY = vocabulary();

  private LensTree() {
    // no instances
  }

  private static Map<Key, Set<String>> vocabulary() {
    Map<Key, Set<String>> vocabulary = new EnumMap<>(Key.class);
    vocabulary.put(Key.GENDER, GENDERS);
    vocabulary.put(Key.SAMPLE_KIND, SAMPLE_KINDS);
    vocabulary.put(Key.STORAGE_TEMPERATURE, STORAGE);
    return vocabulary;
  }

  static List<Term> parse(String body) {
    JsonNode root;
    try {
      root = MAPPER.readTree(body == null ? "" : body);
    } catch (JsonProcessingException e) {
      throw new MolgenisException("The body is not a tree: it is not JSON", e);
    }
    JsonNode ast = root == null ? null : root.get("ast");
    if (ast == null || !ast.isObject()) {
      throw new MolgenisException("The body is not a tree: it has no object 'ast'");
    }
    return alternatives(ast);
  }

  static boolean asksVariant(List<Term> terms) {
    return terms.stream()
        .flatMap(term -> term.atoms().stream())
        .anyMatch(atom -> atom.key() == Key.GENOMIC_VARIANT);
  }

  private static List<Term> alternatives(JsonNode node) {
    if (!node.isObject()) {
      throw new MolgenisException("The body is not a tree: a node is not an object: " + node);
    }
    if (node.has(OPERAND)) {
      return operation(node);
    }
    if (node.has("type")) {
      return List.of(new Term(List.of(condition(node))));
    }
    throw new MolgenisException(
        "The body is not a tree: a node has no 'operand' and no 'type': " + node);
  }

  private static List<Term> operation(JsonNode node) {
    String operand = node.get(OPERAND).asText();
    JsonNode children = node.get(CHILDREN);
    if (children == null || !children.isArray()) {
      throw new MolgenisException("The body is not a tree: " + operand + " has no 'children' list");
    }
    List<List<Term>> parts = new ArrayList<>();
    for (JsonNode child : children) {
      parts.add(alternatives(child));
    }
    return switch (operand) {
      case "AND" -> allOf(parts);
      case "OR" -> anyOf(parts);
      default ->
          throw new MolgenisException(
              "The body is not a tree: operand " + operand + " is not AND or OR");
    };
  }

  private static List<Term> allOf(List<List<Term>> parts) {
    List<Term> product = List.of(new Term(List.of()));
    for (List<Term> part : parts) {
      List<Term> next = new ArrayList<>();
      for (Term left : product) {
        for (Term right : part) {
          List<Atom> atoms = new ArrayList<>(left.atoms());
          atoms.addAll(right.atoms());
          next.add(new Term(atoms));
        }
      }
      checkSize(next);
      product = next;
    }
    return product;
  }

  private static List<Term> anyOf(List<List<Term>> parts) {
    if (parts.isEmpty()) {
      return List.of(new Term(List.of()));
    }
    List<Term> terms = new ArrayList<>();
    Map<Key, List<Object>> sameKey = new EnumMap<>(Key.class);
    for (List<Term> part : parts) {
      if (part.size() == 1 && part.get(0).atoms().size() == 1) {
        Atom atom = part.get(0).atoms().get(0);
        sameKey.computeIfAbsent(atom.key(), key -> new ArrayList<>()).addAll(atom.values());
      } else {
        terms.addAll(part);
      }
    }
    sameKey.forEach((key, values) -> terms.add(new Term(List.of(new Atom(key, values)))));
    checkSize(terms);
    return terms;
  }

  private static void checkSize(List<Term> terms) {
    if (terms.size() > MAX_TERMS) {
      throw new MolgenisException(
          "The tree has more than " + MAX_TERMS + " alternatives, which is too many to count");
    }
  }

  private static Atom condition(JsonNode node) {
    String id = text(node.get("key"));
    String operator = text(node.get("type"));
    Key key =
        Key.of(id)
            .orElseThrow(
                () ->
                    new MolgenisException(
                        "Key '"
                            + id
                            + "' is not offered. Keys: "
                            + Arrays.stream(Key.values()).map(k -> k.id).toList()));
    if (!key.operator.equals(operator)) {
      throw new MolgenisException(
          "Operator '" + operator + "' is not offered for key '" + id + "'. Use " + key.operator);
    }
    return new Atom(key, List.of(value(key, node.get("value"))));
  }

  private static String text(JsonNode node) {
    return node == null || !node.isTextual() ? String.valueOf(node) : node.asText();
  }

  private static Object value(Key key, JsonNode value) {
    if (value == null) {
      throw invalid(key, "it has no value");
    }
    return switch (key) {
      case GENOMIC_VARIANT -> variant(value);
      case DIAGNOSIS -> diagnosis(value);
      case GENDER, SAMPLE_KIND, STORAGE_TEMPERATURE -> vocabulary(key, value);
      case DONOR_AGE, DIAGNOSIS_AGE_DONOR -> years(key, value);
      case DATE_OF_DIAGNOSIS, SAMPLING_DATE -> days(key, value);
    };
  }

  private static MolgenisException invalid(Key key, String why) {
    return new MolgenisException("The value of key '" + key.id + "' is not well formed: " + why);
  }

  private static String string(Key key, JsonNode value) {
    if (!value.isTextual()) {
      throw invalid(key, "expected a text, got " + value);
    }
    return value.asText();
  }

  private static String vocabulary(Key key, JsonNode value) {
    String text = string(key, value);
    if (!VOCABULARY.get(key).contains(text)) {
      throw invalid(key, "'" + text + "' is not one of " + new TreeSet<>(VOCABULARY.get(key)));
    }
    return text;
  }

  private static String diagnosis(JsonNode value) {
    String text = string(Key.DIAGNOSIS, value);
    if (!ICD10.matcher(text).matches()) {
      throw invalid(Key.DIAGNOSIS, "'" + text + "' is not an ICD-10 code like G30.1");
    }
    return text;
  }

  private static Variant variant(JsonNode value) {
    String text = string(Key.GENOMIC_VARIANT, value).trim();
    String[] parts = text.split(":", -1);
    String example = "'" + text + "' is not a variant like chr19:44908684:T:C";
    if (parts.length != 4) {
      throw invalid(Key.GENOMIC_VARIANT, example);
    }
    String contig = parts[0].startsWith("chr") ? parts[0].substring(3) : parts[0];
    String ref = parts[2].toUpperCase();
    String alt = parts[3].toUpperCase();
    boolean wellFormed =
        CHROMOSOMES.contains(contig)
            && WHOLE.matcher(parts[1]).matches()
            && Long.parseLong(parts[1]) >= 1
            && ref.matches("[ACGT]+")
            && alt.matches("[ACGT]+");
    if (!wellFormed) {
      throw invalid(Key.GENOMIC_VARIANT, example);
    }
    VariantForm.Shortest shortest = VariantForm.shortest(Long.parseLong(parts[1]), ref, alt);
    return new Variant(
        VariantForm.chromosome(contig), shortest.position(), shortest.ref(), shortest.alt());
  }

  private static Range<Long> years(Key key, JsonNode value) {
    return new Range<>(whole(key, bound(key, value, "min")), whole(key, bound(key, value, "max")));
  }

  private static JsonNode bound(Key key, JsonNode value, String name) {
    if (!value.isObject()) {
      throw invalid(key, BETWEEN + " needs {min, max}, got " + value);
    }
    JsonNode bound = value.get(name);
    return bound == null || bound.isNull() ? null : bound;
  }

  private static Long whole(Key key, JsonNode bound) {
    if (bound == null) {
      return null;
    }
    if (!bound.isNumber()) {
      throw invalid(key, "a bound is not a number: " + bound);
    }
    return (long) Math.ceil(bound.asDouble());
  }

  private static Range<LocalDate> days(Key key, JsonNode value) {
    return new Range<>(day(key, bound(key, value, "min")), day(key, bound(key, value, "max")));
  }

  private static LocalDate day(Key key, JsonNode bound) {
    if (bound == null) {
      return null;
    }
    try {
      return LocalDate.parse(string(key, bound));
    } catch (DateTimeParseException e) {
      throw invalid(key, "a bound is not a date like 2021-10-22: " + bound);
    }
  }
}
