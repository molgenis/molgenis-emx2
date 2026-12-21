package org.molgenis.emx2.lens;

import static org.molgenis.emx2.lens.LensTree.Key;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.beaconv2.CountsQuery;
import org.molgenis.emx2.beaconv2.CountsQuestion.Variant;
import org.molgenis.emx2.lens.LensTree.Atom;
import org.molgenis.emx2.lens.LensTree.Range;
import org.molgenis.emx2.lens.LensTree.Term;

/**
 * One SQL query for a whole answer: the pairs of person and sample that match, then the totals and
 * the bars of every stratifier counted from those pairs. The aliases are p for a person, s for a
 * sample and dx for a row of {@code Disease history} of a person.
 */
final class LensSql {

  static final String PATIENT = "patient";
  static final String SPECIMEN = "specimen";
  static final String GENDER = "gender";
  static final String AGE_AT_DIAGNOSIS = "age_at_diagnosis";
  static final String DIAGNOSIS = "diagnosis";
  static final String SAMPLE_KIND = "sample_kind";
  static final String UNKNOWN = "unknown";

  static final String INDIVIDUALS = "Individuals";
  static final String SAMPLES = "Samples";
  static final String CLINICAL = "Clinical observations";
  static final String DISEASES = "Disease history";

  private static final String ID = "\"id\"";
  private static final String FALSE = "FALSE";
  private static final String UNCHARTED_GENDER = "sex_uncharted";
  private static final String UNCHARTED_STORAGE = "storage_temperature_uncharted";
  private static final String YEARS = "dx.years";
  private static final String DAY = "dx.day";
  private static final String OR = " OR ";
  private static final String AND = " AND ";
  private static final String PEOPLE_OF_MATCH = "(SELECT DISTINCT person FROM m)";

  private final Schema schema;
  private final List<Term> terms;
  private final LocalDate today;
  private final Map<String, Object> parameters = new HashMap<>();
  private int counter;

  LensSql(Schema schema, List<Term> terms, LocalDate today) {
    this.schema = schema;
    this.terms = terms;
    this.today = today;
  }

  Map<String, Object> parameters() {
    return parameters;
  }

  String text() {
    String where = terms.stream().map(this::term).collect(Collectors.joining(OR));
    return "WITH dx(person, code, years, day) AS ("
        + diagnoses()
        + "), sample_person(sample, person) AS ("
        + samplePeople()
        + "), m(person, sample) AS (SELECT DISTINCT p."
        + ID
        + ", s."
        + ID
        + " FROM "
        + table(INDIVIDUALS)
        + " p LEFT JOIN sample_person sp ON sp.person = p."
        + ID
        + " LEFT JOIN "
        + own(SAMPLES)
        + " s ON s."
        + ID
        + " = sp.sample WHERE "
        + where
        + ") "
        + totals()
        + byGender()
        + byAge()
        + byDiagnosis()
        + byKind();
  }

  private String diagnoses() {
    Column diagnosis = schema.getTable(DISEASES).getMetadata().getColumn("clinical diagnosis");
    return "SELECT u.person, CASE WHEN coalesce(d.\"codesystem\", '') IN ('ICD-10', '') THEN d.\"code\" END,"
        + " CAST(date_part('year', dh.\"age at diagnosis\") AS int), ob.\"date of observation\""
        + " FROM "
        + table(CLINICAL)
        + " co JOIN "
        + quote(
            schema.getTable(CLINICAL).getMetadata().getColumn("date of observation").getTableName())
        + " ob ON ob."
        + ID
        + " = co."
        + ID
        + " CROSS JOIN LATERAL unnest(co.\"individuals\") AS u(person) JOIN "
        + table(DISEASES)
        + " dh ON dh.\"part of clinical observation\" = co."
        + ID
        + " LEFT JOIN "
        + quote(diagnosis.getRefSchemaName())
        + "."
        + quote(diagnosis.getRefTableName())
        + " d ON d.\"name\" = dh.\"clinical diagnosis\"";
  }

  private String samplePeople() {
    String classes =
        schema.getTable(SAMPLES).getMetadata().getInheritanceTree().stream()
            .map(
                sample ->
                    "'" + (schema.getName() + "." + sample.getTableName()).replace("'", "''") + "'")
            .collect(Collectors.joining(", "));
    return "SELECT s."
        + ID
        + ", u.person FROM "
        + table(SAMPLES)
        + " s CROSS JOIN LATERAL unnest(s.\"individuals\") AS u(person) WHERE s.\"mg_tableclass\" IN ("
        + classes
        + ")";
  }

  private static String totals() {
    return "SELECT 'patient' AS stratifier, CAST(NULL AS text) AS k, count(DISTINCT person) AS n FROM m"
        + " UNION ALL SELECT 'specimen', NULL, count(DISTINCT sample) FROM m";
  }

  private String byGender() {
    BbmriTerms.Group group = BbmriTerms.group(GENDER);
    String column = "p." + quote(group.column());
    return " UNION ALL SELECT 'gender', CAST("
        + column
        + " AS text), count(*) FROM "
        + PEOPLE_OF_MATCH
        + " mp JOIN "
        + table(group.table())
        + " p ON p."
        + ID
        + " = mp.person GROUP BY "
        + column;
  }

  private static String byAge() {
    return " UNION ALL SELECT 'age_at_diagnosis', CASE WHEN a.y IS NULL THEN 'unknown' ELSE CAST((a.y / 10) * 10 AS text) END, count(*)"
        + " FROM (SELECT mp.person, (SELECT min(dx.years) FROM dx WHERE dx.person = mp.person) AS y FROM "
        + PEOPLE_OF_MATCH
        + " mp) a GROUP BY 2";
  }

  private static String byDiagnosis() {
    return " UNION ALL SELECT 'diagnosis', dx.code, count(*) FROM dx JOIN "
        + PEOPLE_OF_MATCH
        + " mp ON mp.person = dx.person WHERE dx.code IS NOT NULL GROUP BY dx.code";
  }

  private String byKind() {
    BbmriTerms.Group group = BbmriTerms.group(SAMPLE_KIND);
    String column = "s." + quote(group.column());
    return " UNION ALL SELECT 'sample_kind', CAST("
        + column
        + " AS text), count(*) FROM (SELECT DISTINCT sample FROM m WHERE sample IS NOT NULL) ms JOIN "
        + own(group.table())
        + " s ON s."
        + ID
        + " = ms.sample WHERE "
        + column
        + " IS NOT NULL GROUP BY "
        + column;
  }

  private String term(Term term) {
    if (term.atoms().isEmpty()) {
      return "TRUE";
    }
    return term.atoms().stream().map(this::atom).collect(Collectors.joining(AND, "(", ")"));
  }

  private String atom(Atom atom) {
    List<Object> values = atom.values();
    return switch (atom.key()) {
      case GENDER -> mapped(Key.GENDER, values, UNCHARTED_GENDER, true);
      case SAMPLE_KIND -> mapped(Key.SAMPLE_KIND, values, null, false);
      case STORAGE_TEMPERATURE -> mapped(Key.STORAGE_TEMPERATURE, values, UNCHARTED_STORAGE, false);
      case DIAGNOSIS -> diagnosis(values);
      case DIAGNOSIS_AGE_DONOR -> inDiagnoses(YEARS, ranges(YEARS, values, "long"));
      case DATE_OF_DIAGNOSIS -> inDiagnoses(DAY, ranges(DAY, values, "date"));
      case DONOR_AGE -> ranges(donorAge(), values, "long");
      case SAMPLING_DATE -> ranges("s.\"date of collection\"", values, "date");
      case GENOMIC_VARIANT -> variants(values);
    };
  }

  private String mapped(Key key, List<Object> values, String uncharted, boolean emptyIsUncharted) {
    BbmriTerms.Group group = BbmriTerms.group(key.id);
    String column = (INDIVIDUALS.equals(group.table()) ? "p." : "s.") + quote(group.column());
    List<Object> names = new ArrayList<>();
    boolean asksUncharted = false;
    for (Object value : values) {
      if (value.equals(uncharted)) {
        asksUncharted = true;
        names.addAll(group.unmapped());
      } else {
        names.addAll(group.termsOf((String) value));
      }
    }
    List<String> parts = new ArrayList<>();
    if (!names.isEmpty()) {
      parts.add(column + " IN (" + binds(names) + ")");
    }
    if (asksUncharted && emptyIsUncharted) {
      parts.add(column + " IS NULL");
    }
    return parts.isEmpty() ? FALSE : parts.stream().collect(Collectors.joining(OR, "(", ")"));
  }

  private String diagnosis(List<Object> codes) {
    return inDiagnoses("dx.code", "dx.code IN (" + binds(codes) + ")");
  }

  private static String inDiagnoses(String column, String condition) {
    return "p."
        + ID
        + " IN (SELECT dx.person FROM dx WHERE "
        + column
        + " IS NOT NULL AND "
        + condition
        + ")";
  }

  private String ranges(String expression, List<Object> values, String type) {
    List<String> alternatives = new ArrayList<>();
    for (Object value : values) {
      Range<?> range = (Range<?>) value;
      List<String> parts = new ArrayList<>();
      parts.add(expression + " IS NOT NULL");
      if (range.min() != null) {
        parts.add(expression + " >= " + bind(range.min(), type));
      }
      if (range.max() != null) {
        parts.add(expression + " <= " + bind(range.max(), type));
      }
      alternatives.add(String.join(AND, parts));
    }
    return alternatives.stream().collect(Collectors.joining(OR, "(", ")"));
  }

  private String donorAge() {
    parameters.put("today", today);
    return "(CASE WHEN p.\"date of birth\" IS NOT NULL THEN date_part('year', age(CAST(${today:date} AS date), p.\"date of birth\"))"
        + " WHEN p.\"year of birth\" IS NOT NULL THEN date_part('year', CAST(${today:date} AS date)) - p.\"year of birth\" END)";
  }

  private String variants(List<Object> values) {
    List<String> alternatives = new ArrayList<>();
    for (Object value : values) {
      String carriers = CountsQuery.carriers(schema, (Variant) value, "v" + next(), parameters);
      alternatives.add("p." + ID + " IN (" + carriers + ")");
    }
    return alternatives.stream().collect(Collectors.joining(OR, "(", ")"));
  }

  private int next() {
    counter++;
    return counter;
  }

  private String binds(List<Object> values) {
    return values.stream().map(value -> bind(value, null)).collect(Collectors.joining(", "));
  }

  private String bind(Object value, String type) {
    String name = "p" + next();
    parameters.put(name, value);
    return "${" + name + (type == null ? "" : ":" + type) + "}";
  }

  private String own(String name) {
    return quote(schema.getTable(name).getMetadata().getTableName());
  }

  private String table(String name) {
    return quote(schema.getTable(name).getMetadata().getRootTable().getTableName());
  }

  private static String quote(String identifier) {
    return "\"" + identifier.replace("\"", "\"\"") + "\"";
  }
}
