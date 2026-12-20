package org.molgenis.emx2.beaconv2;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.beaconv2.filter.Filter;
import org.molgenis.emx2.beaconv2.requests.BeaconQuery;
import org.molgenis.emx2.beaconv2.requests.BeaconRequestParameters;
import org.molgenis.emx2.utils.VariantForm;

/**
 * A question to {@code individuals} or {@code biosamples} that Beacon answers by counting the
 * people or samples per dataset: one with a variant, with diagnosis or cohort role filters, or
 * about biosamples. {@code mandatory} is false for a question that only has such filters in a POST
 * body, which a registry outside the beta keeps answering as before.
 */
public record CountsQuestion(
    EntryType entryType,
    Optional<Variant> variant,
    boolean includeFiltered,
    List<Diagnosis> diagnoses,
    List<String> roles,
    boolean mandatory) {

  public static final String COHORT_ROLE_PREFIX = "cohort_role:";
  public static final List<String> COHORT_ROLES = List.of("case", "control");

  private static final String ICD10_PREFIX = "ICD10:";
  private static final String ICD10_DASH_PREFIX = "ICD-10:";
  private static final String ORPHA_PREFIX = "ORPHA:";
  private static final List<String> TERM_PREFIXES =
      List.of(ICD10_PREFIX, ICD10_DASH_PREFIX, ORPHA_PREFIX, COHORT_ROLE_PREFIX);
  private static final Pattern ICD10_CODE = Pattern.compile("[A-Z][0-9]{2}(\\.[0-9A-Z]+)?");
  private static final Pattern ORPHA_CODE = Pattern.compile("[0-9]+");
  private static final Pattern BASES = Pattern.compile("[ACGTacgt]+");
  private static final List<String> VARIANT_PARAMETERS =
      List.of("referenceName", "start", "referenceBases", "alternateBases");
  private static final String FILTERS = "filters";
  private static final String ASSEMBLY = "assemblyId";
  private static final String INCLUDE_FILTERED = "includeFiltered";
  private static final Set<String> PATH_PARAMETERS =
      Set.of("entry_type", "entry_type_id", "id", "schema");
  private static final Set<String> SENDABLE_PARAMETERS =
      Set.of(
          "referenceName",
          "start",
          "referenceBases",
          "alternateBases",
          ASSEMBLY,
          INCLUDE_FILTERED,
          FILTERS,
          "includeResultsetResponses",
          "requestedSchema",
          "testMode",
          "skip",
          "limit");

  /** A variant in the form that {@code Observed variants} stores, with the VCF position. */
  public record Variant(String chromosome, long position, String ref, String alt) {}

  /** A diagnosis term; {@code icd10} is false for an Orphanet code. */
  public record Diagnosis(boolean icd10, String code, boolean descendants) {}

  private record Term(String text, boolean descendants) {}

  static Optional<CountsQuestion> parse(BeaconQuery query, BeaconSpec spec) {
    EntryType entryType = query.getEntryType();
    if (spec != BeaconSpec.BEACON_V2
        || (entryType != EntryType.INDIVIDUALS && entryType != EntryType.BIOSAMPLES)) {
      return Optional.empty();
    }
    Map<String, String> parameters = parametersOf(query);
    boolean asksVariant = VARIANT_PARAMETERS.stream().anyMatch(parameters::containsKey);
    String urlFilters = parameters.get(FILTERS);
    List<Term> postTerms = postTerms(query, asksVariant);
    boolean mandatory = asksVariant || urlFilters != null || entryType == EntryType.BIOSAMPLES;
    if (parameters.containsKey("id")) {
      return answerById(entryType, asksVariant || urlFilters != null || !postTerms.isEmpty());
    }
    if (!mandatory && postTerms.isEmpty()) {
      return Optional.empty();
    }
    rejectUnknownParameters(parameters);
    List<Term> terms = new ArrayList<>(postTerms);
    if (urlFilters != null) {
      terms.addAll(urlTerms(urlFilters));
    }
    return Optional.of(build(entryType, parameters, asksVariant, terms, mandatory));
  }

  private static Optional<CountsQuestion> answerById(EntryType entryType, boolean asksCounts) {
    if (entryType == EntryType.BIOSAMPLES || asksCounts) {
      throw new MolgenisException(
          "A question about a variant, with filters, or about biosamples cannot be asked for one"
              + " id in the path");
    }
    return Optional.empty();
  }

  private static CountsQuestion build(
      EntryType entryType,
      Map<String, String> parameters,
      boolean asksVariant,
      List<Term> terms,
      boolean mandatory) {
    checkAssembly(parameters.get(ASSEMBLY));
    List<Diagnosis> diagnoses = new ArrayList<>();
    List<String> roles = new ArrayList<>();
    for (Term term : terms) {
      if (term.text().startsWith(COHORT_ROLE_PREFIX)) {
        roles.add(role(term.text()));
      } else {
        diagnoses.add(diagnosis(term));
      }
    }
    return new CountsQuestion(
        entryType,
        asksVariant ? Optional.of(variant(parameters)) : Optional.empty(),
        includeFiltered(parameters.get(INCLUDE_FILTERED)),
        List.copyOf(diagnoses),
        List.copyOf(roles),
        mandatory);
  }

  private static Map<String, String> parametersOf(BeaconQuery query) {
    Map<String, String> parameters = new TreeMap<>();
    for (Map.Entry<String, BeaconRequestParameters> entry :
        query.getRequestParametersMap().entrySet()) {
      parameters.put(entry.getKey(), entry.getValue().getDescription());
    }
    return parameters;
  }

  private static List<Term> postTerms(BeaconQuery query, boolean asksVariant) {
    List<Term> counted = new ArrayList<>();
    List<String> others = new ArrayList<>();
    for (Filter filter : query.getFilters()) {
      String id = String.valueOf(filter.getId());
      if (filter.getId() instanceof String && isTerm(id)) {
        counted.add(new Term(id, filter.includesDescendantTerms()));
      } else {
        others.add(id);
      }
    }
    boolean cannotAnswerOthers = asksVariant || !counted.isEmpty();
    boolean biosamples = query.getEntryType() == EntryType.BIOSAMPLES;
    if (!others.isEmpty() && (cannotAnswerOthers || biosamples)) {
      throw new MolgenisException(
          "Filters that cannot be counted by variant, diagnosis or cohort role: "
              + others
              + ". Supported are ICD10:<code>, ICD-10:<code>, ORPHA:<code> and "
              + COHORT_ROLE_PREFIX
              + "<role>");
    }
    return counted;
  }

  private static boolean isTerm(String text) {
    return TERM_PREFIXES.stream().anyMatch(text::startsWith);
  }

  private static List<Term> urlTerms(String filters) {
    List<Term> terms = new ArrayList<>();
    for (String term : filters.split(",", -1)) {
      if (!isTerm(term)) {
        throw new MolgenisException(
            "Unknown filter '"
                + term
                + "'. Supported are ICD10:<code>, ICD-10:<code>, ORPHA:<code> and "
                + COHORT_ROLE_PREFIX
                + "<role>");
      }
      terms.add(new Term(term, true));
    }
    return terms;
  }

  private static void rejectUnknownParameters(Map<String, String> parameters) {
    for (String name : parameters.keySet()) {
      if (!SENDABLE_PARAMETERS.contains(name) && !PATH_PARAMETERS.contains(name)) {
        throw new MolgenisException(
            "Unknown request parameter '"
                + name
                + "' beside a variant or filters. Known parameters: "
                + new TreeSet<>(SENDABLE_PARAMETERS));
      }
    }
  }

  private static boolean includeFiltered(String value) {
    if (value == null || "false".equalsIgnoreCase(value)) {
      return false;
    }
    if ("true".equalsIgnoreCase(value)) {
      return true;
    }
    throw new MolgenisException(INCLUDE_FILTERED + " must be true or false, not " + value);
  }

  private static void checkAssembly(String assembly) {
    if (assembly != null && !VariantForm.isGrch38(assembly)) {
      throw new MolgenisException(
          "Only the genome build GRCh38 (hg38) is available, not assemblyId " + assembly);
    }
  }

  private static void requireGrch38Contig(String contig) {
    if (VariantForm.refSeqBuild(contig).filter(grch38 -> !grch38).isPresent()) {
      throw new MolgenisException(
          "referenceName "
              + contig
              + " is a RefSeq id of another build than GRCh38. Only GRCh38 (hg38) is available");
    }
    if (!VariantForm.isListed(contig)) {
      throw new MolgenisException(
          "referenceName "
              + contig
              + " is not a chromosome. Use 1 to 22, X, Y or MT, with or without chr, or the RefSeq"
              + " id of GRCh38");
    }
  }

  private static Variant variant(Map<String, String> parameters) {
    List<String> missing =
        VARIANT_PARAMETERS.stream().filter(name -> parameters.get(name) == null).toList();
    if (!missing.isEmpty()) {
      throw new MolgenisException(
          "A question about a variant needs referenceName, start, referenceBases and"
              + " alternateBases. Missing: "
              + missing);
    }
    String ref = parameters.get("referenceBases");
    String alt = parameters.get("alternateBases");
    if (!BASES.matcher(ref).matches() || !BASES.matcher(alt).matches()) {
      throw new MolgenisException(
          "referenceBases and alternateBases must be bases: " + ref + " " + alt);
    }
    long position = vcfPosition(parameters.get("start"));
    requireGrch38Contig(parameters.get("referenceName"));
    VariantForm.Shortest shortest = VariantForm.shortest(position, ref, alt);
    return new Variant(
        VariantForm.chromosome(parameters.get("referenceName")),
        shortest.position(),
        shortest.ref(),
        shortest.alt());
  }

  private static long vcfPosition(String start) {
    try {
      return Long.parseLong(start.trim()) + 1;
    } catch (NumberFormatException e) {
      throw new MolgenisException("start must be one whole number: " + start, e);
    }
  }

  private static Diagnosis diagnosis(Term parsed) {
    String term = parsed.text();
    boolean orpha = term.startsWith(ORPHA_PREFIX);
    String code = term.substring(term.indexOf(':') + 1);
    Pattern valid = orpha ? ORPHA_CODE : ICD10_CODE;
    if (!valid.matcher(code).matches()) {
      throw new MolgenisException(
          "Invalid code in filter '"
              + term
              + "'. "
              + (orpha
                  ? "An Orphanet code is a number"
                  : "An ICD-10 code looks like G30 or G30.1"));
    }
    return new Diagnosis(!orpha, code, parsed.descendants());
  }

  private static String role(String term) {
    String role = term.substring(COHORT_ROLE_PREFIX.length());
    if (!COHORT_ROLES.contains(role)) {
      throw new MolgenisException(
          "Unknown cohort role in filter '" + term + "'. Known roles: " + COHORT_ROLES);
    }
    return role;
  }
}
