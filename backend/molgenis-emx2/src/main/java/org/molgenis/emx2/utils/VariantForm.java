package org.molgenis.emx2.utils;

/** The one form in which a variant is stored and asked for, shared by the VCF import and Beacon. */
public final class VariantForm {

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

  /** The name of a chromosome in our list: without the prefix chr, so chr19 and 19 are the same. */
  public static String chromosome(String contig) {
    return contig.replaceFirst("^(?i)chr", "");
  }
}
