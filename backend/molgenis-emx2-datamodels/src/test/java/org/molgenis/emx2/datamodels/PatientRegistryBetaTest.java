package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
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
  private static final String OBSERVATIONS = "Variant observations";
  private static final String VARIANTS = "Genomic variants";
  private static final String VARIANT = "variant";
  private static final String OBSERVED_VARIANT = "observed variant";
  private static final String OBSERVED_VARIANT_VARIANT = OBSERVED_VARIANT + ".variant";
  private static final String OBSERVED_VARIANT_SAMPLE = OBSERVED_VARIANT + ".sample";
  private static final String DIFFERS = "The variant must be the variant of the observed variant";
  private static final String INTERPRETATIONS = "Variant interpretations";
  private static final String INDIVIDUALS = "Individuals";
  private static final String SAMPLES = "Samples";
  private static final String EXPERIMENTS = "Experiments";
  private static final String GRCH38 = "GRCh38";
  private static final String CHROMOSOME = "chromosome";
  private static final String START = "start position";
  private static final String NAME = "name";
  private static final String SAMPLE = "sample";
  private static final String ID = "id";
  private static final String INDIVIDUAL = "individual";
  private static final String G1 = "TestV1";
  private static final String G2 = "TestV2";

  private static final List<String> NEW_COLUMNS =
      List.of(
          "subpopulations", "variant interpretations", "cohort role", OBSERVED_VARIANT, "carriers");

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
    schema
        .getTable(SAMPLES)
        .insert(row(ID, "S1", "individuals", "P1"), row(ID, "S2", "individuals", "P2"));
    schema.getTable(EXPERIMENTS).insert(row(ID, "EXP1", SAMPLE, "S1"));
    schema.getTable(VARIANTS).insert(variant(G1), variant(G2));
  }

  private static Row variant(String id) {
    return row(ID, id);
  }

  private static Row observation(String variant, String sample, Object... more) {
    Row row = row(VARIANT, variant, SAMPLE, sample, INDIVIDUAL, "S1".equals(sample) ? "P1" : "P2");
    for (int i = 0; i < more.length; i += 2) {
      row.set((String) more[i], more[i + 1]);
    }
    return row;
  }

  private static Row interpretation(
      String id, String person, String variant, String observedVariant, String observedSample) {
    Row row = row(ID, id, INDIVIDUAL, person, VARIANT, variant);
    if (observedVariant != null) {
      row.set(OBSERVED_VARIANT_VARIANT, observedVariant)
          .set(OBSERVED_VARIANT_SAMPLE, observedSample);
    }
    return row;
  }

  private static Row rowById(String table, String id) {
    return schema.getTable(table).where(f(ID, EQUALS, id)).retrieveRows().get(0);
  }

  @Test
  void uploadedVariantObservationAndInterpretation_readBackWithPersonVariantAndSample()
      throws IOException {
    Files.writeString(tempDir.resolve(VARIANTS + ".csv"), "id\nTestV2\n");
    Files.writeString(
        tempDir.resolve(OBSERVATIONS + ".csv"), "individual,variant,sample\nP2,TestV2,S2\n");
    Files.writeString(
        tempDir.resolve(INTERPRETATIONS + ".csv"),
        "id,individual,variant,observed variant.variant,observed variant.sample\n"
            + "I1,P2,TestV2,TestV2,S2\n");
    MolgenisIO.fromDirectory(tempDir, schema, true);

    Row interpretation = rowById(INTERPRETATIONS, "I1");
    assertEquals("P2", interpretation.getString(INDIVIDUAL));
    assertEquals(G2, interpretation.getString(VARIANT));
    assertEquals(G2, interpretation.getString(OBSERVED_VARIANT_VARIANT));
    assertEquals("S2", interpretation.getString(OBSERVED_VARIANT_SAMPLE));
  }

  @Test
  void interpretationOfAnotherPersonsObservation_isRefused() {
    schema.getTable(VARIANTS).insert(variant("TestC1"));
    schema.getTable(OBSERVATIONS).insert(observation("TestC1", "S1"));
    Row refused = interpretation("CI1", "P2", "TestC1", "TestC1", "S1");

    MolgenisException exception =
        assertThrows(
            MolgenisException.class, () -> schema.getTable(INTERPRETATIONS).insert(refused));

    assertTrue(exception.getMessage().contains("Variant observations"), exception.getMessage());
    assertTrue(
        schema.getTable(INTERPRETATIONS).where(f(ID, EQUALS, "CI1")).retrieveRows().isEmpty());
  }

  @Test
  void interpretationWhoseVariantDiffersFromItsObservation_isRefused() {
    schema.getTable(VARIANTS).insert(variant("TestD1"), variant("TestD2"));
    schema.getTable(OBSERVATIONS).insert(observation("TestD1", "S1"));
    Row refused = interpretation("DI1", "P1", "TestD2", "TestD1", "S1");

    MolgenisException exception =
        assertThrows(
            MolgenisException.class, () -> schema.getTable(INTERPRETATIONS).insert(refused));

    assertTrue(exception.getMessage().contains(DIFFERS), exception.getMessage());
    assertTrue(
        schema.getTable(INTERPRETATIONS).where(f(ID, EQUALS, "DI1")).retrieveRows().isEmpty());
  }

  @Test
  void interpretationOfAnObservationOfThePersonAndOneWithoutObservation_areAccepted() {
    schema.getTable(VARIANTS).insert(variant("TestC2"));
    schema.getTable(OBSERVATIONS).insert(observation("TestC2", "S1"));

    schema
        .getTable(INTERPRETATIONS)
        .insert(
            interpretation("CI2", "P1", "TestC2", "TestC2", "S1"),
            interpretation("CI3", "P2", "TestC2", null, null));

    Row withObservation = rowById(INTERPRETATIONS, "CI2");
    assertEquals("S1", withObservation.getString(OBSERVED_VARIANT_SAMPLE));
    assertEquals("TestC2", withObservation.getString(OBSERVED_VARIANT_VARIANT));
    Row without = rowById(INTERPRETATIONS, "CI3");
    assertNull(without.getString(OBSERVED_VARIANT_SAMPLE));
    assertNull(without.getString(OBSERVED_VARIANT_VARIANT));
    assertEquals("TestC2", without.getString(VARIANT));
  }

  @Test
  void interpretationWithoutAPersonOrWithoutAVariant_isRefused() {
    schema.getTable(VARIANTS).insert(variant("TestC4"));
    Row noPerson = row(ID, "CI4", VARIANT, "TestC4");
    Row noVariant = row(ID, "CI5", INDIVIDUAL, "P1");

    assertThrows(MolgenisException.class, () -> schema.getTable(INTERPRETATIONS).insert(noPerson));
    assertThrows(MolgenisException.class, () -> schema.getTable(INTERPRETATIONS).insert(noVariant));
  }

  @Test
  void carriersOfAVariant_listEveryObservation() {
    schema.getTable(VARIANTS).insert(variant("TestC3"));
    schema.getTable(OBSERVATIONS).insert(observation("TestC3", "S1"), observation("TestC3", "S2"));

    Row variant = rowById(VARIANTS, "TestC3");

    assertNotNull(variant.getStringArray("carriers.sample"), variant.getValueMap().toString());
    assertArrayEquals(new String[] {"S1", "S2"}, sorted(variant.getStringArray("carriers.sample")));
  }

  private static String[] sorted(String[] values) {
    String[] copy = values.clone();
    Arrays.sort(copy);
    return copy;
  }

  @Test
  void betaTemplateWithDemoData_loadsIndividualsAndTheBetaTables() {
    assertFalse(
        schema.getTable(INDIVIDUALS).where(f(ID, EQUALS, "Case1F")).retrieveRows().isEmpty());
    assertNotNull(schema.getTable(OBSERVATIONS));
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
    int observed =
        (int)
            schema.getTable(OBSERVATIONS).retrieveRows().stream()
                .filter(row -> !List.of("S1", "S2", "S3").contains(row.getString(SAMPLE)))
                .count();
    assertEquals(rowsOf("patient_registry_beta", OBSERVATIONS), observed);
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
  void
      betaDemoData_hasVariantRowsWithTheirCoordinatesAndThreeInterpretationsOfPersonsOfWhichTwoHaveAnObservation()
          throws IOException {
    for (Row variant : schema.getTable(VARIANTS).retrieveRows()) {
      if (variant.getString(ID).startsWith(GRCH38 + ":")) {
        String expected =
            String.join(
                ":",
                GRCH38,
                variant.getString(CHROMOSOME),
                String.valueOf(variant.getLong(START)),
                variant.getString("reference allele"),
                variant.getString("alternate allele"));
        assertEquals(expected, variant.getString(ID));
      }
    }
    assertEquals(
        rowsOf("patient_registry_beta", VARIANTS),
        schema.getTable(VARIANTS).retrieveRows().stream()
            .filter(row -> row.getString(ID).startsWith(GRCH38 + ":"))
            .count());
    List<Row> demo =
        schema.getTable(INTERPRETATIONS).retrieveRows().stream()
            .filter(row -> row.getString(ID).startsWith("VI_B"))
            .toList();
    assertEquals(3, demo.size());
    assertTrue(demo.stream().allMatch(row -> row.getString(INDIVIDUAL) != null));
    assertEquals(
        2, demo.stream().filter(row -> row.getString(OBSERVED_VARIANT_SAMPLE) != null).count());
    assertEquals(
        1, demo.stream().filter(row -> row.getString(OBSERVED_VARIANT_SAMPLE) == null).count());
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
    assertEquals(
        rowsOf("patient_registry", VARIANTS), joinSchema.getTable(VARIANTS).retrieveRows().size());
    assertNull(joinSchema.getTable(VARIANTS).getMetadata().getColumn("carriers"));
    assertEquals("Variants", joinSchema.getTable(VARIANTS).getMetadata().getLabel());
  }

  @Test
  void uploadingBetaFileToRegistryWithDemoData_addsModelKeepsDataAndExportsBack()
      throws IOException {
    int individualsBefore = joinSchema.getTable(INDIVIDUALS).retrieveRows().size();
    assertTrue(individualsBefore > 0);
    assertNull(joinSchema.getTable(OBSERVATIONS));
    assertNull(joinSchema.getTable(INDIVIDUALS).getMetadata().getColumn("subpopulations"));
    assertNull(joinSchema.getTable(INDIVIDUALS).getMetadata().getColumn("variant interpretations"));
    assertNull(joinSchema.getTable("Subpopulations").getMetadata().getColumn("cohort role"));
    assertNull(joinSchema.getTable(INTERPRETATIONS).getMetadata().getColumn("observed variant"));

    TableMetadata interpretations = joinSchema.getTable(INTERPRETATIONS).getMetadata();
    interpretations.alterColumn(
        INDIVIDUAL, interpretations.getColumn(INDIVIDUAL).setRequired(false));
    assertFalse(
        joinSchema.getTable(INTERPRETATIONS).getMetadata().getColumn(INDIVIDUAL).isRequired());

    Files.copy(new File(BETA_FILE).toPath(), tempDir.resolve("molgenis.csv"));
    MolgenisIO.fromDirectory(tempDir, joinSchema, true);

    assertNotNull(joinSchema.getTable(OBSERVATIONS));
    assertEquals(individualsBefore, joinSchema.getTable(INDIVIDUALS).retrieveRows().size());
    assertComesLast(INDIVIDUALS, "subpopulations");
    assertComesLast(INDIVIDUALS, "variant interpretations");
    assertComesLast("Subpopulations", "cohort role");
    assertComesLast(INTERPRETATIONS, OBSERVED_VARIANT);
    assertComesLast(VARIANTS, "carriers");
    Column interpretedVariant =
        joinSchema.getTable(INTERPRETATIONS).getMetadata().getColumn(VARIANT);
    assertTrue(interpretedVariant.isRequired());
    assertTrue(
        joinSchema.getTable(INTERPRETATIONS).getMetadata().getColumn(INDIVIDUAL).isRequired());
    assertNotNull(interpretedVariant.getValidation());

    Path export = Files.createDirectory(tempDir.resolve("export"));
    MolgenisIO.toDirectory(export, joinSchema, false);
    Schema copy = database.dropCreateSchema(PATIENT_REGISTRY_BETA_TEST_COPY);
    new ImportSchemaTask(new TableStoreForCsvFilesDirectory(export, ','), copy, true)
        .setFilter(ImportSchemaTask.Filter.METADATA_ONLY)
        .run();
    assertNotNull(copy.getTable(OBSERVATIONS));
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
    schema.getTable(SAMPLES).insert(row(ID, "S3", "individuals", "P3"));
    schema.getTable(VARIANTS).insert(variant("TestC5"));
    schema.getTable(OBSERVATIONS).insert(observation("TestC5", "S3", INDIVIDUAL, "P3"));
    schema.getTable(INTERPRETATIONS).insert(interpretation("RI1", "P3", "TestC5", "TestC5", "S3"));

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
