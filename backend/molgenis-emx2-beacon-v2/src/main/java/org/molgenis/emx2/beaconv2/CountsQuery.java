package org.molgenis.emx2.beaconv2;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.beaconv2.CountsQuestion.Diagnosis;
import org.molgenis.emx2.beaconv2.CountsQuestion.Region;
import org.molgenis.emx2.beaconv2.CountsQuestion.Variant;
import org.molgenis.emx2.utils.VariantForm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Answers a {@link CountsQuestion} on a registry of the patient registry beta. The server reads the
 * dataset ids and the ids of the people or samples as admin, after {@link #problem} has checked the
 * rights of the caller on every table that the question reads. The counts that the caller sees are
 * counted under the caller's own role, so Range and Aggregator round them as everywhere.
 */
public final class CountsQuery {

  public static final String OBSERVED = "Observed variants";
  private static final String INDIVIDUALS = "Individuals";
  private static final String SAMPLES = "Samples";
  private static final String RESOURCES = "Resources";
  private static final String SUBPOPULATIONS = "Subpopulations";
  private static final String CLINICAL = "Clinical observations";
  private static final String DISEASES = "Disease history";
  private static final String ID = "id";
  private static final String DATASET = "ds";
  private static final String GRCH38 = "^" + VariantForm.GRCH38_RELEASES + "$";
  private static final Logger logger = LoggerFactory.getLogger(CountsQuery.class);
  private static final String ONTOLOGY_CODE = "d.\"code\"";
  private static final Map<String, List<String>> COLUMNS_READ =
      Map.of(
          INDIVIDUALS, List.of(ID, "included in resources", "subpopulations"),
          SAMPLES, List.of(ID, "individuals", "included in resources"),
          OBSERVED,
              List.of(
                  "individual",
                  "sample",
                  "chromosome",
                  "start position",
                  "reference allele",
                  "alternate allele",
                  "genomic assembly id",
                  "stop position",
                  "filter"),
          SUBPOPULATIONS, List.of("resource", "name", "cohort role"),
          CLINICAL, List.of(ID, "individuals"),
          DISEASES, List.of("part of clinical observation", "clinical diagnosis"));
  private static final List<String> ONTOLOGY_COLUMNS_READ = List.of("name", "code", "codesystem");

  /** Ids per dataset, and the ids that count in total, which includes those in no dataset. */
  record Matches(Map<String, List<String>> byDataset, List<String> all) {
    boolean isEmpty() {
      return all.isEmpty();
    }
  }

  private final Schema schema;
  private final CountsQuestion question;
  private final Map<String, Object> parameters = new HashMap<>();

  CountsQuery(Schema schema, CountsQuestion question) {
    this.schema = requireNonNull(schema);
    this.question = requireNonNull(question);
  }

  public static boolean isBeta(Schema schema) {
    return schema.getTable(OBSERVED) != null;
  }

  /** What stops the caller from getting this answer, if anything. */
  Optional<String> problem(boolean existsOnly) {
    for (String name : tablesRead()) {
      Table table = schema.getTable(name);
      if (table == null) {
        return Optional.of("schema " + schema.getName() + " has no table '" + name + "'");
      }
      TableMetadata metadata = table.getMetadata();
      Optional<String> rights = rightsProblem(schema, metadata, existsOnly);
      if (rights.isPresent()) {
        return rights;
      }
      Optional<String> missing = missingColumn(name, metadata);
      if (missing.isPresent()) {
        return missing;
      }
    }
    return Optional.empty();
  }

  /** What stops the caller from counting this table, if anything. */
  public static Optional<String> rightsProblem(
      Schema schema, TableMetadata metadata, boolean existsOnly) {
    String name = metadata.getTableName();
    if (PermissionEvaluator.isRowLevelRestricted(schema, metadata)) {
      return Optional.of("your role is limited to some rows of table '" + name + "'");
    }
    boolean permitted =
        existsOnly
            ? PermissionEvaluator.canExists(schema, metadata)
            : PermissionEvaluator.canRange(schema, metadata);
    if (permitted) {
      return Optional.empty();
    }
    return Optional.of(
        "you need at least the right "
            + (existsOnly ? "Exists" : "Range")
            + " on table '"
            + name
            + "'");
  }

  private Optional<String> missingColumn(String name, TableMetadata metadata) {
    List<String> required = COLUMNS_READ.getOrDefault(name, List.of());
    for (String column : required) {
      if (metadata.getColumn(column) == null) {
        return Optional.of("table '" + name + "' has no column '" + column + "'");
      }
    }
    if (DISEASES.equals(name)) {
      return missingOntologyColumn(metadata.getColumn("clinical diagnosis"));
    }
    return Optional.empty();
  }

  private Optional<String> missingOntologyColumn(Column diagnosis) {
    try {
      TableMetadata ontology = diagnosis.getRefTable();
      for (String column : ONTOLOGY_COLUMNS_READ) {
        if (ontology.getColumn(column) == null) {
          return Optional.of(
              "ontology table '" + ontology.getTableName() + "' has no column '" + column + "'");
        }
      }
    } catch (MolgenisException e) {
      return Optional.of("the ontology of 'clinical diagnosis' cannot be found: " + e.getMessage());
    }
    return Optional.empty();
  }

  private Set<String> tablesRead() {
    Set<String> tables = new LinkedHashSet<>();
    boolean people = question.entryType() == EntryType.INDIVIDUALS;
    boolean personFilters = !question.diagnoses().isEmpty() || !question.roles().isEmpty();
    if (people || personFilters) {
      tables.add(INDIVIDUALS);
    }
    tables.add(SAMPLES);
    tables.add(RESOURCES);
    if (asksPosition()) {
      tables.add(OBSERVED);
    }
    if (!question.diagnoses().isEmpty()) {
      tables.add(CLINICAL);
      tables.add(DISEASES);
    }
    if (!question.roles().isEmpty()) {
      tables.add(SUBPOPULATIONS);
    }
    return tables;
  }

  Matches read() {
    return matches(readAsAdmin(schema, sql(), parameters));
  }

  /** Runs a counting query as admin, which is safe after the caller's rights have been checked. */
  public static List<Row> readAsAdmin(Schema schema, String sql, Map<String, Object> parameters) {
    Database database = schema.getDatabase();
    String schemaName = schema.getName();
    AtomicReference<List<Row>> rows = new AtomicReference<>(List.of());
    database.tx(
        tx -> {
          Username activeUser = tx.getActiveUsername();
          tx.becomeAdmin();
          try {
            rows.set(tx.getSchema(schemaName).retrieveSql(sql, parameters));
          } catch (RuntimeException e) {
            logger.error(
                "Counting question on schema {} failed: {}", schemaName, e.getMessage(), e);
            throw e;
          }
          tx.setActiveUser(activeUser);
        });
    return rows.get();
  }

  private static Matches matches(List<Row> rows) {
    Map<String, Set<String>> byDataset = new TreeMap<>();
    Set<String> all = new TreeSet<>();
    for (Row row : rows) {
      String id = row.getString(ID);
      all.add(id);
      String dataset = row.getString(DATASET);
      if (dataset != null) {
        byDataset.computeIfAbsent(dataset, key -> new TreeSet<>()).add(id);
      }
    }
    Map<String, List<String>> lists = new TreeMap<>();
    byDataset.forEach((dataset, ids) -> lists.put(dataset, List.copyOf(ids)));
    return new Matches(lists, List.copyOf(all));
  }

  /**
   * The number of ids as the weakest level of the caller on the tables that the question reads
   * shows it. Counting under one table's level would leak when another table is weaker.
   */
  int count(List<String> ids) {
    return weakestLevel().round(ids.size());
  }

  /**
   * The total as the weakest level shows it. An Aggregator sees a dataset below the threshold as
   * the threshold, and the people in no dataset are in the total only. An exact total would give
   * either away, so it is rounded up as for Range unless every match is in the largest dataset.
   */
  int total(Matches matches) {
    List<Integer> sizes = matches.byDataset().values().stream().map(List::size).toList();
    return total(weakestLevel(), sizes, matches.all().size());
  }

  /** The same rule for a count of {@code all} that sits in datasets of the given sizes. */
  public static int total(AggregateLevel level, Collection<Integer> datasetSizes, int all) {
    int largest = datasetSizes.stream().mapToInt(Integer::intValue).max().orElse(0);
    boolean hidesADataset =
        level == AggregateLevel.AGGREGATOR
            && (datasetSizes.stream()
                    .anyMatch(size -> size < AggregateLevel.AGGREGATE_COUNT_THRESHOLD)
                || all != largest);
    return (hidesADataset ? AggregateLevel.RANGE : level).round(all);
  }

  private AggregateLevel weakestLevel() {
    return weakestLevel(schema, tablesRead());
  }

  /** The weakest level of the caller on the given tables. */
  public static AggregateLevel weakestLevel(Schema schema, Collection<String> tables) {
    List<AggregateLevel> levels = new ArrayList<>();
    for (String name : tables) {
      levels.add(
          PermissionEvaluator.getAggregateLevel(schema, schema.getTable(name).getMetadata()));
    }
    return AggregateLevel.weakest(levels);
  }

  private String sql() {
    List<String> withs = new ArrayList<>(baseTables());
    question.variant().ifPresent(variant -> withs.add(observations(variant)));
    question.region().ifPresent(region -> withs.add(regionObservations(region)));
    if (!question.roles().isEmpty()) {
      withs.add(personRoles());
    }
    List<Diagnosis> diagnoses = question.diagnoses();
    for (int i = 0; i < diagnoses.size(); i++) {
      withs.add(diagnosis(i, diagnoses.get(i)));
    }
    List<String> conditions = new ArrayList<>();
    for (int i = 0; i < diagnoses.size(); i++) {
      conditions.add(
          "EXISTS (SELECT 1 FROM entity e JOIN diagnosis_%d dx ON dx.person = e.person WHERE e.id = c.id)"
              .formatted(i));
    }
    for (int i = 0; i < question.roles().size(); i++) {
      parameters.put("role" + i, question.roles().get(i));
      conditions.add(
          ("c.ds IS NOT NULL AND EXISTS (SELECT 1 FROM entity e JOIN person_role pr"
                  + " ON pr.person = e.person WHERE e.id = c.id AND pr.ds = c.ds"
                  + " AND pr.role = ${role%d})")
              .formatted(i));
    }
    return "WITH "
        + String.join(", ", withs)
        + " SELECT DISTINCT c.id AS id, c.ds AS ds FROM ("
        + candidates()
        + ") c WHERE "
        + (conditions.isEmpty() ? "TRUE" : String.join(" AND ", conditions));
  }

  private List<String> baseTables() {
    String samples = quote(root(SAMPLES));
    String classes = tableClasses();
    String individuals = quote(root(INDIVIDUALS));
    List<String> withs = new ArrayList<>();
    withs.add(
        "sample_ds(sample, ds) AS (SELECT m.\"id\", d.ds FROM %s m CROSS JOIN LATERAL unnest(m.\"included in resources\") AS d(ds) WHERE m.\"mg_tableclass\" IN (%s))"
            .formatted(samples, classes));
    withs.add(
        "sample_person(sample, person) AS (SELECT m.\"id\", p.person FROM %s m CROSS JOIN LATERAL unnest(m.\"individuals\") AS p(person) WHERE m.\"mg_tableclass\" IN (%s))"
            .formatted(samples, classes));
    withs.add(
        ("person_ds(person, ds) AS ("
                + "SELECT i.\"id\", d.ds FROM %1$s i CROSS JOIN LATERAL unnest(i.\"included in resources\") AS d(ds)"
                + " UNION SELECT sp.person, sd.ds FROM sample_person sp JOIN sample_ds sd ON sd.sample = sp.sample"
                + " UNION SELECT i.\"id\", r.ds FROM %1$s i CROSS JOIN LATERAL unnest(i.\"subpopulations.resource\") AS r(ds))")
            .formatted(individuals));
    if (question.entryType() == EntryType.INDIVIDUALS) {
      withs.add("entity(id, person) AS (SELECT \"id\", \"id\" FROM %s)".formatted(individuals));
    } else {
      withs.add("entity(id, person) AS (SELECT sample, person FROM sample_person)");
    }
    return withs;
  }

  private boolean asksPosition() {
    return question.variant().isPresent() || question.region().isPresent();
  }

  private String regionObservations(Region region) {
    parameters.put("chromosome", region.chromosome());
    parameters.put("first", region.first());
    parameters.put("last", region.last());
    parameters.put("grch38", GRCH38);
    return ("obs(person, sample) AS (SELECT DISTINCT o.\"individual\", o.\"sample\" FROM %s o"
            + " WHERE o.\"chromosome\" = ${chromosome} AND o.\"start position\" <= ${last:long}"
            + " AND CASE WHEN coalesce(o.\"reference allele\", '') <> ''"
            + " THEN o.\"start position\" + length(o.\"reference allele\") - 1"
            + " ELSE coalesce(o.\"stop position\", o.\"start position\") END >= ${first:long}"
            + " AND o.\"genomic assembly id\" ~ ${grch38}%s)")
        .formatted(quote(root(OBSERVED)), failedCondition());
  }

  private String failedCondition() {
    return failedCondition(question.includeFiltered());
  }

  private static String failedCondition(boolean includeFiltered) {
    return includeFiltered
        ? ""
        : " AND (o.\"filter\" IS NULL OR o.\"filter\" = '' OR o.\"filter\" = 'PASS')";
  }

  private String observations(Variant variant) {
    return "obs(person, sample) AS (SELECT DISTINCT o.\"individual\", o.\"sample\" FROM %s o WHERE %s%s)"
        .formatted(
            quote(root(schema, OBSERVED)), sameVariant(variant, "", parameters), failedCondition());
  }

  /**
   * The people with an observation of the variant that did not fail, as rows with the column id.
   * The names of the parameters end in {@code key}, so a query can hold several variants.
   */
  public static String carriers(
      Schema schema, Variant variant, String key, Map<String, Object> parameters) {
    return "SELECT o.\"individual\" AS id FROM %s o WHERE %s%s"
        .formatted(
            quote(root(schema, OBSERVED)),
            sameVariant(variant, key, parameters),
            failedCondition(false));
  }

  private static String sameVariant(Variant variant, String key, Map<String, Object> parameters) {
    parameters.put("chromosome" + key, variant.chromosome());
    parameters.put("position" + key, variant.position());
    parameters.put("ref" + key, variant.ref());
    parameters.put("alt" + key, variant.alt());
    parameters.put("grch38" + key, GRCH38);
    return ("o.\"chromosome\" = ${chromosome%1$s} AND o.\"start position\" = ${position%1$s:long}"
            + " AND o.\"reference allele\" = ${ref%1$s} AND o.\"alternate allele\" = ${alt%1$s}"
            + " AND o.\"genomic assembly id\" ~ ${grch38%1$s}")
        .formatted(key);
  }

  private String candidates() {
    boolean people = question.entryType() == EntryType.INDIVIDUALS;
    boolean variant = asksPosition();
    if (people && variant) {
      return "SELECT o.person AS id, sd.ds AS ds FROM obs o LEFT JOIN sample_ds sd ON sd.sample = o.sample WHERE o.sample IS NOT NULL"
          + " UNION SELECT o.person, pd.ds FROM obs o LEFT JOIN person_ds pd ON pd.person = o.person WHERE o.sample IS NULL";
    }
    if (people) {
      return "SELECT i.\"id\" AS id, pd.ds AS ds FROM %s i LEFT JOIN person_ds pd ON pd.person = i.\"id\""
          .formatted(quote(root(INDIVIDUALS)));
    }
    if (variant) {
      return "SELECT o.sample AS id, sd.ds AS ds FROM obs o LEFT JOIN sample_ds sd ON sd.sample = o.sample WHERE o.sample IS NOT NULL";
    }
    return "SELECT m.\"id\" AS id, sd.ds AS ds FROM %s m LEFT JOIN sample_ds sd ON sd.sample = m.\"id\" WHERE m.\"mg_tableclass\" IN (%s)"
        .formatted(quote(root(SAMPLES)), tableClasses());
  }

  private String personRoles() {
    return "person_role(person, ds, role) AS (SELECT i.\"id\", u.res, s.\"cohort role\" FROM %s i CROSS JOIN LATERAL unnest(i.\"subpopulations.resource\", i.\"subpopulations.name\") AS u(res, nm) JOIN %s s ON s.\"resource\" = u.res AND s.\"name\" = u.nm)"
        .formatted(quote(root(INDIVIDUALS)), quote(root(SUBPOPULATIONS)));
  }

  private String diagnosis(int index, Diagnosis diagnosis) {
    parameters.put("code" + index, diagnosis.code());
    String match;
    if (diagnosis.icd10()) {
      parameters.put("subcode" + index, diagnosis.code() + ".%");
      String subcodes = diagnosis.descendants() ? " OR %1$s LIKE ${subcode%2$d}" : "";
      match =
          ("(%1$s = ${code%2$d}"
                  + subcodes
                  + ") AND coalesce(d.\"codesystem\", '') IN ('ICD-10', '')")
              .formatted(ONTOLOGY_CODE, index);
    } else {
      match =
          "%1$s = ${code%2$d} AND coalesce(d.\"codesystem\", '') IN ('Orphanet', '')"
              .formatted(ONTOLOGY_CODE, index);
    }
    Column diagnosisColumn =
        schema.getTable(DISEASES).getMetadata().getColumn("clinical diagnosis");
    return ("diagnosis_%d(person) AS (SELECT DISTINCT p.person FROM %s pr"
            + " CROSS JOIN LATERAL unnest(pr.\"individuals\") AS p(person)"
            + " JOIN %s dh ON dh.\"part of clinical observation\" = pr.\"id\""
            + " JOIN %s.%s d ON d.\"name\" = dh.\"clinical diagnosis\" WHERE %s)")
        .formatted(
            index,
            quote(root(CLINICAL)),
            quote(root(DISEASES)),
            quote(diagnosisColumn.getRefSchemaName()),
            quote(diagnosisColumn.getRefTableName()),
            match);
  }

  private String root(String table) {
    return root(schema, table);
  }

  private static String root(Schema schema, String table) {
    return schema.getTable(table).getMetadata().getRootTable().getTableName();
  }

  private String tableClasses() {
    return schema.getTable(SAMPLES).getMetadata().getInheritanceTree().stream()
        .map(
            table -> "'" + (schema.getName() + "." + table.getTableName()).replace("'", "''") + "'")
        .collect(Collectors.joining(", "));
  }

  private static String quote(String identifier) {
    return "\"" + identifier.replace("\"", "\"\"") + "\"";
  }
}
