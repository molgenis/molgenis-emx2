package org.molgenis.emx2.web.lens;

import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.BETWEEN;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Operator.LIKE;
import static org.molgenis.emx2.Operator.NOT_LIKE;

import io.javalin.http.BadRequestResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.molgenis.emx2.Filter;

/** A genomic position, counted from 1; with alleles it asks for that start, else for an overlap */
record LensPosition(
    @Nullable String build,
    String chromosome,
    int start,
    int stop,
    @Nullable String ref,
    @Nullable String alt)
    implements LensMatch {

  static final String BUILD_PART = "build";
  static final String CHROMOSOME_PART = "chromosome";
  static final String START_PART = "start";
  static final String STOP_PART = "stop";
  static final String REF_PART = "ref";
  static final String ALT_PART = "alt";
  private static final String FORMS =
      "chr:pos, chr:pos-end or chr:pos:ref:alt, each with an optional 'build:' in front";
  private static final Pattern TEXT =
      Pattern.compile(
          "(?:(?<build>[\\w.-]+):)??"
              + "(?<chromosome>[\\w.]+):(?<start>\\d{1,10})"
              // no %, _ or \ in an allele: it is used as a LIKE pattern
              + "(?:-(?<stop>\\d{1,10})|:(?<ref>[A-Za-z*.-]+):(?<alt>[A-Za-z*.-]+))?");
  private static final Pattern BUILD_NAME =
      Pattern.compile("(?<assembly>[^.]+)(?<patch>\\.p\\d+)?", Pattern.CASE_INSENSITIVE);
  private static final int PATCHES = 20;
  private static final String CHR = "chr";

  static LensPosition parse(String text, LensMapping.Key key) {
    Matcher parts = TEXT.matcher(text);
    if (!parts.matches()) {
      throw wrong(text, key);
    }
    long start = Long.parseLong(parts.group(START_PART));
    long stop = parts.group(STOP_PART) == null ? start : Long.parseLong(parts.group(STOP_PART));
    if (start < 1 || stop < start || stop > Integer.MAX_VALUE) {
      throw wrong(text, key);
    }
    String chromosome = parts.group(CHROMOSOME_PART);
    if (chromosome.regionMatches(true, 0, CHR, 0, CHR.length())) {
      chromosome = chromosome.substring(CHR.length());
    }
    return new LensPosition(
        parts.group(BUILD_PART),
        chromosome.toUpperCase(Locale.ROOT),
        (int) start,
        (int) stop,
        parts.group(REF_PART),
        parts.group(ALT_PART));
  }

  private static BadRequestResponse wrong(String text, LensMapping.Key key) {
    return new BadRequestResponse(
        "Value '"
            + LensQuery.shortened(text)
            + "' of filter key '"
            + key.name()
            + "' is not of the form "
            + FORMS);
  }

  /** The filter on one variant, under the column names of a mapping */
  Filter filter(Map<String, String> columns) {
    List<Filter> all = new ArrayList<>();
    all.add(f(columns.get(CHROMOSOME_PART), EQUALS, chromosome, CHR + chromosome));
    if (build != null) {
      all.add(f(columns.get(BUILD_PART), EQUALS, builds(build).toArray()));
    }
    String startColumn = columns.get(START_PART);
    if (ref == null) {
      String stopColumn = columns.get(STOP_PART);
      all.add(f(startColumn, BETWEEN, null, stop));
      all.add(
          or(
              f(stopColumn, BETWEEN, start, null),
              and(f(stopColumn, IS_NULL, true), f(startColumn, BETWEEN, start, null))));
    } else {
      all.add(f(startColumn, EQUALS, start));
      all.addAll(ignoringCase(columns.get(REF_PART), ref));
      all.addAll(ignoringCase(columns.get(ALT_PART), alt));
    }
    return and(all);
  }

  /** LIKE looks for the text anywhere, so also refuse every longer value */
  private static List<Filter> ignoringCase(String column, String allele) {
    return List.of(f(column, LIKE, allele), f(column, NOT_LIKE, "_".repeat(allele.length() + 1)));
  }

  private static List<String> builds(String build) {
    Matcher parts = BUILD_NAME.matcher(build);
    Optional<Assembly> known =
        parts.matches() ? Assembly.of(parts.group("assembly")) : Optional.empty();
    if (known.isEmpty()) {
      return List.of(build);
    }
    String name = known.get().name;
    String patch = parts.group("patch");
    if (patch != null) {
      return List.of(name + patch.toLowerCase(Locale.ROOT));
    }
    return Stream.concat(
            Stream.of(name, known.get().alias),
            IntStream.rangeClosed(1, PATCHES).mapToObj(number -> name + ".p" + number))
        .toList();
  }

  /** The builds that have a second name */
  private enum Assembly {
    HUMAN_37("GRCh37", "hg19"),
    HUMAN_38("GRCh38", "hg38");

    private final String name;
    private final String alias;

    Assembly(String name, String alias) {
      this.name = name;
      this.alias = alias;
    }

    static Optional<Assembly> of(String text) {
      return Stream.of(values())
          .filter(
              assembly ->
                  assembly.name.equalsIgnoreCase(text) || assembly.alias.equalsIgnoreCase(text))
          .findFirst();
    }
  }
}
