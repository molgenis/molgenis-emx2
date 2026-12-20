package org.molgenis.emx2.web;

import htsjdk.variant.vcf.VCFContigHeaderLine;
import htsjdk.variant.vcf.VCFHeader;
import htsjdk.variant.vcf.VCFHeaderLine;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.utils.VariantForm;

/** Decides from the header of a VCF file, and the request, whether the positions are GRCh38. */
final class VcfBuild {

  static final String GRCH38 = "GRCh38";
  private static final Pattern NAMES_GRCH38 =
      Pattern.compile("(?<![a-z0-9])(?:grch38|hg38|hs38(?:d1|dh)?)(?![a-z0-9])");
  private static final Pattern NAMES_OTHER =
      Pattern.compile(
          "(?<![a-z0-9])(?:grch3[67]|hg19|hg18|b37|g1k_v37|hs37(?:d5)?|ncbi3[67]"
              + "|chm13(?:v\\d+(?:\\.\\d+)?)?|t2t)(?![a-z0-9])");
  private static final Set<String> BUILD_KEYS = Set.of("reference", "assembly");
  private static final Map<String, Long> LENGTHS_GRCH38 =
      Map.ofEntries(
          Map.entry("1", 248956422L),
          Map.entry("2", 242193529L),
          Map.entry("3", 198295559L),
          Map.entry("4", 190214555L),
          Map.entry("5", 181538259L),
          Map.entry("6", 170805979L),
          Map.entry("7", 159345973L),
          Map.entry("8", 145138636L),
          Map.entry("9", 138394717L),
          Map.entry("10", 133797422L),
          Map.entry("11", 135086622L),
          Map.entry("12", 133275309L),
          Map.entry("13", 114364328L),
          Map.entry("14", 107043718L),
          Map.entry("15", 101991189L),
          Map.entry("16", 90338345L),
          Map.entry("17", 83257441L),
          Map.entry("18", 80373285L),
          Map.entry("19", 58617616L),
          Map.entry("20", 64444167L),
          Map.entry("21", 46709983L),
          Map.entry("22", 50818468L),
          Map.entry("X", 156040895L),
          Map.entry("Y", 57227415L));
  private static final Map<String, Long> LENGTHS_GRCH37 =
      Map.ofEntries(
          Map.entry("1", 249250621L),
          Map.entry("2", 243199373L),
          Map.entry("3", 198022430L),
          Map.entry("4", 191154276L),
          Map.entry("5", 180915260L),
          Map.entry("6", 171115067L),
          Map.entry("7", 159138663L),
          Map.entry("8", 146364022L),
          Map.entry("9", 141213431L),
          Map.entry("10", 135534747L),
          Map.entry("11", 135006516L),
          Map.entry("12", 133851895L),
          Map.entry("13", 115169878L),
          Map.entry("14", 107349540L),
          Map.entry("15", 102531392L),
          Map.entry("16", 90354753L),
          Map.entry("17", 81195210L),
          Map.entry("18", 78077248L),
          Map.entry("19", 59128983L),
          Map.entry("20", 63025520L),
          Map.entry("21", 48129895L),
          Map.entry("22", 51304566L),
          Map.entry("X", 155270560L),
          Map.entry("Y", 59373566L));

  private VcfBuild() {
    // hide constructor
  }

  /**
   * Refuses a header or request that names another build. Returns whether the header or the request
   * says GRCh38. A file that does not say so is refused by {@link #requireSaid} once the records
   * are read, because a record can say it with a RefSeq id.
   */
  static boolean headerSaysGrch38(VCFHeader header, String assemblyParameter) {
    boolean says38 = false;
    if (assemblyParameter != null) {
      says38 = judge(names(assemblyParameter), "The parameter assembly", assemblyParameter);
    }
    for (VCFHeaderLine line : header.getMetaDataInInputOrder()) {
      if (BUILD_KEYS.contains(line.getKey())) {
        says38 |= judge(namesInPath(line.getValue()), "The header line " + line, line.getValue());
      }
    }
    for (VCFContigHeaderLine contig : header.getContigLines()) {
      says38 |= judgeContig(contig);
    }
    return says38;
  }

  static void requireSaid(boolean says38) {
    if (!says38) {
      throw new MolgenisException(
          "The file does not say which genome build it uses. Only GRCh38 can be loaded."
              + " Tick 'The file uses genome build GRCh38', or send assembly=GRCh38");
    }
  }

  private static boolean judge(Optional<Boolean> grch38, String source, String text) {
    if (grch38.isPresent() && !grch38.get()) {
      throw new MolgenisException(
          source + " names another genome build than GRCh38. Only GRCh38 can be loaded: " + text);
    }
    return grch38.orElse(false);
  }

  /** The file name decides when it names a build, and otherwise the folders do. */
  private static Optional<Boolean> namesInPath(String path) {
    Optional<Boolean> byFile = names(path.substring(path.lastIndexOf('/') + 1));
    return byFile.isPresent() ? byFile : names(path);
  }

  /** Reads only the assembly, the accessions and the length of a contig, never its md5. */
  private static boolean judgeContig(VCFContigHeaderLine contig) {
    Map<String, String> fields = contig.getGenericFields();
    boolean says38 = false;
    String assembly = fields.get("assembly");
    if (assembly != null) {
      says38 = judge(names(assembly), "The header line " + contig, assembly);
    }
    says38 |= judgeRefSeq(contig.getID());
    for (String field : Arrays.asList(contig.getID(), assembly, fields.get("URL"))) {
      if (field != null) {
        says38 |= judge(accession(field), "The header line " + contig, field);
      }
    }
    return says38 | lengthSays38(contig);
  }

  /** Empty when the text names no build. False when it names another build than GRCh38. */
  private static Optional<Boolean> names(String text) {
    String lower = text.toLowerCase(Locale.ROOT);
    if (NAMES_OTHER.matcher(lower).find()) {
      return Optional.of(false);
    }
    Optional<Boolean> byAccession = accession(text);
    if (byAccession.isPresent()) {
      return byAccession;
    }
    return NAMES_GRCH38.matcher(lower).find() ? Optional.of(true) : Optional.empty();
  }

  private static Optional<Boolean> accession(String text) {
    return VariantForm.accessionBuild(text);
  }

  /** A RefSeq id of GRCh38 says the build, another version of it is refused. */
  static boolean judgeRefSeq(String contig) {
    return judge(VariantForm.refSeqBuild(contig), "The contig " + contig, contig);
  }

  private static boolean lengthSays38(VCFContigHeaderLine contig) {
    String length = contig.getGenericFields().get("length");
    if (length == null) {
      return false;
    }
    String name = VariantForm.chromosome(contig.getID());
    long value;
    try {
      value = Long.parseLong(length);
    } catch (NumberFormatException e) {
      return false;
    }
    if (value == LENGTHS_GRCH37.getOrDefault(name, -1L)) {
      throw new MolgenisException(
          "The length of contig "
              + contig.getID()
              + " is that of GRCh37. Only GRCh38 can be loaded");
    }
    return value == LENGTHS_GRCH38.getOrDefault(name, -1L);
  }

  /** The reference genome of an experiment, when it names one that is not GRCh38. */
  static void requireExperimentGrch38(String experiment, String referenceGenome) {
    if (referenceGenome != null && !referenceGenome.startsWith(GRCH38)) {
      throw new MolgenisException(
          "Experiment "
              + experiment
              + " has reference genome "
              + referenceGenome
              + ". Only GRCh38 can be loaded");
    }
  }
}
