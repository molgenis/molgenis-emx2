package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import io.restassured.response.Response;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.datamodels.DataModels;

class BeaconCountsTest extends ApiTestBase {

  private static final String SCHEMA_NAME = BeaconCountsTest.class.getSimpleName();
  private static final String SCHEMA_PLAIN = SCHEMA_NAME + "_plain";
  private static final String SCHEMA_LOAD = SCHEMA_NAME + "_load";
  private static final String SCHEMA_ODD = SCHEMA_NAME + "_odd";
  private static final String SCHEMA_REGION = SCHEMA_NAME + "_region";
  private static final String SCHEMA_NOSTOP = SCHEMA_NAME + "_nostop";
  private static final String V_IN_NO_DATASET = variant(72000, "T", "C");

  private static final String INDIVIDUALS = "individuals";
  private static final String BIOSAMPLES = "biosamples";
  private static final String T_INDIVIDUALS = "Individuals";
  private static final String T_SAMPLES = "Samples";
  private static final String T_RESOURCES = "Resources";
  private static final String T_OBSERVED = "Variant observations";
  private static final String T_VARIANTS = "Genomic variants";
  private static final String T_SUBPOPULATIONS = "Subpopulations";
  private static final String T_CLINICAL = "Clinical observations";
  private static final String T_DISEASES = "Disease history";
  private static final String ID = "id";
  private static final String INDIVIDUAL = "individual";
  private static final String SAMPLE = "sample";
  private static final String FILTER = "filter";
  private static final String INCLUDED_IN = "included in resources";
  private static final String GRCH38 = "GRCh38";

  private static final String DS_A = "dsA";
  private static final String DS_B = "dsB";
  private static final String DS_C = "dsC";
  private static final String DS_D = "dsD";

  private static final String PASS = "PASS";
  private static final String LOW_QUAL = "LowQual";
  private static final String LOW_DP = "LowDP";

  private static final String V1 = variant(1000, "T", "C");
  private static final String V_FILTERS = variant(2000, "G", "A");
  private static final String V_SAMPLES_FAILED = variant(3000, "A", "T");
  private static final String V_ASSEMBLY = variant(4000, "C", "G");
  private static final String V_LONG_FORM = variant(5000, "T", "C");
  private static final String V_DELETION = variant(6000, "CA", "C");
  private static final String V_ROLES = variant(7000, "A", "C");
  private static final String V_ROUNDING = variant(8000, "G", "T");
  private static final String V_MITO = variant(16000, "A", "G");
  private static final String V_NO_DATASET = variant(9800, "C", "A");
  private static final String V_NOBODY = variant(9500, "G", "C");
  private static final String V_SERVER = variant(31415926, "T", "G");

  private static final String ICD_A00 = "ICD10:A00";
  private static final String ROLE_CASE = "cohort_role:case";
  private static final String ROLE_CONTROL = "cohort_role:control";
  private static final String INCLUDE_FILTERED = "includeFiltered=true";
  private static final String BOOLEAN = "requestedGranularity=boolean";

  private static final Username COUNT_USER = new Username("BeaconCountsTestCount");
  private static final Username VIEWER_USER = new Username("BeaconCountsTestViewer");
  private static final Username AGGREGATOR_USER = new Username("BeaconCountsTestAggregator");
  private static final Username RANGE_USER = new Username("BeaconCountsTestRange");
  private static final Username EXISTS_USER = new Username("BeaconCountsTestExists");
  private static final Username PARTIAL_USER = new Username("BeaconCountsTestPartial");
  private static final Username MIXED_USER = new Username("BeaconCountsTestMixed");
  private static final List<String> TABLES_THAT_ARE_READ =
      List.of(
          T_INDIVIDUALS,
          T_SAMPLES,
          T_RESOURCES,
          T_OBSERVED,
          T_SUBPOPULATIONS,
          T_CLINICAL,
          T_DISEASES);

  private static final String ROLE_NO_TABLES = "NoTables";
  private static final String ROLE_ENTITY_TABLES = "SelectIndividualsAndSamples";
  private static final Map<Username, String> SESSIONS = new HashMap<>();

  private record Answer(Map<String, Integer> perDataset, int total) {}

  @BeforeAll
  static void setupSchemas() {
    login(ADMIN_USER, ADMIN_USER.value());
    database.becomeAdmin();
    for (String name :
        List.of(SCHEMA_NAME, SCHEMA_PLAIN, SCHEMA_LOAD, SCHEMA_ODD, SCHEMA_REGION, SCHEMA_NOSTOP)) {
      database.dropSchemaIfExists(name);
    }
    DataModels.Profile.PATIENT_REGISTRY_BETA
        .getImportTask(database, SCHEMA_NAME, SCHEMA_NAME, false)
        .run();
    DataModels.Profile.PATIENT_REGISTRY_BETA
        .getImportTask(database, SCHEMA_LOAD, SCHEMA_LOAD, false)
        .run();
    DataModels.Profile.PATIENT_REGISTRY
        .getImportTask(database, SCHEMA_PLAIN, SCHEMA_PLAIN, false)
        .run();
    DataModels.Profile.PATIENT_REGISTRY_BETA
        .getImportTask(database, SCHEMA_REGION, SCHEMA_REGION, false)
        .run();
    insertRegions(database.getSchema(SCHEMA_REGION));
    DataModels.Profile.PATIENT_REGISTRY_BETA
        .getImportTask(database, SCHEMA_NOSTOP, SCHEMA_NOSTOP, false)
        .run();
    database
        .getSchema(SCHEMA_NOSTOP)
        .getTable(T_OBSERVED)
        .getMetadata()
        .dropColumn("stop position");
    Schema schema = database.getSchema(SCHEMA_NAME);
    insertDatasetsAndSubpopulations(schema);
    insertDatasetRules(schema);
    insertFailedCalls(schema);
    insertAssemblies(schema);
    insertRoles(schema);
    insertRounding(schema);
    insertNoDataset(schema);
    insertDiagnoses(schema);
    insertUsers(schema);
    insertLoadFixture(database.getSchema(SCHEMA_LOAD));
    insertPlainFixture(database.getSchema(SCHEMA_PLAIN));
    database.getSchema(SCHEMA_PLAIN).addMember(EXISTS_USER, Privileges.EXISTS.toString());
    database.getSchema(SCHEMA_REGION).addMember(AGGREGATOR_USER, Privileges.AGGREGATOR.toString());
    insertOddSchema(database.createSchema(SCHEMA_ODD));
  }

  private static void insertRegions(Schema schema) {
    for (String dataset : List.of(DS_A, DS_B, DS_D)) {
      schema
          .getTable(T_RESOURCES)
          .insert(new Row().setString(ID, dataset).setString("name", dataset));
    }
    place(schema, "RS1", 20100, "T", "C");
    place(schema, "RS2", 20110, "T", "C");
    place(schema, "RS3", 20099, "T", "C");
    place(schema, "RS4", 20111, "T", "C");
    diagnose(schema, "RS1", "A00 Cholera");
    diagnose(schema, "RS2", "A01.0 Typhoid fever");
    place(schema, "RSF", 20105, "T", "C", null, LOW_QUAL, GRCH38, "19", true);
    place(schema, "RSG", 20105, "T", "C", null, null, "GRCh37", "19", true);
    place(schema, "RSC", 20105, "T", "C", null, null, GRCH38, "20", true);
    place(schema, "RSN", 20102, "T", "C", null, null, GRCH38, "19", false);
    place(schema, "RD1", 30095, "ACGTAC", "A");
    place(schema, "RD2", 30094, "ACGTAC", "A");
    place(schema, "RD3", 30105, "ACG", "A");
    place(schema, "RI1", 40105, "A", "ACC");
    place(schema, "RI2", 40111, "A", "ACC");
    place(schema, "RI3", 40099, "A", "ACC");
    place(schema, "RT1", 50108, null, null, 50300L, null, GRCH38, "19", true);
    place(schema, "RT2", 50000, null, null, 50099L, null, GRCH38, "19", true);
    place(schema, "RT3", 50050, null, null, 50100L, null, GRCH38, "19", true);
    place(schema, "RT4", 50111, null, null, 50200L, null, GRCH38, "19", true);
    place(schema, "RT5", 50000, null, null, 50500L, null, GRCH38, "19", true);
    place(schema, "RT6", 50095, "A", "C", 50500L, null, GRCH38, "19", true);
    insertHiddenGroups(schema);
  }

  private static void insertHiddenGroups(Schema schema) {
    for (int i = 1; i <= 12; i++) {
      place(schema, "RA" + i, 70100, "T", "C");
      place(schema, "RE" + i, 71000, "T", "C");
    }
    for (int i = 1; i <= 3; i++) {
      person(schema, "RN" + i, List.of());
      observe(schema, "RN" + i, null, variant(70100, "T", "C"), null);
    }
    person(schema, "RO1", List.of());
    sample(schema, "SRO1", "RO1");
    observe(schema, "RO1", "SRO1", variant(72000, "T", "C"), null);
  }

  private static void place(Schema schema, String id, long start, String ref, String alt) {
    place(schema, id, start, ref, alt, null, null, GRCH38, "19", true);
  }

  private static void place(
      Schema schema,
      String id,
      long start,
      String ref,
      String alt,
      Long stop,
      String filter,
      String assembly,
      String chromosome,
      boolean withSample) {
    person(schema, id, List.of(withSample ? DS_A : DS_D));
    String sample = null;
    if (withSample) {
      sample = "S" + id;
      sample(schema, sample, id, DS_B);
    }
    insertObservation(schema, id, sample, assembly, chromosome, start, ref, alt, stop, filter);
  }

  private static void insertOddSchema(Schema schema) {
    for (String table : List.of(T_INDIVIDUALS, T_SAMPLES, T_RESOURCES, T_OBSERVED)) {
      schema.create(table(table, column(ID).setPkey()));
    }
  }

  private static void insertNoDataset(Schema schema) {
    for (int i = 1; i <= 3; i++) {
      person(schema, "ND" + i, List.of());
      observe(schema, "ND" + i, null, V_NO_DATASET, PASS);
    }
  }

  private static void insertDatasetsAndSubpopulations(Schema schema) {
    for (String dataset : List.of(DS_A, DS_B, DS_C, DS_D, "dsEmpty")) {
      schema
          .getTable(T_RESOURCES)
          .insert(new Row().setString(ID, dataset).setString("name", dataset));
    }
    subpopulation(schema, DS_A, "SPcase", "case");
    subpopulation(schema, DS_A, "SPcontrol", "control");
    subpopulation(schema, DS_B, "SPcase", "case");
    subpopulation(schema, DS_B, "SPnone", null);
  }

  private static void insertDatasetRules(Schema schema) {
    person(schema, "P1", List.of(DS_A));
    sample(schema, "S1a", "P1", DS_A);
    sample(schema, "S1b", "P1", DS_B);
    observe(schema, "P1", "S1b", V1, PASS);
    person(schema, "P2", List.of(DS_A));
    sample(schema, "S2", "P2", DS_A, DS_B);
    observe(schema, "P2", "S2", V1, PASS);
    person(schema, "P3", List.of());
    sample(schema, "S3", "P3");
    observe(schema, "P3", "S3", V1, PASS);
    person(schema, "P4", List.of(DS_A));
    sample(schema, "S4", "P4", DS_A, DS_C);
    observe(schema, "P4", "S4", V1, PASS);
    person(schema, "P5", List.of());
    sample(schema, "S5", "P5", DS_A);
    observe(schema, "P5", "S5", V1, PASS);
    diagnose(schema, "P2", "G30.1 Alzheimer disease with late onset");
    person(schema, "P6", List.of(DS_A));
    sample(schema, "S6", "P6", DS_A);
    observe(schema, "P6", "S6", V_SERVER, PASS);
  }

  private static void insertFailedCalls(Schema schema) {
    String[] filters = {PASS, null, LOW_QUAL, "LowQual;LowDepth"};
    for (int i = 0; i < filters.length; i++) {
      String id = "F" + (i + 1);
      person(schema, id, List.of());
      sample(schema, "S" + id, id, DS_A);
      observe(schema, id, "S" + id, V_FILTERS, filters[i]);
    }
    person(schema, "T1", List.of());
    sample(schema, "T1a", "T1", DS_A);
    sample(schema, "T1b", "T1", DS_A);
    observe(schema, "T1", "T1a", V_SAMPLES_FAILED, PASS);
    observe(schema, "T1", "T1b", V_SAMPLES_FAILED, LOW_DP);
    person(schema, "T2", List.of());
    sample(schema, "T2a", "T2", DS_A);
    observe(schema, "T2", "T2a", V_SAMPLES_FAILED, LOW_DP);
  }

  private static void insertAssemblies(Schema schema) {
    String[] assemblies = {"GRCh38.p13", GRCH38, "GRCh37", "hs38d1"};
    for (int i = 0; i < assemblies.length; i++) {
      String id = "A" + (i + 1);
      person(schema, id, List.of(DS_A));
      observeOn(schema, id, null, V_ASSEMBLY, PASS, assemblies[i]);
    }
    person(schema, "A5", List.of(DS_A));
    insertObservation(schema, "A5", null, GRCH38, "19", 4000L, null, null, 4010L, null);
    person(schema, "L1", List.of(DS_A));
    observe(schema, "L1", null, V_LONG_FORM, PASS);
    person(schema, "L2", List.of(DS_A));
    observe(schema, "L2", null, V_DELETION, PASS);
    person(schema, "M1", List.of(DS_A));
    observeOn(schema, "M1", null, V_MITO, PASS, GRCH38, "MT");
  }

  private static void insertRoles(Schema schema) {
    person(schema, "Q1", List.of(), "SPcase", DS_A);
    sample(schema, "SQ1", "Q1", DS_B);
    person(schema, "Q2", List.of(DS_B), "SPcase", DS_B);
    sample(schema, "SQ2", "Q2", DS_B);
    person(schema, "Q3", List.of(), "SPcontrol", DS_A, "SPcase", DS_B);
    sample(schema, "SQ3", "Q3", DS_A, DS_B);
    person(schema, "Q4", List.of(), "SPnone", DS_B);
    person(schema, "Q5", List.of(DS_A));
    person(schema, "Q6", List.of(), "SPcase", DS_A);
    person(schema, "Q7", List.of(), "SPcase", DS_A);
    sample(schema, "SQ7", "Q7");
    observe(schema, "Q1", "SQ1", V_ROLES, PASS);
    observe(schema, "Q2", "SQ2", V_ROLES, PASS);
    observe(schema, "Q3", "SQ3", V_ROLES, PASS);
    sample(schema, "SQ6", "Q6", DS_A);
    observe(schema, "Q6", "SQ6", V_ROLES, PASS);
    observe(schema, "Q7", "SQ7", V_ROLES, PASS);
  }

  private static void insertRounding(Schema schema) {
    for (int i = 1; i <= 12; i++) {
      person(schema, "BP" + i, List.of());
      sample(schema, "SBP" + i, "BP" + i, DS_B);
      observe(schema, "BP" + i, "SBP" + i, V_ROUNDING, PASS);
    }
    for (int i = 1; i <= 3; i++) {
      person(schema, "BA" + i, List.of());
      sample(schema, "SBA" + i, "BA" + i, DS_A);
      observe(schema, "BA" + i, "SBA" + i, V_ROUNDING, PASS);
    }
  }

  private static void insertDiagnoses(Schema schema) {
    diagnoseNew(schema, "E1", "A00 Cholera");
    diagnoseNew(schema, "E2", "A00.0 Cholera due to Vibrio cholerae 01, biovar cholerae");
    diagnoseNew(
        schema, "E3", "A00.1 Cholera due to Vibrio cholerae 01, biovar eltor", "Barth syndrome");
    diagnoseNew(schema, "E4", "A00-A09 Intestinal infectious diseases");
    diagnoseNew(schema, "E5", "A01.0 Typhoid fever");
    diagnoseNew(schema, "E6", "G30-G32 Other degenerative diseases of the nervous system");
    diagnoseNew(schema, "E7", "Aplasia cutis congenita");
    diagnoseNew(schema, "E8", "Barth syndrome");
  }

  private static void diagnoseNew(Schema schema, String id, String... diagnoses) {
    person(schema, id, List.of(DS_D));
    diagnose(schema, id, diagnoses);
  }

  private static void insertUsers(Schema schema) {
    Map<Username, Privileges> members =
        Map.of(
            COUNT_USER, Privileges.COUNT,
            VIEWER_USER, Privileges.VIEWER,
            AGGREGATOR_USER, Privileges.AGGREGATOR,
            RANGE_USER, Privileges.RANGE,
            EXISTS_USER, Privileges.EXISTS);
    members.forEach(
        (user, privilege) -> {
          database.setUserPassword(user, user.value());
          schema.addMember(user, privilege.toString());
        });
    database.setUserPassword(PARTIAL_USER, PARTIAL_USER.value());
    database.setUserPassword(MIXED_USER, MIXED_USER.value());
    schema.createRole(ROLE_ENTITY_TABLES);
    for (String table : List.of(T_INDIVIDUALS, T_SAMPLES)) {
      schema.grant(ROLE_ENTITY_TABLES, new TablePermission(root(schema, table)).select(true));
    }
    schema.createRole(ROLE_NO_TABLES);
    for (String table : TABLES_THAT_ARE_READ) {
      schema.createRole(roleWithout(table));
      for (String other : TABLES_THAT_ARE_READ) {
        if (!other.equals(table)) {
          schema.grant(roleWithout(table), new TablePermission(root(schema, other)).select(true));
        }
      }
      schema.createRole(roleRowLevel(table));
      for (String other : TABLES_THAT_ARE_READ) {
        schema.grant(
            roleRowLevel(table),
            new TablePermission(root(schema, other)).select(true).rowLevel(other.equals(table)));
      }
    }
  }

  private static String root(Schema schema, String table) {
    return schema.getTable(table).getMetadata().getRootTable().getTableName();
  }

  private static String roleWithout(String table) {
    return "Without" + table.replace(" ", "");
  }

  private static String roleRowLevel(String table) {
    return "RowLevel" + table.replace(" ", "");
  }

  private static void insertLoadFixture(Schema schema) {
    schema.getTable(T_RESOURCES).insert(new Row().setString(ID, DS_A).setString("name", DS_A));
    for (String id : List.of("PV", "PC")) {
      schema.getTable(T_INDIVIDUALS).insert(new Row().setString(ID, id));
      schema
          .getTable(T_SAMPLES)
          .insert(
              new Row()
                  .setString(ID, "S" + id)
                  .setString("individuals", id)
                  .setString(INCLUDED_IN, DS_A));
    }
    schema.getTable("Experiments").insert(new Row().setString(ID, "EV").setString(SAMPLE, "SPV"));
  }

  private static void insertPlainFixture(Schema schema) {
    schema.getTable(T_INDIVIDUALS).insert(new Row().setString(ID, "PlainP"));
  }

  private static void subpopulation(Schema schema, String dataset, String name, String role) {
    Row row = new Row().setString("resource", dataset).setString("name", name);
    if (role != null) {
      row.setString("cohort role", role);
    }
    schema.getTable(T_SUBPOPULATIONS).insert(row);
  }

  private static void person(Schema schema, String id, List<String> datasets, String... subs) {
    Row row = new Row().setString(ID, id);
    if (!datasets.isEmpty()) {
      row.setStringArray(INCLUDED_IN, datasets.toArray(new String[0]));
    }
    if (subs.length > 0) {
      String[] resources = new String[subs.length / 2];
      String[] names = new String[subs.length / 2];
      for (int i = 0; i < resources.length; i++) {
        names[i] = subs[2 * i];
        resources[i] = subs[2 * i + 1];
      }
      row.setStringArray("subpopulations.resource", resources);
      row.setStringArray("subpopulations.name", names);
    }
    schema.getTable(T_INDIVIDUALS).insert(row);
  }

  private static void sample(Schema schema, String id, String person, String... datasets) {
    Row row = new Row().setString(ID, id).setString("individuals", person);
    if (datasets.length > 0) {
      row.setStringArray(INCLUDED_IN, datasets);
    }
    schema.getTable(T_SAMPLES).insert(row);
  }

  private static void diagnose(Schema schema, String person, String... diagnoses) {
    String observation = "CO_" + person;
    schema
        .getTable(T_CLINICAL)
        .insert(new Row().setString(ID, observation).setString("individuals", person));
    for (String diagnosis : diagnoses) {
      schema
          .getTable(T_DISEASES)
          .insert(
              new Row()
                  .setString("part of clinical observation", observation)
                  .setString("clinical diagnosis", diagnosis));
    }
  }

  private static String variant(long position, String ref, String alt) {
    return position + ":" + ref + ":" + alt;
  }

  private static void observe(
      Schema schema, String person, String sample, String variant, String filter) {
    observeOn(schema, person, sample, variant, filter, GRCH38);
  }

  private static void observeOn(
      Schema schema, String person, String sample, String variant, String filter, String assembly) {
    observeOn(schema, person, sample, variant, filter, assembly, "19");
  }

  private static void observeOn(
      Schema schema,
      String person,
      String sample,
      String variant,
      String filter,
      String assembly,
      String chromosome) {
    String[] parts = variant.split(":");
    insertObservation(
        schema,
        person,
        sample,
        assembly,
        chromosome,
        Long.parseLong(parts[0]),
        parts[1],
        parts[2],
        null,
        filter);
  }

  private static void insertObservation(
      Schema schema,
      String person,
      String sample,
      String assembly,
      String chromosome,
      long start,
      String ref,
      String alt,
      Long stop,
      String filter) {
    String variantId =
        String.join(
            ":",
            assembly,
            chromosome,
            String.valueOf(start),
            ref == null ? "" : ref,
            alt == null ? "" : alt,
            stop == null ? "" : String.valueOf(stop));
    Row variantRow =
        new Row()
            .setString(ID, variantId)
            .setString("genomic assembly id", assembly)
            .setString("chromosome", chromosome)
            .setLong("start position", start);
    Row row =
        new Row()
            .setString("variant", variantId)
            .setString(INDIVIDUAL, person)
            .setString(SAMPLE, sample == null ? ownSample(schema, person) : sample)
            .setString("genomic assembly id", assembly)
            .setString("chromosome", chromosome)
            .setLong("start position", start);
    if (ref != null) {
      variantRow.setString("reference allele", ref).setString("alternate allele", alt);
      row.setString("reference allele", ref).setString("alternate allele", alt);
    }
    if (stop != null) {
      variantRow.setLong("stop position", stop);
      row.setLong("stop position", stop);
    }
    if (filter != null) {
      row.setString(FILTER, filter);
    }
    schema.getTable(T_VARIANTS).save(variantRow);
    schema.getTable(T_OBSERVED).insert(row);
  }

  private static String ownSample(Schema schema, String person) {
    String id = "SO_" + person;
    if (schema.getTable(T_SAMPLES).where(f(ID, EQUALS, id)).retrieveRows().isEmpty()) {
      String[] datasets =
          schema
              .getTable(T_INDIVIDUALS)
              .where(f(ID, EQUALS, person))
              .retrieveRows()
              .get(0)
              .getStringArray(INCLUDED_IN);
      sample(schema, id, person, datasets == null ? new String[0] : datasets);
    }
    return id;
  }

  private static String ask(String variant) {
    String[] parts = variant.split(":");
    return "referenceName=19&start="
        + (Long.parseLong(parts[0]) - 1)
        + "&referenceBases="
        + parts[1]
        + "&alternateBases="
        + parts[2];
  }

  @Test
  void observationWithSampleCountsInTheDatasetsOfTheSampleAndNotOfThePerson() {
    assertCounts(INDIVIDUALS, ask(V1), Map.of(DS_A, 3, DS_B, 2, DS_C, 1), 5);
  }

  @Test
  void observationCountsInTheBiosamplesOfItsSample() {
    assertCounts(BIOSAMPLES, ask(V1), Map.of(DS_A, 3, DS_B, 2, DS_C, 1), 5);
  }

  @Test
  void biosamplesWithoutVariantOrFiltersCountTheSamplesPerDataset() {
    assertCounts(BIOSAMPLES, "", Map.of(DS_A, 25, DS_B, 17, DS_C, 1), 45);
  }

  @Test
  void onlyGrch38AndItsPatchReleasesCountAndRowsWithoutAllelesDoNotMatch() {
    assertCounts(INDIVIDUALS, ask(V_ASSEMBLY), Map.of(DS_A, 2), 2);
  }

  @Test
  void startIsTheVcfPositionMinusOneAndChrPrefixAndLongerFormsAreTheSameVariant() {
    String base = ask(V_LONG_FORM);
    Map<String, Integer> found = Map.of(DS_A, 1);
    assertCounts(INDIVIDUALS, base, found, 1);
    assertCounts(INDIVIDUALS, base.replace("referenceName=19", "referenceName=chr19"), found, 1);
    assertCounts(
        INDIVIDUALS,
        base.replace("referenceBases=T&alternateBases=C", "referenceBases=TAG&alternateBases=CAG"),
        found,
        1);
    assertCounts(INDIVIDUALS, base.replace("start=4999", "start=5000"), Map.of(), 0);
    assertCounts(
        INDIVIDUALS, "referenceName=19&start=5999&referenceBases=CAT&alternateBases=CT", found, 1);
  }

  @Test
  void refSeqIdsFindTheChromosomeWithOrWithoutThePrefix() {
    for (String name :
        List.of("19", "chr19", "NC_000019.10", "refseq:NC_000019.10", "REFSEQ:nc_000019.10")) {
      assertCounts(
          INDIVIDUALS,
          ask(V_LONG_FORM).replace("referenceName=19", "referenceName=" + name),
          Map.of(DS_A, 1),
          1);
    }
    for (String name :
        List.of(
            "MT", "chrM", "M", "chrMT", "mt", "NC_012920.1", "refseq:NC_012920.1", "nc_012920.1")) {
      assertCounts(
          INDIVIDUALS,
          ask(V_MITO).replace("referenceName=19", "referenceName=" + name),
          Map.of(DS_A, 1),
          1);
    }
  }

  @Test
  void refSeqIdOfAnotherVersionAndAnotherBuildAreErrorsThatSayWhy() {
    for (String name :
        List.of("NC_000019.9", "refseq:NC_000019.9", "NC_000023.10", "NC_012920.2")) {
      Response response =
          get(
              ADMIN_USER,
              SCHEMA_NAME,
              INDIVIDUALS
                  + "?"
                  + ask(V_LONG_FORM).replace("referenceName=19", "referenceName=" + name));

      assertEquals(400, response.getStatusCode(), name);
      assertTrue(response.asString().contains("another build"), name + response.asString());
      assertTrue(response.asString().contains(name), name + response.asString());
    }
  }

  @Test
  void assemblyIdAcceptsPatchesAndAccessionsOfGrch38AndNoOthers() {
    for (String assembly :
        List.of(
            "GRCh38",
            "hg38",
            "GRCh38.p1",
            "grch38.p14",
            "GCF_000001405.26",
            "GCF_000001405.40",
            "GCA_000001405.15")) {
      assertCounts(INDIVIDUALS, ask(V_LONG_FORM) + "&assemblyId=" + assembly, Map.of(DS_A, 1), 1);
    }
    for (String assembly :
        List.of("GRCh37.p13", "GCF_000001405.25", "GCA_000001405.14", "GRCh38.x")) {
      Response response =
          get(
              ADMIN_USER,
              SCHEMA_NAME,
              INDIVIDUALS + "?" + ask(V_LONG_FORM) + "&assemblyId=" + assembly);

      assertEquals(400, response.getStatusCode(), assembly);
      assertTrue(response.asString().contains(assembly), assembly);
    }
  }

  @Test
  void failedCallsCountOnlyWithIncludeFilteredAndEmptyIsNotFailed() {
    assertCounts(INDIVIDUALS, ask(V_FILTERS), Map.of(DS_A, 2), 2);
    assertCounts(INDIVIDUALS, ask(V_FILTERS) + "&" + INCLUDE_FILTERED, Map.of(DS_A, 4), 4);
  }

  @Test
  void callThatFailedForOneSampleOfAPersonDoesNotRemoveTheOtherSample() {
    assertCounts(INDIVIDUALS, ask(V_SAMPLES_FAILED), Map.of(DS_A, 1), 1);
    assertCounts(BIOSAMPLES, ask(V_SAMPLES_FAILED), Map.of(DS_A, 1), 1);
    assertCounts(INDIVIDUALS, ask(V_SAMPLES_FAILED) + "&" + INCLUDE_FILTERED, Map.of(DS_A, 2), 2);
    assertCounts(BIOSAMPLES, ask(V_SAMPLES_FAILED) + "&" + INCLUDE_FILTERED, Map.of(DS_A, 3), 3);
  }

  @Test
  void diagnosisFindsTheCodeAndItsSubcodesAndNoBlocksOrSiblings() {
    Map<String, Integer> a00 = Map.of(DS_D, 3);
    assertCounts(INDIVIDUALS, "filters=ICD10:A00", a00, 3);
    assertCounts(INDIVIDUALS, "filters=ICD-10:A00", a00, 3);
    assertCounts(INDIVIDUALS, "filters=ICD10:A00.1", Map.of(DS_D, 1), 1);
    assertCounts(INDIVIDUALS, "filters=ICD10:A00.0", Map.of(DS_D, 1), 1);
    assertCounts(INDIVIDUALS, "filters=ICD10:G30", Map.of(DS_A, 1, DS_B, 1), 1);
  }

  @Test
  void includeDescendantTermsFalseCountsOnlyTheExactIcdCode() {
    String exact = "{\"query\": {\"filters\": [{\"id\": \"ICD10:%s\"%s}]}}";
    assertAnswer(
        postAnswer(
            ADMIN_USER, INDIVIDUALS, exact.formatted("G30", ", \"includeDescendantTerms\": false")),
        Map.of(),
        0);
    assertAnswer(
        postAnswer(
            ADMIN_USER, INDIVIDUALS, exact.formatted("G30", ", \"includeDescendantTerms\": true")),
        Map.of(DS_A, 1, DS_B, 1),
        1);
    assertAnswer(
        postAnswer(ADMIN_USER, INDIVIDUALS, exact.formatted("G30", "")),
        Map.of(DS_A, 1, DS_B, 1),
        1);
    assertAnswer(
        postAnswer(
            ADMIN_USER,
            INDIVIDUALS,
            exact.formatted("G30.1", ", \"includeDescendantTerms\": false")),
        Map.of(DS_A, 1, DS_B, 1),
        1);
  }

  @Test
  void orphaCodeMatchesExactlyThatCode() {
    assertCounts(INDIVIDUALS, "filters=ORPHA:111", Map.of(DS_D, 2), 2);
    assertCounts(INDIVIDUALS, "filters=ORPHA:1114", Map.of(DS_D, 1), 1);
    assertCounts(INDIVIDUALS, "filters=ORPHA:11", Map.of(), 0);
  }

  @Test
  void severalFiltersMustAllMatch() {
    assertCounts(INDIVIDUALS, "filters=" + ICD_A00 + ",ORPHA:111", Map.of(DS_D, 1), 1);
    assertCounts(INDIVIDUALS, "filters=" + ICD_A00 + ",ORPHA:1114", Map.of(), 0);
  }

  @Test
  void diagnosisOfThePersonCountsTheSamplesOfThatPerson() {
    assertCounts(BIOSAMPLES, "filters=ICD10:G30", Map.of(DS_A, 1, DS_B, 1), 1);
    assertCounts(INDIVIDUALS, ask(V1) + "&filters=ICD10:G30", Map.of(DS_A, 1, DS_B, 1), 1);
    assertCounts(BIOSAMPLES, ask(V1) + "&filters=ICD10:G30", Map.of(DS_A, 1, DS_B, 1), 1);
  }

  @Test
  void cohortRoleCountsPeopleInTheDatasetOfTheirSubpopulationAndNotTheirSamples() {
    assertCounts(INDIVIDUALS, "filters=" + ROLE_CASE, Map.of(DS_A, 3, DS_B, 2), 5);
    assertCounts(INDIVIDUALS, "filters=" + ROLE_CONTROL, Map.of(DS_A, 1), 1);
    assertCounts(BIOSAMPLES, "filters=" + ROLE_CASE, Map.of(DS_A, 1, DS_B, 2), 3);
    assertCounts(BIOSAMPLES, "filters=" + ROLE_CONTROL, Map.of(DS_A, 1), 1);
  }

  @Test
  void cohortRoleWithVariantKeepsToTheDatasetsOfTheObservation() {
    assertCounts(INDIVIDUALS, ask(V_ROLES) + "&filters=" + ROLE_CASE, Map.of(DS_A, 1, DS_B, 2), 3);
    assertCounts(INDIVIDUALS, ask(V_ROLES) + "&filters=" + ROLE_CONTROL, Map.of(DS_A, 1), 1);
    assertCounts(BIOSAMPLES, ask(V_ROLES) + "&filters=" + ROLE_CASE, Map.of(DS_A, 1, DS_B, 2), 3);
  }

  @Test
  void personInNoDatasetCountsInTheTotalOnlyWhenTheQuestionHasNoCohortRole() {
    assertCounts(INDIVIDUALS, ask(V_ROLES), Map.of(DS_A, 2, DS_B, 3), 5);
    assertCounts(INDIVIDUALS, ask(V_ROLES) + "&filters=" + ROLE_CASE, Map.of(DS_A, 1, DS_B, 2), 3);
    assertCounts(INDIVIDUALS, ask(V1) + "&filters=ICD10:G30,cohort_role:case", Map.of(), 0);
  }

  @Test
  void postBodyAnswersAsTheGetDoes() {
    String variantOnly =
        """
        {"query": {"requestParameters": {"referenceName": "19", "start": "999",
          "referenceBases": "T", "alternateBases": "C"}}}""";
    String withFilters =
        """
        {"query": {"requestParameters": {"referenceName": "19", "start": "999",
          "referenceBases": "T", "alternateBases": "C"},
          "filters": [{"id": "ICD10:G30"}, {"id": "cohort_role:case"}]}}""";
    String filtersOnly =
        """
        {"query": {"filters": [{"id": "ICD10:A00"}]}}""";

    assertAnswer(
        postAnswer(ADMIN_USER, INDIVIDUALS, variantOnly), Map.of(DS_A, 3, DS_B, 2, DS_C, 1), 5);
    assertAnswer(postAnswer(ADMIN_USER, INDIVIDUALS, withFilters), Map.of(), 0);
    assertAnswer(postAnswer(ADMIN_USER, BIOSAMPLES, filtersOnly), Map.of(), 0);
    assertAnswer(postAnswer(ADMIN_USER, INDIVIDUALS, filtersOnly), Map.of(DS_D, 3), 3);
  }

  @Test
  void aVariantWithOtherFiltersInAPostBodyIsAnErrorThatNamesThem() {
    String body =
        """
        {"query": {"requestParameters": {"referenceName": "19", "start": "999",
          "referenceBases": "T", "alternateBases": "C"},
          "filters": [{"id": "NCIT:C16576"}]}}""";

    Response response = post(ADMIN_USER, SCHEMA_NAME, INDIVIDUALS, body);

    assertEquals(400, response.getStatusCode());
    assertTrue(response.asString().contains("NCIT:C16576"), response.asString());
  }

  @Test
  void otherFiltersInAPostBodyWithoutAVariantGiveTheAnswerOfToday() {
    String body =
        """
        {"query": {"filters": [{"id": "NCIT:C16576"}], "requestedGranularity": "count"}}""";

    Response response = post(ADMIN_USER, SCHEMA_NAME, INDIVIDUALS, body);

    assertEquals(200, response.getStatusCode(), response.asString());
    assertEquals(0, response.jsonPath().getInt("responseSummary.numTotalResults"));
  }

  @Test
  void aQuestionThatTheCodeCannotAnswerIsAnErrorThatNamesWhatIsWrong() {
    String variant = ask(V1);
    List<List<String>> wrongQuestions =
        List.of(
            List.of(variant + "&end=1005", "end"),
            List.of(variant + "&geneId=BRCA1", "geneId"),
            List.of(variant + "&whatever=1", "whatever"),
            List.of("filters=ICD10:A00&whatever=1", "whatever"),
            List.of("filters=HP:0001250", "HP:0001250"),
            List.of("filters=ICD10:A00,xyz", "xyz"),
            List.of("filters=ICD10:g30", "ICD10:g30"),
            List.of("filters=ICD10:G3", "ICD10:G3"),
            List.of("filters=ICD10:1114", "ICD10:1114"),
            List.of("filters=ORPHA:G30", "ORPHA:G30"),
            List.of("filters=cohort_role:cases", "cohort_role:cases"),
            List.of("referenceName=19&start=999&alternateBases=C", "referenceBases"),
            List.of(variant + "&assemblyId=GRCh37", "GRCh37"),
            List.of(variant.replace("start=999", "start=abc"), "abc"),
            List.of(variant.replace("referenceBases=T", "referenceBases=T1"), "T1"),
            List.of(variant + "&includeFiltered=1", "includeFiltered"),
            List.of(variant + "&includeFiltered=yes", "yes"),
            List.of(
                variant.replace("referenceName=19", "referenceName=chromosome19"), "chromosome19"),
            List.of(variant.replace("referenceName=19", "referenceName=CM000681.2"), "CM000681.2"),
            List.of(variant.replace("referenceName=19", "referenceName=23"), "23"));
    for (List<String> wrong : wrongQuestions) {
      for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
        Response response = get(ADMIN_USER, SCHEMA_NAME, entry + "?" + wrong.get(0));
        assertEquals(400, response.getStatusCode(), entry + " " + wrong.get(0));
        assertTrue(
            response.asString().contains(wrong.get(1)),
            wrong.get(1) + " is not named in " + response.asString());
      }
    }
  }

  @Test
  void
      unknownParametersAreAnErrorForBiosamplesWithoutVariantAndTheErrorListsOnlyWhatAUserCanSend() {
    Response alone = get(ADMIN_USER, SCHEMA_NAME, BIOSAMPLES + "?whatever=1");
    Response besideVariant =
        get(ADMIN_USER, SCHEMA_NAME, INDIVIDUALS + "?" + ask(V1) + "&whatever=1");

    assertEquals(400, alone.getStatusCode(), alone.asString());
    assertTrue(alone.asString().contains("whatever"), alone.asString());
    assertEquals(400, besideVariant.getStatusCode());
    for (String internal : List.of("entry_type", "schema", "entry_type_id")) {
      assertFalse(besideVariant.asString().contains(internal), besideVariant.asString());
    }
  }

  @Test
  void standardParametersAreAcceptedBesideAVariantAndChangeNoCount() {
    String standard =
        "&includeResultsetResponses=HIT&requestedSchema=x&testMode=false&skip=0&limit=10&includeFiltered=FALSE";
    for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
      assertEquals(
          answer(ADMIN_USER, entry, ask(V1)), answer(ADMIN_USER, entry, ask(V1) + standard), entry);
    }
    assertCounts(INDIVIDUALS, ask(V_FILTERS) + "&includeFiltered=TRUE", Map.of(DS_A, 4), 4);
  }

  @Test
  void postBodyInTheBeaconFormAcceptsArraysInRequestParameters() {
    String body =
        """
        {"query": {"requestParameters": {"referenceName": ["19"], "start": [999],
        "referenceBases": ["T"], "alternateBases": "C"}, "requestedGranularity": "count"}}""";

    Response response = postAnswer(ADMIN_USER, INDIVIDUALS, body);

    assertAnswer(response, Map.of(DS_A, 3, DS_B, 2, DS_C, 1), 5);
  }

  @Test
  void peopleInNoDatasetAreInTheTotalAndMakeExistsTrueOnBothRoutes() {
    String path = INDIVIDUALS + "?" + ask(V_NO_DATASET);

    Response registry = get(ADMIN_USER, SCHEMA_NAME, path);
    Response server = given().sessionId(sessionOf(ADMIN_USER)).when().get("/api/beacon/" + path);

    for (Response response : List.of(registry, server)) {
      assertEquals(200, response.getStatusCode(), response.asString());
      assertEquals(3, response.jsonPath().getInt("responseSummary.numTotalResults"));
      assertTrue(response.jsonPath().getBoolean("responseSummary.exists"), response.asString());
    }
  }

  @Test
  void callerGetsTheRoundingOfTheWeakestLevelOnAnyTableTheQuestionReads() {
    Map<Privileges, Username> pure =
        Map.of(Privileges.RANGE, RANGE_USER, Privileges.AGGREGATOR, AGGREGATOR_USER);
    List<String> queries =
        List.of(
            ask(V_ROUNDING),
            "filters=" + ICD_A00,
            "filters=" + ROLE_CASE,
            ask(V1) + "&filters=ICD10:G30");
    for (Privileges level : pure.keySet()) {
      for (String custom : List.of(roleWithout(T_RESOURCES), ROLE_ENTITY_TABLES)) {
        memberOf(MIXED_USER, level.toString());
        memberOf(MIXED_USER, custom);
        for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
          for (String query : queries) {
            assertEquals(
                answer(pure.get(level), entry, query),
                answer(MIXED_USER, entry, query),
                level + " " + custom + " " + entry + " " + query);
          }
        }
      }
    }
  }

  @Test
  void schemaThatOnlyLooksLikeTheBetaIsSkippedOnTheWholeServerAndNamesWhatIsMissing() {
    Response server =
        given()
            .sessionId(sessionOf(ADMIN_USER))
            .when()
            .get("/api/beacon/individuals?" + ask(V_SERVER));
    Response serverBiosamples =
        given().sessionId(sessionOf(ADMIN_USER)).when().get("/api/beacon/biosamples");
    Response alone = get(ADMIN_USER, SCHEMA_ODD, INDIVIDUALS + "?" + ask(V1));

    assertAnswer(server, Map.of(DS_A, 1), 1);
    assertEquals(200, serverBiosamples.getStatusCode(), serverBiosamples.asString());
    assertEquals(400, alone.getStatusCode());
    assertTrue(alone.asString().contains("included in resources"), alone.asString());
  }

  @Test
  void biosamplesOfOnePersonIsAnError() {
    Response response = get(ADMIN_USER, SCHEMA_NAME, "individuals/P1/biosamples");

    assertEquals(400, response.getStatusCode(), response.asString());
  }

  @Test
  void answerHoldsCountsAndNoRecords() {
    Response response = get(ADMIN_USER, SCHEMA_NAME, INDIVIDUALS + "?" + ask(V1));

    assertEquals(200, response.getStatusCode());
    assertNull(response.jsonPath().get("response.resultSets[0].results"));
    assertEquals(3, response.jsonPath().getInt("response.resultSets[0].resultsCount"));
  }

  @Test
  void observationFromAVcfFileAndFromACsvUploadCountTheSame() {
    login(ADMIN_USER, ADMIN_USER.value());
    String vcf =
        """
        ##fileformat=VCFv4.2
        ##reference=file:///ref/GRCh38.fa
        ##FORMAT=<ID=GT,Number=1,Type=String,Description="Genotype">
        #CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\tFORMAT\tSPV
        19\t9000\t.\tT\tC\t50\tPASS\t.\tGT\t0/1
        """;
    String csv =
        """
        variant,individual,sample,genomic assembly id,chromosome,start position,reference allele,alternate allele,filter
        GRCh38:19:9000:T:C,PC,SPC,GRCh38,19,9000,T,C,PASS
        """;
    Response vcfResponse =
        given().sessionId(sessionId).body(vcf).when().post("/" + SCHEMA_LOAD + "/api/vcf");
    Response csvResponse =
        given()
            .sessionId(sessionId)
            .body(csv)
            .when()
            .post("/" + SCHEMA_LOAD + "/api/csv/" + T_OBSERVED);
    assertEquals(200, vcfResponse.getStatusCode(), vcfResponse.asString());
    assertEquals(200, csvResponse.getStatusCode(), csvResponse.asString());

    List<Row> rows = database.getSchema(SCHEMA_LOAD).getTable(T_OBSERVED).retrieveRows();
    assertEquals(2, rows.size());
    assertEquals(columnsOf(rows.get(0)), columnsOf(rows.get(1)));
    Response individuals = get(ADMIN_USER, SCHEMA_LOAD, INDIVIDUALS + "?" + ask("9000:T:C"));
    Response biosamples = get(ADMIN_USER, SCHEMA_LOAD, BIOSAMPLES + "?" + ask("9000:T:C"));
    assertAnswer(individuals, Map.of(DS_A, 2), 2);
    assertAnswer(biosamples, Map.of(DS_A, 2), 2);
  }

  @Test
  void csvWithTwoObservationsOfOneSampleLoadsBothRows() {
    login(ADMIN_USER, ADMIN_USER.value());
    String variants =
        """
        id
        GRCh38:19:9100:T:C
        GRCh38:19:9200:A:G
        """;
    String csv =
        """
        variant,individual,sample,genomic assembly id,chromosome,start position,reference allele,alternate allele
        GRCh38:19:9100:T:C,P1,S1a,GRCh38,19,9100,T,C
        GRCh38:19:9200:A:G,P1,S1a,GRCh38,19,9200,A,G
        """;
    int before = database.getSchema(SCHEMA_NAME).getTable(T_OBSERVED).retrieveRows().size();

    Response variantsResponse =
        given()
            .sessionId(sessionId)
            .body(variants)
            .when()
            .post("/" + SCHEMA_NAME + "/api/csv/" + T_VARIANTS);
    Response response =
        given()
            .sessionId(sessionId)
            .body(csv)
            .when()
            .post("/" + SCHEMA_NAME + "/api/csv/" + T_OBSERVED);

    assertEquals(200, variantsResponse.getStatusCode(), variantsResponse.asString());
    assertEquals(200, response.getStatusCode(), response.asString());
    assertEquals(
        before + 2, database.getSchema(SCHEMA_NAME).getTable(T_OBSERVED).retrieveRows().size());
  }

  private static List<String> columnsOf(Row row) {
    return Arrays.asList(
        row.getString("genomic assembly id"),
        row.getString("chromosome"),
        String.valueOf(row.getLong("start position")),
        row.getString("reference allele"),
        row.getString("alternate allele"),
        row.getString(FILTER));
  }

  @Test
  void registryOutsideTheBetaGivesAnErrorThatSaysWhyForVariantFiltersAndBiosamples() {
    for (String path :
        List.of(
            INDIVIDUALS + "?" + ask(V1),
            INDIVIDUALS + "?filters=ICD10:A00",
            BIOSAMPLES,
            BIOSAMPLES + "?" + ask(V1))) {
      Response response = get(ADMIN_USER, SCHEMA_PLAIN, path);
      assertEquals(400, response.getStatusCode(), path);
      assertTrue(response.asString().contains(T_OBSERVED), response.asString());
    }
  }

  @Test
  void registryOutsideTheBetaKeepsItsAnswersAndAnUnknownParameterAloneChangesNothing() {
    Response plain = get(ADMIN_USER, SCHEMA_PLAIN, INDIVIDUALS);
    Response unknown = get(ADMIN_USER, SCHEMA_PLAIN, INDIVIDUALS + "?whatever=1&end=5");

    assertEquals(200, plain.getStatusCode(), plain.asString());
    assertEquals(200, unknown.getStatusCode(), unknown.asString());
    assertEquals(
        plain.jsonPath().getInt("responseSummary.numTotalResults"),
        unknown.jsonPath().getInt("responseSummary.numTotalResults"));
    assertEquals(1, plain.jsonPath().getInt("responseSummary.numTotalResults"));
  }

  @Test
  void aQuestionToTheWholeServerSkipsRegistriesOutsideTheBeta() {
    login(ADMIN_USER, ADMIN_USER.value());
    Response individuals =
        given().sessionId(sessionId).when().get("/api/beacon/individuals?" + ask(V_SERVER));
    Response biosamples =
        given().sessionId(sessionId).when().get("/api/beacon/biosamples?" + ask(V_SERVER));
    Response filters =
        given().sessionId(sessionId).when().get("/api/beacon/individuals?filters=ICD10:G30");

    assertAnswer(individuals, Map.of(DS_A, 1), 1);
    assertAnswer(biosamples, Map.of(DS_A, 1), 1);
    assertEquals(200, filters.getStatusCode(), filters.asString());
  }

  @Test
  void filteringTermsAndMapListBiosamplesAndCohortRoleForBeaconV2Only() {
    login(ADMIN_USER, ADMIN_USER.value());
    Response terms = given().sessionId(sessionId).when().get("/api/beacon/filtering_terms");
    Response termsVp = given().sessionId(sessionId).when().get("/api/beacon_vp/filtering_terms");
    Response map = given().sessionId(sessionId).when().get("/api/beacon/map");
    Response mapVp = given().sessionId(sessionId).when().get("/api/beacon_vp/map");
    Response types = given().sessionId(sessionId).when().get("/api/beacon/entry_types");
    Response typesVp = given().sessionId(sessionId).when().get("/api/beacon_vp/entry_types");

    for (String role : List.of(ROLE_CASE, ROLE_CONTROL)) {
      assertEquals(
          List.of(BIOSAMPLES, INDIVIDUALS),
          terms
              .jsonPath()
              .getList("response.filteringTerms.findAll { it.id == '" + role + "' }.scope")
              .stream()
              .map(String.class::cast)
              .sorted()
              .toList());
    }
    assertEquals(
        BIOSAMPLES, map.jsonPath().getString("response.endpointSets.biosamples.entryType"));
    assertEquals("Biosamples", types.jsonPath().getString("response.entryTypes.biosamples.id"));
    assertTrue(
        termsVp
            .jsonPath()
            .getList("response.filteringTerms.findAll { it.id.startsWith('cohort_role') }")
            .isEmpty());
    assertNull(mapVp.jsonPath().get("response.endpointSets.biosamples"));
    assertNull(typesVp.jsonPath().get("response.entryTypes.biosamples"));
  }

  @Test
  void beaconVpIsNotChanged() {
    login(ADMIN_USER, ADMIN_USER.value());
    Response biosamples =
        given().sessionId(sessionId).when().get("/" + SCHEMA_NAME + "/api/beacon_vp/biosamples");
    Response withVariant =
        given()
            .sessionId(sessionId)
            .when()
            .get("/" + SCHEMA_PLAIN + "/api/beacon_vp/individuals?" + ask(V1));

    assertEquals(400, biosamples.getStatusCode());
    assertEquals(200, withVariant.getStatusCode(), withVariant.asString());
  }

  @Test
  void cohortRoleValuesOfTheModelAreTheOnesBeaconKnows() {
    String[] allowed =
        database
            .getSchema(SCHEMA_NAME)
            .getTable(T_SUBPOPULATIONS)
            .getMetadata()
            .getColumn("cohort role")
            .getAllowedValues();

    assertEquals(List.of("case", "control"), Arrays.asList(allowed));
  }

  @Test
  void userWithCountOrViewerRightsGetsTheExactNumbers() {
    for (Username user : List.of(COUNT_USER, VIEWER_USER)) {
      for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
        for (String query : List.of(ask(V1), ask(V_ROUNDING), "filters=ICD10:A00", "")) {
          if (query.isEmpty() && INDIVIDUALS.equals(entry)) {
            continue;
          }
          Answer expected = answer(ADMIN_USER, entry, query);
          Answer actual = answer(user, entry, query);
          assertEquals(expected, actual, user.value() + " " + entry + " " + query);
        }
      }
    }
    assertCountsFor(COUNT_USER, INDIVIDUALS, ask(V_ROUNDING), Map.of(DS_A, 3, DS_B, 12), 15);
  }

  @Test
  void aggregatorGetsRoundedCountsAndNothingForADatasetWithoutAMatch() {
    assertCountsFor(AGGREGATOR_USER, INDIVIDUALS, ask(V_ROUNDING), Map.of(DS_A, 10, DS_B, 12), 20);
    assertCountsFor(AGGREGATOR_USER, BIOSAMPLES, ask(V_ROUNDING), Map.of(DS_A, 10, DS_B, 12), 20);
    assertCountsFor(AGGREGATOR_USER, INDIVIDUALS, ask(V_FILTERS), Map.of(DS_A, 10), 10);
  }

  @Test
  void aLoneEndIsAnErrorOnABetaRegistryThatNamesWhatARegionNeeds() {
    for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
      Response response = get(ADMIN_USER, SCHEMA_REGION, entry + "?end=5");
      assertEquals(400, response.getStatusCode(), entry + response.asString());
      assertTrue(response.asString().contains("referenceName and start"), response.asString());
    }
  }

  @Test
  void aggregatorTotalIsRoundedWhenPeopleInNoDatasetWouldShowFromTheTotal() {
    String region = "referenceName=19&start=70099&end=70100";
    assertRegion(INDIVIDUALS, region, Map.of(DS_B, 12), 15);
    Response aggregator = get(AGGREGATOR_USER, SCHEMA_REGION, INDIVIDUALS + "?" + region);
    assertAnswer(INDIVIDUALS + region, aggregator, Map.of(DS_B, 12), 20);
  }

  @Test
  void aggregatorTotalStaysExactWhenEveryMatchIsInTheLargestDataset() {
    String region = "referenceName=19&start=70999&end=71000";
    Response aggregator = get(AGGREGATOR_USER, SCHEMA_REGION, INDIVIDUALS + "?" + region);
    assertAnswer(INDIVIDUALS + region, aggregator, Map.of(DS_B, 12), 12);
  }

  @Test
  void wholeServerCountAnswersWhenAMatchIsInNoDataset() {
    for (String granularity : List.of("count", "aggregated")) {
      for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
        String query = ask(V_IN_NO_DATASET) + "&requestedGranularity=" + granularity;
        Response response =
            given()
                .sessionId(sessionOf(ADMIN_USER))
                .when()
                .get("/api/beacon/" + entry + "?" + query);
        assertEquals(200, response.getStatusCode(), entry + granularity + response.asString());
        assertEquals(1, response.jsonPath().getInt("responseSummary.numTotalResults"));
      }
    }
    Response samples =
        given()
            .sessionId(sessionOf(ADMIN_USER))
            .when()
            .get("/api/beacon/biosamples?requestedGranularity=count");
    assertEquals(200, samples.getStatusCode(), samples.asString());
  }

  @Test
  void aLoneEndAndAGeneAreRefusedOnTheWholeServerAndOnBetaRegistriesForPeopleAndSamplesOnly() {
    for (String query : List.of("end=5", "geneId=BRCA1")) {
      for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
        Response server =
            given()
                .sessionId(sessionOf(ADMIN_USER))
                .when()
                .get("/api/beacon/" + entry + "?" + query);
        Response region = get(ADMIN_USER, SCHEMA_REGION, entry + "?" + query);
        assertEquals(400, server.getStatusCode(), entry + query + server.asString());
        assertEquals(400, region.getStatusCode(), entry + query + region.asString());
      }
    }
    Response plain = get(ADMIN_USER, SCHEMA_PLAIN, INDIVIDUALS + "?geneId=BRCA1");
    assertEquals(200, plain.getStatusCode(), plain.asString());
    Response variants = get(ADMIN_USER, SCHEMA_REGION, "g_variants?geneId=TP53&end=5");
    assertFalse(variants.asString().contains("referenceName and start"), variants.asString());
    Response runs = get(ADMIN_USER, SCHEMA_REGION, "runs?end=5");
    assertFalse(runs.asString().contains("referenceName and start"), runs.asString());
    for (String entry : List.of("g_variants", "runs")) {
      Response exists = get(EXISTS_USER, SCHEMA_NAME, entry + "?requestedGranularity=count");
      assertFalse(exists.asString().contains("you need at least the right"), exists.asString());
    }
  }

  @Test
  void schemaWithoutStopPositionCannotAnswerAndNamesTheColumn() {
    Response response = get(ADMIN_USER, SCHEMA_NOSTOP, INDIVIDUALS + "?" + ask(V1));
    assertEquals(400, response.getStatusCode(), response.asString());
    assertTrue(response.asString().contains("stop position"), response.asString());
  }

  @Test
  void userWithOnlyExistsGetsTheRightsErrorOnABetaRegistryAndTheOldAnswerOutsideIt() {
    for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
      Response beta = get(EXISTS_USER, SCHEMA_NAME, entry + "?requestedGranularity=count");
      assertEquals(400, beta.getStatusCode(), entry + beta.asString());
      assertTrue(beta.asString().contains("Range"), beta.asString());
    }
    Response plain = get(EXISTS_USER, SCHEMA_PLAIN, INDIVIDUALS + "?requestedGranularity=count");
    assertEquals(200, plain.getStatusCode(), plain.asString());
    assertEquals(0, plain.jsonPath().getInt("responseSummary.numTotalResults"));
  }

  @Test
  void aggregatorAndRangeGetZeroAndNotTheMinimumWhenNothingMatches() {
    for (Username user : List.of(AGGREGATOR_USER, RANGE_USER)) {
      for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
        assertCountsFor(user, entry, ask(V_NOBODY), Map.of(), 0);
        assertCountsFor(user, entry, "filters=ICD10:A00,ORPHA:1114", Map.of(), 0);
      }
    }
  }

  @Test
  void rangeGetsCountsInSteps() {
    assertCountsFor(RANGE_USER, INDIVIDUALS, ask(V_ROUNDING), Map.of(DS_A, 10, DS_B, 20), 20);
    assertCountsFor(RANGE_USER, BIOSAMPLES, ask(V_ROUNDING), Map.of(DS_A, 10, DS_B, 20), 20);
    assertCountsFor(RANGE_USER, INDIVIDUALS, ask(V_FILTERS), Map.of(DS_A, 10), 10);
  }

  @Test
  void existsGetsYesOrNoWhenTheQuestionAsksForBooleanAndOtherwiseAnError() {
    for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
      Response yes = get(EXISTS_USER, SCHEMA_NAME, entry + "?" + ask(V1) + "&" + BOOLEAN);
      Response no = get(EXISTS_USER, SCHEMA_NAME, entry + "?" + ask(V_NOBODY) + "&" + BOOLEAN);
      assertEquals(200, yes.getStatusCode(), yes.asString());
      assertTrue(yes.jsonPath().getBoolean("responseSummary.exists"), yes.asString());
      assertEquals(List.of(SCHEMA_NAME), yes.jsonPath().getList("response.resultSets.id"));
      assertEquals(200, no.getStatusCode(), no.asString());
      assertFalse(no.jsonPath().getBoolean("responseSummary.exists"), no.asString());
      for (String granularity :
          List.of("", "&requestedGranularity=count", "&requestedGranularity=record")) {
        Response refused = get(EXISTS_USER, SCHEMA_NAME, entry + "?" + ask(V1) + granularity);
        assertEquals(400, refused.getStatusCode(), entry + granularity);
        assertFalse(refused.asString().contains(DS_A), refused.asString());
      }
    }
  }

  @Test
  void userWithoutRightsOnATheTablesTheQuestionReadsGetsAnErrorThatNamesTheTable() {
    String individualsAndVariant = INDIVIDUALS + "?" + ask(V1);
    String biosamplesAndVariant = BIOSAMPLES + "?" + ask(V1);
    Map<String, String> askedWhenMissing =
        Map.of(
            T_INDIVIDUALS, INDIVIDUALS + "?filters=" + ICD_A00,
            T_SAMPLES, individualsAndVariant,
            T_RESOURCES, biosamplesAndVariant,
            T_OBSERVED, individualsAndVariant,
            T_SUBPOPULATIONS, INDIVIDUALS + "?filters=" + ROLE_CASE,
            T_CLINICAL, INDIVIDUALS + "?filters=" + ICD_A00,
            T_DISEASES, BIOSAMPLES + "?filters=" + ICD_A00);
    for (String missing : TABLES_THAT_ARE_READ) {
      memberOf(PARTIAL_USER, roleWithout(missing));
      Response refused = get(PARTIAL_USER, SCHEMA_NAME, askedWhenMissing.get(missing));
      assertEquals(400, refused.getStatusCode(), missing + " " + refused.asString());
      assertTrue(refused.asString().contains(missing), refused.asString());
    }
    memberOf(PARTIAL_USER, roleWithout(T_OBSERVED));
    assertCountsFor(PARTIAL_USER, INDIVIDUALS, "filters=" + ICD_A00, Map.of(DS_D, 3), 3);
    memberOf(PARTIAL_USER, roleWithout(T_SUBPOPULATIONS));
    assertCountsFor(PARTIAL_USER, INDIVIDUALS, ask(V_LONG_FORM), Map.of(DS_A, 1), 1);
    memberOf(PARTIAL_USER, roleWithout(T_INDIVIDUALS));
    assertCountsFor(PARTIAL_USER, BIOSAMPLES, ask(V1), Map.of(DS_A, 3, DS_B, 2, DS_C, 1), 5);
    memberOf(PARTIAL_USER, ROLE_NO_TABLES);
    assertEquals(400, get(PARTIAL_USER, SCHEMA_NAME, BIOSAMPLES).getStatusCode());
  }

  @Test
  void userWhoseRoleIsLimitedToSomeRowsOfATableTheQuestionReadsGetsAnError() {
    Map<String, String> askedWhenLimited =
        Map.of(
            T_INDIVIDUALS, INDIVIDUALS + "?filters=" + ICD_A00,
            T_SAMPLES, BIOSAMPLES,
            T_RESOURCES, INDIVIDUALS + "?" + ask(V1),
            T_OBSERVED, INDIVIDUALS + "?" + ask(V1),
            T_SUBPOPULATIONS, INDIVIDUALS + "?filters=" + ROLE_CASE,
            T_CLINICAL, INDIVIDUALS + "?filters=" + ICD_A00,
            T_DISEASES, INDIVIDUALS + "?filters=" + ICD_A00);
    for (String limited : TABLES_THAT_ARE_READ) {
      memberOf(PARTIAL_USER, roleRowLevel(limited));
      Response refused = get(PARTIAL_USER, SCHEMA_NAME, askedWhenLimited.get(limited));
      assertEquals(400, refused.getStatusCode(), limited + " " + refused.asString());
      assertTrue(refused.asString().contains(limited), refused.asString());
    }
  }

  private static void assertRegion(
      String entry, String query, Map<String, Integer> perDataset, int total) {
    Response response = get(ADMIN_USER, SCHEMA_REGION, entry + "?" + query);
    assertAnswer(entry + " " + query, response, perDataset, total);
  }

  private static final String EDGES = "referenceName=19&start=20099&end=20110";

  @Test
  void aSnvCountsFromTheFirstToTheLastPositionOfTheRegionAndNotOutsideIt() {
    Map<String, Integer> two = Map.of(DS_B, 2, DS_D, 1);
    assertRegion(INDIVIDUALS, EDGES, two, 3);
    assertRegion(BIOSAMPLES, EDGES, two, 3);
    assertRegion(INDIVIDUALS, "referenceName=19&start=20099&end=20100", Map.of(DS_B, 1), 1);
    assertRegion(INDIVIDUALS, "referenceName=19&start=20109&end=20110", Map.of(DS_B, 1), 1);
    assertRegion(INDIVIDUALS, "referenceName=chr19&start=20099&end=20110", two, 3);
  }

  @Test
  void aDeletionThatStartsBeforeTheRegionCountsWhenItsLastBaseIsInsideIt() {
    assertRegion(INDIVIDUALS, "referenceName=19&start=30099&end=30110", Map.of(DS_B, 2), 2);
    assertRegion(INDIVIDUALS, "referenceName=19&start=30099&end=30100", Map.of(DS_B, 1), 1);
  }

  @Test
  void anInsertionCoversTheBaseOfItsReferenceAllele() {
    assertRegion(INDIVIDUALS, "referenceName=19&start=40098&end=40110", Map.of(DS_B, 2), 2);
    assertRegion(INDIVIDUALS, "referenceName=19&start=40099&end=40110", Map.of(DS_B, 1), 1);
  }

  @Test
  void aRowWithOnlyAStopPositionCoversUpToItAndAllelesWinOverAStopPosition() {
    assertRegion(INDIVIDUALS, "referenceName=19&start=50099&end=50110", Map.of(DS_B, 3), 3);
    assertRegion(BIOSAMPLES, "referenceName=19&start=50099&end=50110", Map.of(DS_B, 3), 3);
  }

  @Test
  void aRegionQuestionKeepsToFiltersFailedCallsAssemblyAndChromosome() {
    assertRegion(INDIVIDUALS, EDGES + "&filters=ICD10:A00", Map.of(DS_B, 1), 1);
    assertRegion(BIOSAMPLES, EDGES + "&filters=ICD10:A00", Map.of(DS_B, 1), 1);
    assertRegion(INDIVIDUALS, EDGES + "&filters=ICD10:A01", Map.of(DS_B, 1), 1);
    assertRegion(INDIVIDUALS, EDGES + "&" + INCLUDE_FILTERED, Map.of(DS_B, 3, DS_D, 1), 4);
    assertRegion(BIOSAMPLES, EDGES + "&" + INCLUDE_FILTERED, Map.of(DS_B, 3, DS_D, 1), 4);
  }

  @Test
  void aRegionQuestionInAPostBodyCountsTheSameAsInAGet() {
    String body =
        """
        {"query": {"requestParameters": {"referenceName": "19", "start": "20099",
          "end": "20110"}, "filters": [{"id": "ICD10:A00"}]}}""";

    Response response = post(ADMIN_USER, SCHEMA_REGION, INDIVIDUALS, body);

    assertAnswer(response.asString(), response, Map.of(DS_B, 1), 1);
  }

  @Test
  void aRegionQuestionThatTheCodeCannotAnswerIsAnErrorThatNamesWhatIsWrong() {
    List<List<String>> wrongQuestions =
        List.of(
            List.of("referenceName=19&start=100&end=100", "start must be below end"),
            List.of("referenceName=19&start=200&end=100", "start must be below end"),
            List.of("referenceName=19&start=1,2&end=10", "1,2"),
            List.of("referenceName=19&start=1&end=10,20", "10,20"),
            List.of("referenceName=19&start=abc&end=10", "abc"),
            List.of("referenceName=19&start=1&end=xyz", "xyz"),
            List.of("referenceName=19&start=1&end=10&referenceBases=A&alternateBases=C", "end"),
            List.of("referenceName=19&start=1&start=5&end=10", "1,5"),
            List.of("referenceName=19&start=1&end=5&end=10", "5,10"),
            List.of("referenceName=19&referenceName=7&start=1&end=10", "19,7"),
            List.of("referenceName=19&start=1&start=5&referenceBases=A&alternateBases=C", "1,5"),
            List.of("referenceName=19&start=-5&end=10", "-5"),
            List.of("referenceName=19&start=-5&referenceBases=A&alternateBases=C", "-5"),
            List.of(
                "referenceName=19&start=9223372036854775807&referenceBases=A&alternateBases=C",
                "9223372036854775807"),
            List.of("referenceName=19&start=1&end=99999999999999999999", "99999999999999999999"),
            List.of("referenceName=19&start=1&end=10&referenceBases=A", "end"),
            List.of("referenceName=chromosome19&start=1&end=10", "chromosome19"),
            List.of("referenceName=23&start=1&end=10", "23"),
            List.of("referenceName=CM000681.2&start=1&end=10", "CM000681.2"),
            List.of("referenceName=19&end=10", "start"));
    for (List<String> wrong : wrongQuestions) {
      for (String entry : List.of(INDIVIDUALS, BIOSAMPLES)) {
        Response response = get(ADMIN_USER, SCHEMA_REGION, entry + "?" + wrong.get(0));
        assertEquals(400, response.getStatusCode(), entry + " " + wrong.get(0));
        assertTrue(
            response.asString().contains(wrong.get(1)),
            wrong.get(1) + " is not named in " + response.asString());
      }
    }
  }

  private static void memberOf(Username user, String role) {
    database.becomeAdmin();
    database.getSchema(SCHEMA_NAME).addMember(user, role);
    ApplicationCachePerUser.getInstance().clearAllCaches();
    SESSIONS.remove(user);
  }

  private static void assertCounts(
      String entry, String query, Map<String, Integer> perDataset, int total) {
    assertCountsFor(ADMIN_USER, entry, query, perDataset, total);
  }

  private static void assertCountsFor(
      Username user, String entry, String query, Map<String, Integer> perDataset, int total) {
    Response response = get(user, SCHEMA_NAME, entry + (query.isEmpty() ? "" : "?" + query));
    assertEquals(200, response.getStatusCode(), entry + " " + query + " " + response.asString());
    assertAnswer(entry + " " + query, response, perDataset, total);
  }

  private static void assertAnswer(Response response, Map<String, Integer> perDataset, int total) {
    assertAnswer(response.asString(), response, perDataset, total);
  }

  private static void assertAnswer(
      String what, Response response, Map<String, Integer> perDataset, int total) {
    assertEquals(200, response.getStatusCode(), what + " " + response.asString());
    Answer answer = parse(response);
    assertEquals(new TreeMap<>(perDataset), new TreeMap<>(answer.perDataset()), what);
    assertEquals(total, answer.total(), what);
  }

  private static Answer answer(Username user, String entry, String query) {
    Response response = get(user, SCHEMA_NAME, entry + (query.isEmpty() ? "" : "?" + query));
    assertEquals(200, response.getStatusCode(), entry + " " + query + " " + response.asString());
    return parse(response);
  }

  private static Response postAnswer(Username user, String entry, String body) {
    return post(user, SCHEMA_NAME, entry, body);
  }

  private static Answer parse(Response response) {
    Map<String, Integer> perDataset = new TreeMap<>();
    List<Map<String, Object>> resultSets = response.jsonPath().getList("response.resultSets");
    for (Map<String, Object> resultSet : resultSets) {
      perDataset.put((String) resultSet.get(ID), (Integer) resultSet.get("resultsCount"));
    }
    return new Answer(perDataset, response.jsonPath().getInt("responseSummary.numTotalResults"));
  }

  private static Response get(Username user, String schema, String path) {
    return given().sessionId(sessionOf(user)).when().get("/" + schema + "/api/beacon/" + path);
  }

  private static Response post(Username user, String schema, String entry, String body) {
    return given()
        .sessionId(sessionOf(user))
        .body(body)
        .when()
        .post("/" + schema + "/api/beacon/" + entry);
  }

  private static String sessionOf(Username user) {
    return SESSIONS.computeIfAbsent(
        user,
        u -> {
          login(u, u.value());
          return sessionId;
        });
  }
}
