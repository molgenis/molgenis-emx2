package org.molgenis.emx2.web;

import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;

import htsjdk.tribble.readers.LineIteratorImpl;
import htsjdk.tribble.readers.SynchronousLineReader;
import htsjdk.variant.variantcontext.Allele;
import htsjdk.variant.variantcontext.Genotype;
import htsjdk.variant.variantcontext.VariantContext;
import htsjdk.variant.vcf.VCFCodec;
import htsjdk.variant.vcf.VCFHeader;
import htsjdk.variant.vcf.VCFHeaderLine;
import java.io.EOFException;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.utils.VariantForm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads the variants that the samples of a VCF file carry into `Variant observations`, with a row
 * in `Genomic variants` for each new variant, as a stream in batches. A file without sample columns
 * loads the variant rows only. The caller runs it in one transaction, so a refusal late in the file
 * leaves nothing.
 */
final class VcfImport {

  record Result(int added, int updated, int skipped, String unit) {
    String message() {
      return "Added %d, updated %d and skipped %d %s".formatted(added, updated, skipped, unit);
    }
  }

  private record Target(String individual, String sample, String experiment) {}

  static final String OBSERVED = "Variant observations";
  static final String VARIANTS = "Genomic variants";
  private static final String VARIANT = "variant";
  private static final int LONG_ALLELE = 50;
  static final int BATCH_SIZE = 1000;
  private static final Logger logger = LoggerFactory.getLogger(VcfImport.class);
  private static final String ID = "id";
  private static final String INDIVIDUAL = "individual";
  private static final String SAMPLE = "sample";
  private static final String EXPERIMENTS = "experiments";
  private static final List<String> SAMPLE_ID_COLUMNS = List.of(ID, "local sample id");
  private static final String ASSEMBLY = "genomic assembly id";
  private static final String CHROMOSOME = "chromosome";
  private static final String START = "start position";
  private static final String REF = "reference allele";
  private static final String ALT = "alternate allele";
  private static final String NORMAL_SAMPLE = "normal_sample";
  private static final String HEADER_LINE = "#CHROM";

  private final Schema schema;
  private final Table observed;
  private final Table variants;
  private final VcfInput input;
  private final String assemblyParameter;
  private final String experimentParameter;
  private final VCFCodec codec = new VCFCodec();
  private final Set<String> chromosomes = new HashSet<>();
  private final Set<Long> seen = new HashSet<>();
  private final List<Row> pending = new ArrayList<>();
  private final Map<String, Row> pendingVariants = new LinkedHashMap<>();
  private Map<String, Target> targets = Map.of();
  private int added;
  private int updated;
  private int skipped;
  private boolean buildSaid;
  private long lineNumber;

  private final IntConsumer progress;

  private VcfImport(
      Schema schema,
      VcfInput input,
      String assemblyParameter,
      String experimentParameter,
      IntConsumer progress) {
    this.progress = progress;
    this.schema = schema;
    this.observed = schema.getTable(OBSERVED);
    this.variants = schema.getTable(VARIANTS);
    this.input = input;
    this.assemblyParameter = assemblyParameter;
    this.experimentParameter = experimentParameter;
  }

  static Result load(
      Schema schema,
      VcfInput input,
      String assemblyParameter,
      String experimentParameter,
      IntConsumer progress) {
    try {
      return new VcfImport(schema, input, assemblyParameter, experimentParameter, progress).run();
    } catch (EOFException e) {
      throw new MolgenisException(VcfInput.GZIP_ENDING_MISSING, e);
    } catch (IOException e) {
      throw new MolgenisException("The file cannot be read as gzip or text: " + e.getMessage(), e);
    }
  }

  private static final Map<String, List<String>> COLUMNS_READ =
      Map.of(
          "Samples",
          List.of(ID, "individuals", "local sample id"),
          "Experiments",
          List.of(ID, SAMPLE, "reference genome used"),
          VARIANTS,
          List.of(ID, ASSEMBLY, CHROMOSOME, START, REF, ALT),
          OBSERVED,
          List.of(INDIVIDUAL, VARIANT, SAMPLE, EXPERIMENTS, "zygosity", "read depth", "filter"));

  private void requireTablesAndColumns(boolean withSamples) {
    List<String> names =
        withSamples ? List.of("Samples", "Experiments", VARIANTS, OBSERVED) : List.of(VARIANTS);
    for (String name : names) {
      Table table = schema.getTable(name);
      if (table == null) {
        throw new MolgenisException(
            "Schema "
                + schema.getName()
                + " has no table '"
                + name
                + "', which the VCF import reads. Create the schema from the template"
                + " PATIENT_REGISTRY_BETA, or upload the model file patient_registry_beta.csv to it");
      }
      for (String column : COLUMNS_READ.get(name)) {
        if (table.getMetadata().getColumn(column) == null) {
          throw new MolgenisException(
              "In schema "
                  + schema.getName()
                  + " table '"
                  + name
                  + "' has no column '"
                  + column
                  + "', which the VCF import reads");
        }
      }
    }
  }

  private Result run() throws IOException {
    VCFHeader header = readHeader();
    String normal = normalSample(header);
    List<String> samples =
        header.getGenotypeSamples().stream().filter(sample -> !sample.equals(normal)).toList();
    if (samples.isEmpty() && normal != null) {
      throw new MolgenisException(
          "The only sample of the file is the ##normal_sample "
              + normal
              + ", so the file has no sample column to load");
    }
    if (!samples.isEmpty()) {
      requireObservationRights();
    }
    requireTablesAndColumns(!samples.isEmpty());
    buildSaid = VcfBuild.headerSaysGrch38(header, assemblyParameter);
    targets = samples.isEmpty() ? Map.of() : resolveTargets(samples);
    chromosomes.addAll(listedChromosomes());
    String line = input.readLine();
    while (line != null) {
      lineNumber++;
      if (lineNumber % BATCH_SIZE == 0) {
        progress.accept((int) lineNumber);
      }
      String next = input.readLine();
      if (!(line.isEmpty() && next == null)) {
        addRecord(line);
      }
      line = next;
    }
    input.requireComplete();
    VcfBuild.requireSaid(buildSaid);
    flush();
    logger.info(
        "VCF import into {}: {} added, {} updated, {} skipped",
        schema.getName(),
        added,
        updated,
        skipped);
    return new Result(
        added, updated, skipped, targets.isEmpty() ? "variants" : "observed variants");
  }

  private void requireObservationRights() {
    if (!PermissionEvaluator.isAdmin(schema)
        && !(PermissionEvaluator.canInsert(schema, observed.getMetadata())
            && PermissionEvaluator.canUpdate(schema, observed.getMetadata()))) {
      throw new MolgenisException(
          "Permission denied: a file with samples needs insert and update rights on '"
              + OBSERVED
              + "' in schema "
              + schema.getName());
    }
  }

  private VCFHeader readHeader() throws IOException {
    StringBuilder text = new StringBuilder();
    String line = input.readLine();
    while (line != null) {
      lineNumber++;
      if (!line.startsWith("#")) {
        throw new MolgenisException("The file has no header line that starts with " + HEADER_LINE);
      }
      text.append(line).append('\n');
      if (line.startsWith(HEADER_LINE)) {
        return parseHeader(text.toString());
      }
      line = input.readLine();
    }
    input.requireComplete();
    throw new MolgenisException("The file has no header line that starts with " + HEADER_LINE);
  }

  private VCFHeader parseHeader(String text) throws IOException {
    try {
      return (VCFHeader)
          codec.readActualHeader(
              new LineIteratorImpl(new SynchronousLineReader(new StringReader(text))));
    } catch (RuntimeException e) {
      input.requireComplete();
      throw new MolgenisException(
          "The header of the file is not valid: " + detail(e.getMessage()), e);
    }
  }

  /** The message of the parser once, without its own line number, which is not the file's. */
  private static String detail(String message) {
    String text = message == null ? "" : message;
    int half = (text.length() - 2) / 2;
    if (half > 0
        && text.startsWith(": ", half)
        && text.substring(0, half).equals(text.substring(half + 2))) {
      text = text.substring(0, half);
    }
    return text.replaceFirst("^Line \\d+: ", "");
  }

  private static String normalSample(VCFHeader header) {
    VCFHeaderLine line = header.getMetaDataLine(NORMAL_SAMPLE);
    if (line == null) {
      return null;
    }
    if (!header.getGenotypeSamples().contains(line.getValue())) {
      throw new MolgenisException("##normal_sample names no sample column: " + line.getValue());
    }
    return line.getValue();
  }

  private Set<String> listedChromosomes() {
    Column column = variants.getMetadata().getColumn(CHROMOSOME);
    String refSchema = column.getRefSchemaName();
    String ontologySchemaName = refSchema == null ? schema.getName() : refSchema;
    Schema ontologySchema = schema.getDatabase().getSchema(ontologySchemaName);
    if (ontologySchema == null) {
      throw new MolgenisException(
          "The list of chromosomes is in schema "
              + ontologySchemaName
              + ", which you cannot see. Ask for view permission on it");
    }
    return ontologySchema.getTable(column.getRefTableName()).retrieveRows().stream()
        .map(row -> row.getString("name"))
        .collect(Collectors.toSet());
  }

  private Map<String, Target> resolveTargets(List<String> names) {
    if (experimentParameter != null && names.size() > 1) {
      throw new MolgenisException(
          "'Experiment id' (experiment=) works for a file with one sample, and this file has "
              + names.size());
    }
    Map<String, Row> samples = resolveSamples(names);
    List<String> ids = samples.values().stream().map(row -> row.getString(ID)).toList();
    Map<String, List<Row>> experiments = experimentsBySample(ids);
    Map<String, Target> result = new LinkedHashMap<>();
    for (Map.Entry<String, Row> entry : samples.entrySet()) {
      String sample = entry.getValue().getString(ID);
      result.put(
          entry.getKey(),
          new Target(
              personOf(sample, entry.getValue()), sample, experimentOf(sample, experiments)));
    }
    return result;
  }

  /** Every name of the file must match exactly one sample on the same id column. */
  private Map<String, Row> resolveSamples(List<String> names) {
    List<String> refused = new ArrayList<>();
    for (String column : SAMPLE_ID_COLUMNS) {
      Map<String, List<Row>> matches = matchesOn(column, names);
      List<String> none = names.stream().filter(name -> matches.get(name).isEmpty()).toList();
      List<String> several = names.stream().filter(name -> matches.get(name).size() > 1).toList();
      if (none.isEmpty() && several.isEmpty()) {
        return oneSampleEach(column, names, matches);
      }
      refused.add(column + ": " + describe(none, several));
    }
    throw new MolgenisException(
        "The sample columns of the file match no id column of Samples on all names, so nothing is"
            + " loaded. Per column in schema "
            + schema.getName()
            + ", "
            + String.join("; ", refused));
  }

  private static Map<String, Row> oneSampleEach(
      String column, List<String> names, Map<String, List<Row>> matches) {
    Map<String, Row> result = new LinkedHashMap<>();
    Map<String, String> nameOfSample = new HashMap<>();
    for (String name : names) {
      Row row = matches.get(name).get(0);
      String earlier = nameOfSample.put(row.getString(ID), name);
      if (earlier != null) {
        throw new MolgenisException(
            "The sample columns "
                + earlier
                + " and "
                + name
                + " both match sample "
                + row.getString(ID)
                + " on "
                + column
                + ", so nothing is loaded");
      }
      result.put(name, row);
    }
    return result;
  }

  private static String describe(List<String> none, List<String> several) {
    List<String> parts = new ArrayList<>();
    if (!none.isEmpty()) {
      parts.add("no sample for " + none);
    }
    if (!several.isEmpty()) {
      parts.add("several samples for " + several);
    }
    return String.join(" and ", parts);
  }

  private Map<String, List<Row>> matchesOn(String column, List<String> names) {
    Map<String, List<Row>> matches = new HashMap<>();
    names.forEach(name -> matches.put(name, new ArrayList<>()));
    for (Row row :
        schema.getTable("Samples").where(f(column, EQUALS, names.toArray())).retrieveRows()) {
      String[] values = row.getStringArray(column);
      if (values != null) {
        for (String value : new LinkedHashSet<>(Arrays.asList(values))) {
          if (matches.containsKey(value)) {
            matches.get(value).add(row);
          }
        }
      }
    }
    return matches;
  }

  private static String personOf(String sample, Row row) {
    String[] individuals = row.getStringArray("individuals");
    if (individuals == null || individuals.length != 1) {
      throw new MolgenisException(
          "Sample "
              + sample
              + " must have one individual, and has "
              + (individuals == null ? 0 : Arrays.toString(individuals)));
    }
    return individuals[0];
  }

  private Map<String, List<Row>> experimentsBySample(List<String> samples) {
    Map<String, List<Row>> experiments = new HashMap<>();
    for (Row row :
        schema
            .getTable("Experiments")
            .where(f(SAMPLE, f(ID, EQUALS, samples.toArray())))
            .retrieveRows()) {
      experiments.computeIfAbsent(row.getString(SAMPLE), key -> new ArrayList<>()).add(row);
    }
    return experiments;
  }

  private String experimentOf(String sample, Map<String, List<Row>> experiments) {
    List<Row> own = experiments.getOrDefault(sample, List.of());
    List<String> ids = own.stream().map(row -> row.getString(ID)).toList();
    Row chosen;
    if (experimentParameter != null) {
      chosen =
          own.stream()
              .filter(row -> row.getString(ID).equals(experimentParameter))
              .findFirst()
              .orElseThrow(
                  () ->
                      new MolgenisException(
                          "Experiment "
                              + experimentParameter
                              + " is not an experiment of sample "
                              + sample
                              + ": "
                              + ids));
    } else if (own.size() == 1) {
      chosen = own.get(0);
    } else {
      throw new MolgenisException(
          "Sample "
              + sample
              + (own.isEmpty()
                  ? " has no experiment"
                  : " has several experiments, name one in 'Experiment id', or send experiment=<id>: "
                      + ids));
    }
    VcfBuild.requireExperimentGrch38(
        chosen.getString(ID), chosen.getString("reference genome used"));
    return chosen.getString(ID);
  }

  private void addRecord(String line) throws IOException {
    if (line.isBlank()) {
      throw new MolgenisException("Line " + lineNumber + " is blank");
    }
    if (line.startsWith("#")) {
      throw new MolgenisException(
          "Line "
              + lineNumber
              + " starts with # after the header. A file has one header, so a second header is not"
              + " accepted");
    }
    VariantContext record;
    List<Genotype> genotypes;
    try {
      record = codec.decode(line);
      genotypes = record.getGenotypes();
    } catch (RuntimeException e) {
      input.requireComplete();
      throw new MolgenisException(
          "Line " + lineNumber + " is not valid: " + detail(e.getMessage()), e);
    }
    buildSaid |= VcfBuild.judgeRefSeq(record.getContig());
    for (Allele alt : record.getAlternateAlleles()) {
      if (targets.isEmpty()) {
        addSite(record, alt);
      }
      for (Genotype genotype : genotypes) {
        if (targets.containsKey(genotype.getSampleName()) && genotype.getAlleles().contains(alt)) {
          addCall(record, alt, genotype);
        }
      }
    }
  }

  private boolean isLoadable(String chromosome, Allele alt) {
    boolean loadable =
        !alt.isSymbolic() && !Allele.SPAN_DEL.equals(alt) && chromosomes.contains(chromosome);
    if (!loadable) {
      skipped++;
    }
    return loadable;
  }

  private void addSite(VariantContext record, Allele alt) {
    String chromosome = VariantForm.chromosome(record.getContig());
    if (!isLoadable(chromosome, alt)) {
      return;
    }
    VariantForm.Shortest variant = shortest(record, alt);
    String id = variantId(chromosome, variant);
    if (pendingVariants.putIfAbsent(id, variantRow(id, chromosome, variant)) != null) {
      skipped++;
    }
    if (pendingVariants.size() >= BATCH_SIZE) {
      flush();
    }
  }

  private static VariantForm.Shortest shortest(VariantContext record, Allele alt) {
    return VariantForm.shortest(
        record.getStart(), record.getReference().getBaseString(), alt.getBaseString());
  }

  private void addCall(VariantContext record, Allele alt, Genotype genotype) {
    String chromosome = VariantForm.chromosome(record.getContig());
    if (!isLoadable(chromosome, alt)) {
      return;
    }
    VariantForm.Shortest variant = shortest(record, alt);
    String sample = genotype.getSampleName();
    Target target = targets.get(sample);
    String callKey =
        String.join(
            "|",
            target.sample(),
            chromosome,
            String.valueOf(variant.position()),
            variant.ref(),
            variant.alt());
    if (!seen.add(hash(callKey))) {
      throw new MolgenisException(
          "Sample "
              + sample
              + " has variant "
              + chromosome
              + ":"
              + variant.position()
              + " "
              + variant.ref()
              + ">"
              + variant.alt()
              + " twice in the file");
    }
    String variantId = variantId(chromosome, variant);
    pendingVariants.computeIfAbsent(variantId, id -> variantRow(id, chromosome, variant));
    pending.add(
        new Row()
            .setString(INDIVIDUAL, target.individual())
            .setString(VARIANT, variantId)
            .setString(SAMPLE, target.sample())
            .setStringArray(EXPERIMENTS, target.experiment())
            .setString("zygosity", zygosity(genotype))
            .setInt("read depth", genotype.hasDP() ? genotype.getDP() : null)
            .setString("filter", filter(record, genotype)));
    if (pending.size() >= BATCH_SIZE) {
      flush();
    }
  }

  private static String zygosity(Genotype genotype) {
    List<Allele> alleles = genotype.getAlleles();
    if (alleles.stream().anyMatch(Allele::isNoCall)) {
      return null;
    }
    if (alleles.size() == 1) {
      return "hemizygous";
    }
    return new HashSet<>(alleles).size() == 1 ? "homozygous" : "heterozygous";
  }

  private static String filter(VariantContext record, Genotype genotype) {
    Set<String> failed = new TreeSet<>(record.getFilters());
    if (genotype.getFilters() != null) {
      failed.addAll(Arrays.asList(genotype.getFilters().split(";")));
    }
    if (!failed.isEmpty()) {
      return String.join(";", failed);
    }
    return record.filtersWereApplied() ? "PASS" : null;
  }

  private static Row variantRow(String id, String chromosome, VariantForm.Shortest variant) {
    return new Row()
        .setString(ID, id)
        .setString(ASSEMBLY, VcfBuild.GRCH38)
        .setString(CHROMOSOME, chromosome)
        .setLong(START, variant.position())
        .setString(REF, variant.ref())
        .setString(ALT, variant.alt());
  }

  private static String variantId(String chromosome, VariantForm.Shortest variant) {
    return String.join(
        ":",
        VcfBuild.GRCH38,
        chromosome,
        String.valueOf(variant.position()),
        allele(variant.ref()),
        allele(variant.alt()));
  }

  private static String allele(String bases) {
    if (bases.length() <= LONG_ALLELE) {
      return bases;
    }
    return bases.length() + "bp-" + sha256(bases).substring(0, 16);
  }

  private void flush() {
    if (pendingVariants.isEmpty()) {
      return;
    }
    int inserted = insertMissingVariants();
    if (targets.isEmpty()) {
      added += inserted;
      skipped += pendingVariants.size() - inserted;
    } else {
      saveObservations();
    }
    pending.clear();
    pendingVariants.clear();
  }

  private void saveObservations() {
    Map<String, List<String>> existing = existingExperiments();
    List<Row> toInsert = new ArrayList<>();
    List<Row> toUpdate = new ArrayList<>();
    for (Row row : pending) {
      List<String> before = existing.get(rowKey(row));
      if (before == null) {
        toInsert.add(row);
      } else {
        Set<String> experiments = new LinkedHashSet<>(before);
        experiments.addAll(Arrays.asList(row.getStringArray(EXPERIMENTS)));
        toUpdate.add(row.setStringArray(EXPERIMENTS, experiments.toArray(new String[0])));
      }
    }
    if (!toInsert.isEmpty()) {
      observed.insert(toInsert);
    }
    if (!toUpdate.isEmpty()) {
      observed.update(toUpdate);
    }
    added += toInsert.size();
    updated += toUpdate.size();
  }

  private int insertMissingVariants() {
    lockVariants();
    Set<String> stored =
        variants.where(f(ID, EQUALS, pendingVariants.keySet().toArray())).retrieveRows().stream()
            .map(row -> row.getString(ID))
            .collect(Collectors.toSet());
    List<Row> missing =
        pendingVariants.entrySet().stream()
            .filter(entry -> !stored.contains(entry.getKey()))
            .map(Map.Entry::getValue)
            .toList();
    if (!missing.isEmpty()) {
      variants.insert(missing);
    }
    return missing.size();
  }

  /** Holds until the commit, so a load that starts later reads the variant rows of this one. */
  private void lockVariants() {
    ((SqlDatabase) schema.getDatabase())
        .getJooq()
        .execute("SELECT pg_advisory_xact_lock(hashtext({0}))", "vcf-variants:" + schema.getName());
  }

  private Map<String, List<String>> existingExperiments() {
    Map<String, List<String>> experiments = new HashMap<>();
    List<Row> stored =
        observed
            .where(
                f(INDIVIDUAL, f(ID, EQUALS, column(INDIVIDUAL))),
                f(VARIANT, f(ID, EQUALS, column(VARIANT))),
                f(SAMPLE, f(ID, EQUALS, column(SAMPLE))))
            .retrieveRows();
    for (Row row : stored) {
      String[] before = row.getStringArray(EXPERIMENTS);
      experiments.put(rowKey(row), before == null ? List.of() : Arrays.asList(before));
    }
    return experiments;
  }

  private Object[] column(String name) {
    return pending.stream().map(row -> row.getValueMap().get(name)).distinct().toArray();
  }

  private static String rowKey(Row row) {
    return row.getString(INDIVIDUAL) + "|" + row.getString(VARIANT) + "|" + row.getString(SAMPLE);
  }

  /** 64 bits of SHA-256: a file of millions of calls keeps one long per call. */
  private static long hash(String key) {
    return ByteBuffer.wrap(digest(key)).getLong();
  }

  private static String sha256(String key) {
    return HexFormat.of().formatHex(digest(key));
  }

  private static byte[] digest(String key) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new MolgenisException("SHA-256 is not available", e);
    }
  }
}
