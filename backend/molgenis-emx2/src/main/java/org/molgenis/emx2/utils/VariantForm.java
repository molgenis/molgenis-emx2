package org.molgenis.emx2.utils;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The one form in which a variant is stored and asked for, shared by the VCF import and Beacon. */
public final class VariantForm {

  private static final String MITOCHONDRIAL = "MT";
  private static final String REFSEQ_PREFIX = "refseq:";
  private static final Pattern REFSEQ = Pattern.compile("NC_(\\d{6})\\.(\\d+)");

  /** GRCh38 and its patch releases, as stored in the genome accessions. */
  public static final String GRCH38_RELEASES = "GRCh38(\\.p[0-9]+)?";

  private static final Pattern GRCH38_NAME = Pattern.compile("(?i)" + GRCH38_RELEASES + "|hg38");
  private static final Pattern ACCESSION = Pattern.compile("(GC[AF])_000001405\\.(\\d+)");
  private static final int FIRST_GCA_GRCH38 = 15;
  private static final int FIRST_GCF_GRCH38 = 26;

  /** The RefSeq ids of GRCh38, from https://www.ncbi.nlm.nih.gov/grc/human/data?asm=GRCh38. */
  private static final Map<String, String> REFSEQ_GRCH38 =
      Map.ofEntries(
          Map.entry("1", "NC_000001.11"),
          Map.entry("2", "NC_000002.12"),
          Map.entry("3", "NC_000003.12"),
          Map.entry("4", "NC_000004.12"),
          Map.entry("5", "NC_000005.10"),
          Map.entry("6", "NC_000006.12"),
          Map.entry("7", "NC_000007.14"),
          Map.entry("8", "NC_000008.11"),
          Map.entry("9", "NC_000009.12"),
          Map.entry("10", "NC_000010.11"),
          Map.entry("11", "NC_000011.10"),
          Map.entry("12", "NC_000012.12"),
          Map.entry("13", "NC_000013.11"),
          Map.entry("14", "NC_000014.9"),
          Map.entry("15", "NC_000015.10"),
          Map.entry("16", "NC_000016.10"),
          Map.entry("17", "NC_000017.11"),
          Map.entry("18", "NC_000018.10"),
          Map.entry("19", "NC_000019.10"),
          Map.entry("20", "NC_000020.11"),
          Map.entry("21", "NC_000021.9"),
          Map.entry("22", "NC_000022.11"),
          Map.entry("X", "NC_000023.11"),
          Map.entry("Y", "NC_000024.10"),
          Map.entry(MITOCHONDRIAL, "NC_012920.1"));

  /** A variant with the position of its first base, as in a VCF file. */
  public record Shortest(long position, String ref, String alt) {}

  private VariantForm() {
    // hide constructor
  }

  /**
   * Removes the shared end, then the shared start, keeping one base in each allele, and moves the
   * position. Bases are in upper case.
   */
  public static Shortest shortest(long position, String ref, String alt) {
    String upperRef = ref.toUpperCase();
    String upperAlt = alt.toUpperCase();
    int end = 0;
    int shorter = Math.min(upperRef.length(), upperAlt.length());
    while (end < shorter - 1
        && upperRef.charAt(upperRef.length() - 1 - end)
            == upperAlt.charAt(upperAlt.length() - 1 - end)) {
      end++;
    }
    String ref1 = upperRef.substring(0, upperRef.length() - end);
    String alt1 = upperAlt.substring(0, upperAlt.length() - end);
    int start = 0;
    while (start < Math.min(ref1.length(), alt1.length()) - 1
        && ref1.charAt(start) == alt1.charAt(start)) {
      start++;
    }
    return new Shortest(position + start, ref1.substring(start), alt1.substring(start));
  }

  /**
   * The name of a chromosome in our list: without the prefix chr, so chr19 and 19 are the same, MT
   * for chrM, M, chrMT and MT, and the plain name for the RefSeq id of GRCh38, with or without the
   * prefix refseq:. A RefSeq id of another version is returned as it is, see {@link #refSeqBuild}.
   */
  public static String chromosome(String contig) {
    String name = withoutRefSeqPrefix(contig);
    for (Map.Entry<String, String> entry : REFSEQ_GRCH38.entrySet()) {
      if (entry.getValue().equals(name)) {
        return entry.getKey();
      }
    }
    name = name.replaceFirst("^(?i)chr", "").toUpperCase(Locale.ROOT);
    return "M".equals(name) ? MITOCHONDRIAL : name;
  }

  /** Whether a contig is 1 to 22, X, Y or MT after cleaning, in any of the accepted forms. */
  public static boolean isListed(String contig) {
    return REFSEQ_GRCH38.containsKey(chromosome(contig));
  }

  /**
   * Whether a RefSeq id is of GRCh38: empty when the contig is no RefSeq id of a chromosome, or
   * when the id is the same in GRCh37 (MT), false for another version of a chromosome.
   */
  public static Optional<Boolean> refSeqBuild(String contig) {
    String name = withoutRefSeqPrefix(contig);
    Matcher matcher = REFSEQ.matcher(name);
    if (!matcher.matches()) {
      return Optional.empty();
    }
    String number = matcher.group(1);
    boolean mitochondrial = REFSEQ_GRCH38.get(MITOCHONDRIAL).startsWith("NC_" + number);
    if (mitochondrial) {
      return name.equals(REFSEQ_GRCH38.get(MITOCHONDRIAL)) ? Optional.empty() : Optional.of(false);
    }
    boolean listed = REFSEQ_GRCH38.values().stream().anyMatch(id -> id.startsWith("NC_" + number));
    if (!listed) {
      return Optional.empty();
    }
    return Optional.of(REFSEQ_GRCH38.containsValue(name));
  }

  /** Empty when the text holds no accession of the GRC reference, else whether it is GRCh38. */
  public static Optional<Boolean> accessionBuild(String text) {
    Matcher matcher = ACCESSION.matcher(text);
    if (!matcher.find()) {
      return Optional.empty();
    }
    int first = "GCA".equals(matcher.group(1)) ? FIRST_GCA_GRCH38 : FIRST_GCF_GRCH38;
    return Optional.of(Integer.parseInt(matcher.group(2)) >= first);
  }

  /** Whether an assembly id of a question is GRCh38, a patch of it, hg38 or its accession. */
  public static boolean isGrch38(String assembly) {
    return GRCH38_NAME.matcher(assembly).matches()
        || (ACCESSION.matcher(assembly).matches() && accessionBuild(assembly).orElse(false));
  }

  private static String withoutRefSeqPrefix(String contig) {
    String name =
        contig.regionMatches(true, 0, REFSEQ_PREFIX, 0, REFSEQ_PREFIX.length())
            ? contig.substring(REFSEQ_PREFIX.length())
            : contig;
    return REFSEQ.matcher(name.toUpperCase(Locale.ROOT)).matches()
        ? name.toUpperCase(Locale.ROOT)
        : name;
  }
}
