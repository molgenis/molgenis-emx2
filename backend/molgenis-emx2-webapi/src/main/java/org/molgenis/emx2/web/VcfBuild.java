package org.molgenis.emx2.web;

import htsjdk.variant.vcf.VCFContigHeaderLine;
import htsjdk.variant.vcf.VCFHeader;
import htsjdk.variant.vcf.VCFHeaderLine;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.utils.VariantForm;

/** Decides from the header of a VCF file, and the request, whether the positions are GRCh38. */
final class VcfBuild {

  static final String GRCH38 = "GRCh38";
  private static final Pattern NAMES_GRCH38 = Pattern.compile("(?i)grch38|hg38|hs38");
  private static final Pattern NAMES_OTHER =
      Pattern.compile("(?i)grch3[67]|hg19|hg18|b37|v37|hs37|ncbi3[67]");
  private static final Pattern ACCESSION = Pattern.compile("(GC[AF])_000001405\\.(\\d+)");
  private static final Set<String> BUILD_KEYS = Set.of("reference", "assembly");
  private static final int FIRST_GCA_GRCH38 = 15;
  private static final int FIRST_GCF_GRCH38 = 26;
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
   * Refuses a file or request that names another build, and a file that does not say GRCh38 while
   * the request does not either.
   */
  static void requireGrch38(VCFHeader header, String assemblyParameter) {
    boolean says38 = false;
    if (assemblyParameter != null) {
      refuseOther(assemblyParameter, "The parameter assembly");
      says38 = NAMES_GRCH38.matcher(assemblyParameter).find();
    }
    for (VCFHeaderLine line : header.getMetaDataInInputOrder()) {
      if (BUILD_KEYS.contains(line.getKey())) {
        String text = line.getKey() + "=" + line.getValue();
        refuseOther(text, "The header line " + text);
        says38 |= namesGrch38(text);
      }
    }
    for (VCFContigHeaderLine contig : header.getContigLines()) {
      refuseOther(contig.toString(), "The header line " + contig);
      says38 |= namesGrch38(contig.toString()) | lengthSays38(contig);
    }
    if (!says38) {
      throw new MolgenisException(
          "The file does not say which genome build it uses. Only GRCh38 can be loaded."
              + " Send assembly=GRCh38 when the positions are on GRCh38");
    }
  }

  private static void refuseOther(String text, String source) {
    if (NAMES_OTHER.matcher(text).find() || isOtherAccession(text)) {
      throw new MolgenisException(
          source + " names another genome build than GRCh38. Only GRCh38 can be loaded: " + text);
    }
  }

  private static boolean namesGrch38(String text) {
    return NAMES_GRCH38.matcher(text).find() || accessionIsGrch38(text).orElse(false);
  }

  private static boolean isOtherAccession(String text) {
    return accessionIsGrch38(text).map(grch38 -> !grch38).orElse(false);
  }

  private static Optional<Boolean> accessionIsGrch38(String text) {
    Matcher matcher = ACCESSION.matcher(text);
    if (!matcher.find()) {
      return Optional.empty();
    }
    int first = "GCA".equals(matcher.group(1)) ? FIRST_GCA_GRCH38 : FIRST_GCF_GRCH38;
    return Optional.of(Integer.parseInt(matcher.group(2)) >= first);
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
