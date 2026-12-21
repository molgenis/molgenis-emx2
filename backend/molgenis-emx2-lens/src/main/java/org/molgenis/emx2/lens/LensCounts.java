package org.molgenis.emx2.lens;

import static org.molgenis.emx2.lens.LensSql.AGE_AT_DIAGNOSIS;
import static org.molgenis.emx2.lens.LensSql.CLINICAL;
import static org.molgenis.emx2.lens.LensSql.DIAGNOSIS;
import static org.molgenis.emx2.lens.LensSql.DISEASES;
import static org.molgenis.emx2.lens.LensSql.GENDER;
import static org.molgenis.emx2.lens.LensSql.INDIVIDUALS;
import static org.molgenis.emx2.lens.LensSql.PATIENT;
import static org.molgenis.emx2.lens.LensSql.SAMPLES;
import static org.molgenis.emx2.lens.LensSql.SAMPLE_KIND;
import static org.molgenis.emx2.lens.LensSql.SPECIMEN;
import static org.molgenis.emx2.lens.LensSql.UNKNOWN;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.beaconv2.CountsQuery;
import org.molgenis.emx2.lens.LensTree.Term;

/**
 * Answers the tree that Focus posts for the BBMRI Locator with the totals and the bars of its
 * charts. The rights rules of the Beacon of 0228 apply to every number, with the schema as the one
 * dataset.
 */
public final class LensCounts {

  private static final List<String> TABLES_READ = List.of(INDIVIDUALS, SAMPLES, DISEASES, CLINICAL);

  private LensCounts() {
    // no instances
  }

  /** The answer as {@code {totals, stratifiers}}, with {@code today} for the age of a donor. */
  public static Map<String, Object> answer(Schema schema, String body, LocalDate today) {
    if (!CountsQuery.isBeta(schema)) {
      throw new MolgenisException(
          "Schema "
              + schema.getName()
              + " has no table '"
              + CountsQuery.OBSERVED
              + "', so the Lens endpoint cannot answer for it");
    }
    List<Term> terms = LensTree.parse(body);
    AggregateLevel level = checkRights(schema, LensTree.asksVariant(terms));
    LensSql sql = new LensSql(schema, terms, today);
    List<Row> rows = CountsQuery.readAsAdmin(schema, sql.text(), sql.parameters());
    return shape(rows, level);
  }

  private static AggregateLevel checkRights(Schema schema, boolean asksVariant) {
    List<String> tables = new ArrayList<>(TABLES_READ);
    if (asksVariant) {
      tables.add(CountsQuery.OBSERVED);
    }
    for (String name : tables) {
      Table table = schema.getTable(name);
      if (table == null) {
        throw new MolgenisException("Schema " + schema.getName() + " has no table '" + name + "'");
      }
      Optional<String> problem = CountsQuery.rightsProblem(schema, table.getMetadata(), false);
      if (problem.isPresent()) {
        throw new MolgenisException(
            "Schema " + schema.getName() + ": the question cannot be answered, " + problem.get());
      }
    }
    return CountsQuery.weakestLevel(schema, tables);
  }

  private static Map<String, Object> shape(List<Row> rows, AggregateLevel level) {
    Map<String, Integer> totals = new LinkedHashMap<>();
    Map<String, Map<String, Integer>> bars = new LinkedHashMap<>();
    for (String stratifier : List.of(GENDER, AGE_AT_DIAGNOSIS, SAMPLE_KIND, DIAGNOSIS)) {
      bars.put(stratifier, new TreeMap<>());
    }
    for (Row row : rows) {
      String stratifier = row.getString("stratifier");
      int count = row.getInteger("n");
      if (PATIENT.equals(stratifier) || SPECIMEN.equals(stratifier)) {
        totals.put(stratifier, total(level, count));
      } else {
        String stratum = stratum(stratifier, row.getString("k"));
        if (stratum != null) {
          bars.get(stratifier).merge(stratum, count, Integer::sum);
        }
      }
    }
    bars.values().forEach(bar -> bar.replaceAll((stratum, count) -> level.round(count)));
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("totals", totals);
    answer.put("stratifiers", bars);
    return answer;
  }

  private static int total(AggregateLevel level, int count) {
    return count == 0 ? 0 : CountsQuery.total(level, List.of(count), count);
  }

  private static String stratum(String stratifier, String name) {
    return switch (stratifier) {
      case GENDER -> name == null ? UNKNOWN : valueOr(GENDER, name, UNKNOWN);
      case SAMPLE_KIND -> name == null ? null : BbmriTerms.group(SAMPLE_KIND).terms().get(name);
      default -> name;
    };
  }

  private static String valueOr(String key, String name, String otherwise) {
    String value = BbmriTerms.group(key).terms().get(name);
    return value == null ? otherwise : value;
  }
}
