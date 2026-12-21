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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.utils.VariantForm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads the variants that the samples of a VCF file carry into `Variant observations`, with a row
 * in `Genomic variants` for each new variant, as a stream in batches. The caller runs it in one
 * transaction, so a refusal late in the file leaves nothing.
 */
final class VcfImport {

  record Result(int added, int updated, int skipped) {
    String message() {
      return "Added %d, updated %d and skipped %d observed variants"
          .formatted(added, updated, skipped);
    }
  }

  private record Target(String individual, String experiment) {}

  static final String OBSERVED = "Variant observations";
  static final String VARIANTS = "Genomic variants";
  private static final String VARIANT = "variant";
  private static final int LONG_ALLELE = 50;
  static final int BATCH_SIZE = 1000;
  private static final Logger logger = LoggerFactory.getLogger(VcfImport.class);
  private static final String ID = "id";
  private static final String INDIVIDUAL = "individual";
  private static final String SAMPLE = "sample";
  private static final String EXPERIMENT = "experiment";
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
          List.of(ID, "individuals"),
          "Experiments",
          List.of(ID, SAMPLE, "reference genome used"),
          VARIANTS,
          List.of(ID, ASSEMBLY, CHROMOSOME, START, REF, ALT),
          OBSERVED,
          List.of(
              VARIANT,
              INDIVIDUAL,
              SAMPLE,
              EXPERIMENT,
              ASSEMBLY,
              CHROMOSOME,
              START,
              REF,
              ALT,
              "zygosity",
              "read depth",
              "filter"));

  private void requireTablesAndColumns() {
    for (String name : List.of("Samples", "Experiments", VARIANTS, OBSERVED)) {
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
    requireTablesAndColumns();
    VCFHeader header = readHeader();
    String normal = normalSample(header);
    List<String> samples =
        header.getGenotypeSamples().stream().filter(sample -> !sample.equals(normal)).toList();
    if (samples.isEmpty()) {
      throw new MolgenisException("The file has no sample column to load");
    }
    buildSaid = VcfBuild.headerSaysGrch38(header, assemblyParameter);
    targets = resolveTargets(samples);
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
    return new Result(added, updated, skipped);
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
    Column column = observed.getMetadata().getColumn(CHROMOSOME);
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

  private Map<String, Target> resolveTargets(List<String> samples) {
    if (experimentParameter != null && samples.size() > 1) {
      throw new MolgenisException(
          "'Experiment id' (experiment=) works for a file with one sample, and this file has "
              + samples.size());
    }
    Map<String, String> persons = personsBySample(samples);
    Map<String, List<Row>> experiments = experimentsBySample(samples);
    Map<String, Target> result = new LinkedHashMap<>();
    for (String sample : samples) {
      result.put(sample, new Target(persons.get(sample), experimentOf(sample, experiments)));
    }
    return result;
  }

  private Map<String, String> personsBySample(List<String> samples) {
    Map<String, String> persons = new HashMap<>();
    for (Row row :
        schema.getTable("Samples").where(f(ID, EQUALS, samples.toArray())).retrieveRows()) {
      String[] individuals = row.getStringArray("individuals");
      String sample = row.getString(ID);
      if (individuals == null || individuals.length != 1) {
        throw new MolgenisException(
            "Sample "
                + sample
                + " must have one individual, and has "
                + (individuals == null ? 0 : Arrays.toString(individuals)));
      }
      persons.put(sample, individuals[0]);
    }
    Set<String> missing = new TreeSet<>(samples);
    missing.removeAll(persons.keySet());
    if (!missing.isEmpty()) {
      throw new MolgenisException("Sample not in schema " + schema.getName() + ": " + missing);
    }
    return persons;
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
      for (Genotype genotype : genotypes) {
        if (targets.containsKey(genotype.getSampleName()) && genotype.getAlleles().contains(alt)) {
          addCall(record, alt, genotype);
        }
      }
    }
  }

  private void addCall(VariantContext record, Allele alt, Genotype genotype) {
    String chromosome = VariantForm.chromosome(record.getContig());
    if (alt.isSymbolic() || Allele.SPAN_DEL.equals(alt) || !chromosomes.contains(chromosome)) {
      skipped++;
      return;
    }
    VariantForm.Shortest variant =
        VariantForm.shortest(
            record.getStart(), record.getReference().getBaseString(), alt.getBaseString());
    String sample = genotype.getSampleName();
    String callKey =
        String.join(
            "|",
            sample,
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
    Target target = targets.get(sample);
    String variantId = variantId(chromosome, variant);
    pendingVariants.computeIfAbsent(variantId, id -> variantRow(id, chromosome, variant));
    pending.add(
        new Row()
            .setString(VARIANT, variantId)
            .setString(INDIVIDUAL, target.individual())
            .setString(SAMPLE, sample)
            .setString(EXPERIMENT, target.experiment())
            .setString(ASSEMBLY, VcfBuild.GRCH38)
            .setString(CHROMOSOME, chromosome)
            .setLong(START, variant.position())
            .setString(REF, variant.ref())
            .setString(ALT, variant.alt())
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
    if (pending.isEmpty()) {
      return;
    }
    insertMissingVariants();
    Set<String> existing = existingKeys();
    List<Row> toInsert = new ArrayList<>();
    List<Row> toUpdate = new ArrayList<>();
    for (Row row : pending) {
      if (existing.contains(rowKey(row))) {
        toUpdate.add(row);
      } else {
        toInsert.add(row);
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
    pending.clear();
    pendingVariants.clear();
  }

  private void insertMissingVariants() {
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
  }

  /** Holds until the commit, so a load that starts later reads the variant rows of this one. */
  private void lockVariants() {
    ((SqlDatabase) schema.getDatabase())
        .getJooq()
        .execute("SELECT pg_advisory_xact_lock(hashtext({0}))", "vcf-variants:" + schema.getName());
  }

  private Set<String> existingKeys() {
    Set<String> keys = new HashSet<>();
    List<Row> stored =
        observed
            .where(
                f(VARIANT, f(ID, EQUALS, column(VARIANT))),
                f(SAMPLE, f(ID, EQUALS, column(SAMPLE))))
            .retrieveRows();
    for (Row row : stored) {
      keys.add(rowKey(row));
    }
    return keys;
  }

  private Object[] column(String name) {
    return pending.stream().map(row -> row.getValueMap().get(name)).distinct().toArray();
  }

  private static String rowKey(Row row) {
    return row.getString(VARIANT) + "|" + row.getString(SAMPLE);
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
