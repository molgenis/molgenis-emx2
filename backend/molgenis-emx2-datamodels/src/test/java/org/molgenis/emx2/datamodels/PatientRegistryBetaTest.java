package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.datamodels.profiles.SchemaFromProfile;
import org.molgenis.emx2.io.ImportSchemaTask;
import org.molgenis.emx2.io.MolgenisIO;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvFilesDirectory;

public class PatientRegistryBetaTest extends TestLoaders {

  private static final String BETA_TAG = "Patient registry beta";
  private static final String BETA_FILE = "../../docs/molgenis/patient_registry_beta.csv";
  private static final Path DEMO_FOLDER = Path.of("../../data/_demodata/applications");
  private static final String DISEASES = "Disease history";
  private static final String OBSERVED_VARIANTS = "Observed variants";
  private static final String INTERPRETATIONS = "Variant interpretations";
  private static final String INDIVIDUALS = "Individuals";
  private static final String SAMPLES = "Samples";
  private static final String EXPERIMENTS = "Experiments";
  private static final String GRCH38 = "GRCh38";
  private static final String CHROMOSOME = "chromosome";
  private static final String START = "start position";
  private static final String NAME = "name";
  private static final String SAMPLE = "sample";
  private static final String EXPERIMENT = "experiment";
  private static final String ID = "id";
  private static final String INDIVIDUAL = "individual";
  private static final String ASSEMBLY = "genomic assembly id";

  private static final List<String> NEW_COLUMNS =
      List.of("subpopulations", "variant interpretations", "cohort role", "observed variant");

  private static Schema schema;
  private static Schema joinSchema;

  @TempDir Path tempDir;

  @BeforeAll
  void setupBetaSchemas() {
    DataModels.Profile.PATIENT_REGISTRY_BETA
        .getImportTask(database, PATIENT_REGISTRY_BETA_TEST, "test", true)
        .run();
    schema = database.getSchema(PATIENT_REGISTRY_BETA_TEST);
    DataModels.Profile.PATIENT_REGISTRY
        .getImportTask(database, PATIENT_REGISTRY_BETA_TEST_JOIN, "test", true)
        .run();
    joinSchema = database.getSchema(PATIENT_REGISTRY_BETA_TEST_JOIN);

    schema.getTable(INDIVIDUALS).insert(row(ID, "P1"), row(ID, "P2"));
    schema.getTable(SAMPLES).insert(row(ID, "S1", "individuals", "P1"), row(ID, "S2"));
    schema.getTable(EXPERIMENTS).insert(row(ID, "EXP1", SAMPLE, "S1"));
  }

  private static Row observation(String id, Object... more) {
    Row row =
        row(
            INDIVIDUAL,
            "P1",
            ID,
            id,
            ASSEMBLY,
            GRCH38,
            CHROMOSOME,
            "19",
            START,
            44908684L,
            "reference allele",
            "T",
            "alternate allele",
            "C");
    for (int i = 0; i < more.length; i += 2) {
      row.set((String) more[i], more[i + 1]);
    }
    return row;
  }

  private static Row rowById(String table, String id) {
    return schema.getTable(table).where(f(ID, EQUALS, id)).retrieveRows().get(0);
  }

  private static String nameOf(String id) {
    return rowById(OBSERVED_VARIANTS, id).getString(NAME);
  }

  @Test
  void observedVariantName_isComputedForSampleExperimentRegionAndLongAllele() {
    String longAllele = "ACGT".repeat(1250);
    schema
        .getTable(OBSERVED_VARIANTS)
        .insert(
            observation("N1", SAMPLE, "S1", EXPERIMENT, "EXP1"),
            observation("N2"),
            observation("N3", SAMPLE, "S2"),
            observation(
                "N4",
                "reference allele",
                null,
                "alternate allele",
                null,
                "stop position",
                44908700L,
                "variant type",
                "Deletion"),
            observation("N5", "reference allele", "A", "alternate allele", longAllele));

    assertEquals("19:44908684 T>C (S1, EXP1)", nameOf("N1"));
    assertEquals("19:44908684 T>C", nameOf("N2"));
    assertEquals("19:44908684 T>C (S2)", nameOf("N3"));
    assertEquals("19:44908684-44908700 Deletion", nameOf("N4"));
    assertEquals("19:44908684 A>ACGTACGTAC..(5000)", nameOf("N5"));
  }

  @Test
  void uploadedObservationAndInterpretation_readBackWithPersonAndVariant() throws IOException {
    Files.writeString(
        tempDir.resolve(OBSERVED_VARIANTS + ".csv"),
        "individual,id,genomic assembly id,chromosome,start position,reference allele,alternate allele,sample\n"
            + "P2,U1,GRCh38,1,100,A,G,\n");
    Files.writeString(
        tempDir.resolve(INTERPRETATIONS + ".csv"), "id,individual,observed variant\nI1,P2,U1\n");
    MolgenisIO.fromDirectory(tempDir, schema, true);

    Row interpretation = rowById(INTERPRETATIONS, "I1");
    assertEquals("P2", interpretation.getString(INDIVIDUAL));
    assertEquals("U1", interpretation.getString("observed variant"));
    assertEquals("1:100 A>G", nameOf("U1"));
  }

  @Test
  void interpretationKeepsLink_whenObservationMovesToAnotherSample() {
    schema
        .getTable(OBSERVED_VARIANTS)
        .insert(observation("M1", INDIVIDUAL, "P1", SAMPLE, "S1", EXPERIMENT, "EXP1"));
    schema
        .getTable(INTERPRETATIONS)
        .insert(row(ID, "MI1", INDIVIDUAL, "P1", "observed variant", "M1"));

    schema.getTable(OBSERVED_VARIANTS).update(observation("M1", SAMPLE, "S2"));

    Row interpretation = rowById(INTERPRETATIONS, "MI1");
    assertEquals("M1", interpretation.getString("observed variant"));
    assertEquals("19:44908684 T>C (S2, EXP1)", nameOf("M1"));
  }

  @Test
  void betaTemplateWithDemoData_loadsIndividualsAndTheBetaTables() {
    assertFalse(
        schema.getTable(INDIVIDUALS).where(f(ID, EQUALS, "Case1F")).retrieveRows().isEmpty());
    assertNotNull(schema.getTable(OBSERVED_VARIANTS));
  }

  private static int rowsOf(String folder, String... files) throws IOException {
    int count = 0;
    for (String file : files) {
      File csv = DEMO_FOLDER.resolve(folder).resolve(file + ".csv").toFile();
      for (Row ignored : CsvTableReader.read(csv)) {
        count++;
      }
    }
    return count;
  }

  @Test
  void betaDemoData_holdsAboutHundredObservationsAndBothCohortRoles() throws IOException {
    int observed = schema.getTable(OBSERVED_VARIANTS).retrieveRows().size();
    assertEquals(rowsOf("patient_registry_beta", OBSERVED_VARIANTS), observed);
    assertTrue(observed >= 90 && observed <= 110, "observations: " + observed);
    List<String> roles = new ArrayList<>();
    for (Row subpopulation : schema.getTable("Subpopulations").retrieveRows()) {
      roles.add(subpopulation.getString("cohort role"));
    }
    assertTrue(roles.contains("case") && roles.contains("control"), roles.toString());
    assertEquals(
        rowsOf("patient_registry", DISEASES) + rowsOf("patient_registry_beta", DISEASES),
        schema.getTable(DISEASES).retrieveRows().size());
  }

  @Test
  void registryWithDemoData_loadsAsBefore() throws IOException {
    assertEquals(
        rowsOf("patient_registry", INDIVIDUALS),
        joinSchema.getTable(INDIVIDUALS).retrieveRows().size());
    assertEquals(
        rowsOf("patient_registry", "Samples srDNA", "Samples lrGS", "Samples RNA", "Samples OGM"),
        joinSchema.getTable(SAMPLES).retrieveRows().size());
    assertEquals(
        rowsOf("patient_registry", DISEASES), joinSchema.getTable(DISEASES).retrieveRows().size());
    assertEquals(0, joinSchema.getTable("Subpopulations").retrieveRows().size());
  }

  @Test
  void uploadingBetaFileToRegistryWithDemoData_addsModelKeepsDataAndExportsBack()
      throws IOException {
    int individualsBefore = joinSchema.getTable(INDIVIDUALS).retrieveRows().size();
    assertTrue(individualsBefore > 0);
    assertNull(joinSchema.getTable(OBSERVED_VARIANTS));
    assertNull(joinSchema.getTable(INDIVIDUALS).getMetadata().getColumn("subpopulations"));
    assertNull(joinSchema.getTable(INDIVIDUALS).getMetadata().getColumn("variant interpretations"));
    assertNull(joinSchema.getTable("Subpopulations").getMetadata().getColumn("cohort role"));
    assertNull(joinSchema.getTable(INTERPRETATIONS).getMetadata().getColumn("observed variant"));

    Files.copy(new File(BETA_FILE).toPath(), tempDir.resolve("molgenis.csv"));
    MolgenisIO.fromDirectory(tempDir, joinSchema, true);

    assertNotNull(joinSchema.getTable(OBSERVED_VARIANTS));
    assertEquals(individualsBefore, joinSchema.getTable(INDIVIDUALS).retrieveRows().size());
    assertComesLast(INDIVIDUALS, "subpopulations");
    assertComesLast(INDIVIDUALS, "variant interpretations");
    assertComesLast("Subpopulations", "cohort role");
    assertComesLast(INTERPRETATIONS, "observed variant");

    Path export = Files.createDirectory(tempDir.resolve("export"));
    MolgenisIO.toDirectory(export, joinSchema, false);
    Schema copy = database.dropCreateSchema(PATIENT_REGISTRY_BETA_TEST_COPY);
    new ImportSchemaTask(new TableStoreForCsvFilesDirectory(export, ','), copy, true)
        .setFilter(ImportSchemaTask.Filter.METADATA_ONLY)
        .run();
    assertNotNull(copy.getTable(OBSERVED_VARIANTS));
  }

  private static void assertComesLast(String table, String column) {
    TableMetadata metadata = joinSchema.getTable(table).getMetadata();
    int position = metadata.getColumn(column).getPosition();
    for (Column other : metadata.getColumns()) {
      if (!other.getName().equals(column) && !NEW_COLUMNS.contains(other.getName())) {
        assertTrue(
            other.getPosition() < position,
            column + " must come after " + other.getName() + " in " + table);
      }
    }
  }

  @Test
  void individualInSubpopulationWithCohortRole_readsBack() {
    schema.getTable("Resources").insert(row(ID, "R1", NAME, "Study 1"));
    schema
        .getTable("Subpopulations")
        .insert(row("resource", "R1", NAME, "SP1", "cohort role", "case"));

    schema
        .getTable(INDIVIDUALS)
        .update(
            row(ID, "P2")
                .setStringArray("subpopulations.resource", "R1")
                .setStringArray("subpopulations.name", "SP1"));

    Row individual = rowById(INDIVIDUALS, "P2");
    assertArrayEquals(new String[] {"SP1"}, individual.getStringArray("subpopulations.name"));
    Row subpopulation =
        schema.getTable("Subpopulations").where(f(NAME, EQUALS, "SP1")).retrieveRows().get(0);
    assertEquals("case", subpopulation.getString("cohort role"));
  }

  @Test
  void individualsRefback_listsTheInterpretation() {
    schema.getTable(INDIVIDUALS).insert(row(ID, "P3"));
    schema.getTable(OBSERVED_VARIANTS).insert(observation("R1", INDIVIDUAL, "P3"));
    schema
        .getTable(INTERPRETATIONS)
        .insert(row(ID, "RI1", INDIVIDUAL, "P3", "observed variant", "R1"));

    Row individual = rowById(INDIVIDUALS, "P3");
    assertArrayEquals(new String[] {"RI1"}, individual.getStringArray("variant interpretations"));
  }

  @Test
  void betaFile_equalsTheRowsWithTheBetaTag() throws Exception {
    List<Row> fileRows = new ArrayList<>();
    for (Row row : CsvTableReader.read(new File(BETA_FILE))) {
      fileRows.add(row);
    }
    List<String> fileColumns = new ArrayList<>(fileRows.get(0).getColumnNames());
    fileColumns.remove("position");

    List<Row> modelRows =
        SchemaFromProfile.getProfilesFromAllModels(
            SchemaFromProfile.SHARED_MODELS_DIR, List.of(BETA_TAG));

    assertFalse(modelRows.isEmpty());
    for (Row row : modelRows) {
      for (String column : row.getColumnNames()) {
        assertTrue(
            row.getString(column) == null || fileColumns.contains(column),
            "column " + column + " of a beta row is missing in " + BETA_FILE);
      }
    }
    assertEquals(normalise(modelRows, fileColumns), normalise(fileRows, fileColumns));
  }

  private static List<Map<String, Object>> normalise(List<Row> rows, List<String> columns) {
    List<Map<String, Object>> result = new ArrayList<>();
    for (Row row : rows) {
      Map<String, Object> values = new LinkedHashMap<>();
      for (String column : columns) {
        values.put(column, row.getString(column));
      }
      result.add(values);
    }
    result.sort(
        Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("tableName")))
            .thenComparing(m -> String.valueOf(m.get("columnName"))));
    return result;
  }
}
