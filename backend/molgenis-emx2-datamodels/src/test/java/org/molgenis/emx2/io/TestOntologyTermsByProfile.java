package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.io.ImportOntologiesTask.CSV_CHECKSUM_SETTING;

import java.io.InputStreamReader;
import java.util.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.datamodels.profiles.ResourceListing;
import org.molgenis.emx2.datamodels.profiles.SchemaFromProfile;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvFilesClasspath;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import org.molgenis.emx2.tasks.Task;
import org.molgenis.emx2.tasks.TaskStatus;

class TestOntologyTermsByProfile {

  private static final String SCHEMA_NAME = TestOntologyTermsByProfile.class.getSimpleName();
  private static final String VAC4EU_SCHEMA = SCHEMA_NAME + "_vac4eu";
  private static final String VAC4EU_ONTOLOGIES = "VAC4EUOntologies";
  private static final String CATALOGUE = "catalogue";
  private static final String CATALOGUE_ONTOLOGIES = "CatalogueOntologies";
  private static final String RESOURCE_TYPES = "Resource types";
  private static final String COLLECTIONS = "Collections";
  private static final String TYPE = "type";
  private static final String NAME = "name";
  private static final String PROFILES = "profiles";
  private static final String DATA_CATALOGUE_FLAT = "DataCatalogueFlat";
  private static final String TREE = "Tree";
  private static final String MINUS = "Minus";
  private static final String MIXED = "Mixed";
  private static final String TREE_FOLDER = "/" + SCHEMA_NAME;
  private static final String SEMANTICS = "/_ontologies/_semantics.csv";
  private static final String PROFILE_A = "ProfileA";
  private static final String PROFILE_B = "ProfileB";
  private static final String COHORT_STUDY = "Cohort study";
  private static final String DATABANK = "Databank";
  private static final Set<String> ALL_TREE = Set.of("top", "mid", "leaf", "other", "bonly");
  private static final Set<String> VAC4EU_TYPES =
      Set.of(
          "Biobank",
          "Health records",
          "Registry",
          "Common data model",
          "Other type",
          "Data source",
          DATABANK);

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(VAC4EU_SCHEMA);
    database.dropSchemaIfExists(VAC4EU_ONTOLOGIES);
    new ImportProfileTask(database, VAC4EU_SCHEMA, "test", "_profiles/VAC4EU.yaml", false).run();
  }

  @Test
  void vac4euOffersDataSourceAndDatabankAndNoCohortTypes() {
    assertEquals(VAC4EU_TYPES, resourceTypeNames(VAC4EU_SCHEMA));
  }

  @Test
  void fullCatalogueKeepsAllResourceTypes() {
    Set<String> names = termNames(CATALOGUE_ONTOLOGIES, RESOURCE_TYPES);
    assertEquals(12, names.size());
    assertTrue(names.containsAll(Set.of(COHORT_STUDY, "Data source", DATABANK)));
  }

  @Test
  void vac4euModelPointsToItsOwnOntologySchemaAndShippedProfilesDoNot() {
    Schema vac4eu = database.getSchema(VAC4EU_SCHEMA);
    assertEquals(
        Set.of(VAC4EU_ONTOLOGIES), refSchemasOfOntologyColumns(vac4eu.getMetadata().getTables()));
    Schema ontologies = database.getSchema(VAC4EU_ONTOLOGIES);
    assertEquals(
        VAC4EU_ONTOLOGIES,
        ontologies
            .getTable("ROR organisations")
            .getMetadata()
            .getColumn("country")
            .getRefSchemaName());
    Column shipped =
        database.getSchema(CATALOGUE).getTable(COLLECTIONS).getMetadata().getColumn(TYPE);
    assertEquals(CATALOGUE_ONTOLOGIES, shipped.getRefSchemaName());
  }

  @Test
  void dataManagerCannotStoreTermThatProfileDoesNotLoad() {
    Table collections = database.getSchema(VAC4EU_SCHEMA).getTable(COLLECTIONS);
    Row cohort = row("id", "c1", NAME, "c1", TYPE, COHORT_STUDY);
    assertThrows(MolgenisException.class, () -> collections.insert(cohort));
    collections.save(row("id", "c1", NAME, "c1", TYPE, DATABANK));
    assertEquals(1, collections.retrieveRows().size());
  }

  @Test
  void cohortStagingTagLoadsNoDataSourceOrDatabank() {
    Schema schema = ontologySchema(SCHEMA_NAME + "_cohorts", RESOURCE_TYPES);
    new ImportOntologiesTask(
            schema,
            new TableStoreForCsvFilesClasspath("/_ontologies"),
            "/_ontologies",
            SEMANTICS,
            List.of("CohortsStaging"))
        .run();

    Set<String> names = termNames(schema.getName(), RESOURCE_TYPES);
    assertTrue(names.contains(COHORT_STUDY));
    assertFalse(names.contains("Data source"));
    assertFalse(names.contains(DATABANK));
  }

  @Test
  void termBelowTermThatDoesNotLoadIsLeftOutAtAnyDepth() {
    Schema schema = ontologySchema(SCHEMA_NAME + "_depth", TREE);
    loadTree(schema, Set.of("Other"));

    assertEquals(Set.of("other"), termNames(schema.getName(), TREE));
  }

  @Test
  void secondProfileAddsMissingTermsAndRemovesNoneInBothOrders() {
    Schema first = ontologySchema(SCHEMA_NAME + "_ab", TREE);
    loadTree(first, Set.of(PROFILE_A));
    assertEquals(Set.of("top", "mid", "leaf", "other"), termNames(first.getName(), TREE));
    loadTree(first, Set.of(PROFILE_B));
    assertEquals(ALL_TREE, termNames(first.getName(), TREE));

    Schema second = ontologySchema(SCHEMA_NAME + "_ba", TREE);
    loadTree(second, Set.of(PROFILE_B));
    assertEquals(Set.of("other", "bonly"), termNames(second.getName(), TREE));
    loadTree(second, Set.of(PROFILE_A));
    assertEquals(ALL_TREE, termNames(second.getName(), TREE));
  }

  @Test
  void checksumIsPlainUnlessTermsAreLeftOut() {
    String plain = ImportOntologiesTask.computeClasspathResourceChecksum(TREE_FOLDER + "/Tree.csv");

    Schema all = ontologySchema(SCHEMA_NAME + "_plain", TREE);
    loadTree(all, Set.of(PROFILE_A, PROFILE_B));
    assertEquals(plain, storedChecksum(all));
    assertEquals(ALL_TREE, termNames(all.getName(), TREE));
    assertNull(database.getSchema(all.getName()).getTable(TREE).getMetadata().getColumn(PROFILES));

    Schema noTags = ontologySchema(SCHEMA_NAME + "_notags", TREE);
    loadTree(noTags, Set.of());
    assertEquals(plain, storedChecksum(noTags));
    assertEquals(ALL_TREE, termNames(noTags.getName(), TREE));

    Schema left = ontologySchema(SCHEMA_NAME + "_left", TREE);
    loadTree(left, Set.of(PROFILE_A));
    String leftChecksum = storedChecksum(left);
    assertNotEquals(plain, leftChecksum);

    Schema other = ontologySchema(SCHEMA_NAME + "_other", TREE);
    loadTree(other, Set.of(PROFILE_B));
    assertNotEquals(leftChecksum, storedChecksum(other));

    Task sameResult = loadTree(left, Set.of(PROFILE_A, "Unrelated"));
    assertTrue(
        sameResult.getSubTasks().stream().allMatch(t -> t.getStatus() == TaskStatus.SKIPPED));
  }

  @Test
  void minusCellLeavesTermOutForListedTagAndLoadsItForOthers() {
    Schema listed = ontologySchema(SCHEMA_NAME + "_minus_listed", MINUS);
    loadTree(listed, Set.of(PROFILE_A));
    assertEquals(Set.of("keep"), termNames(listed.getName(), MINUS));

    Schema unlisted = ontologySchema(SCHEMA_NAME + "_minus_unlisted", MINUS);
    loadTree(unlisted, Set.of(PROFILE_B));
    assertEquals(Set.of("keep", "dropped", "child"), termNames(unlisted.getName(), MINUS));

    Schema noTags = ontologySchema(SCHEMA_NAME + "_minus_notags", MINUS);
    loadTree(noTags, Set.of());
    assertEquals(Set.of("keep", "dropped", "child"), termNames(noTags.getName(), MINUS));
  }

  @Test
  void cellMixingIncludedAndMinusNamesFailsAndNamesTheTerm() {
    Schema schema = ontologySchema(SCHEMA_NAME + "_mixed", MIXED);
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> loadTree(schema, Set.of(PROFILE_B)));
    assertTrue(e.getMessage().contains("bad term"), e.getMessage());
    assertTrue(e.getMessage().contains(MIXED), e.getMessage());
  }

  @Test
  void everyProfileNameInAnOntologyFileIsAProfileTagAndNoneLeavesOutPublicationTag()
      throws Exception {
    Set<String> knownTags = new HashSet<>();
    for (String file : new ResourceListing().retrieve("/_profiles")) {
      if (file.endsWith(".yaml")) {
        knownTags.addAll(
            new SchemaFromProfile("_profiles/" + file).getProfiles().getProfileTagsList());
      }
    }
    List<String> problems = new ArrayList<>();
    int filled = 0;
    for (String file : new ResourceListing().retrieve("/_ontologies")) {
      if (!file.endsWith(".csv") || file.startsWith("_")) {
        continue;
      }
      try (InputStreamReader reader =
          new InputStreamReader(getClass().getResourceAsStream("/_ontologies/" + file))) {
        for (Row row : CsvTableReader.read(reader)) {
          String cell = row.getString(PROFILES);
          if (cell == null) {
            continue;
          }
          filled++;
          List<String> tags = Arrays.stream(cell.split(",")).map(String::trim).toList();
          List<String> names = tags.stream().map(t -> t.replaceFirst("^-", "")).toList();
          boolean leavesOut = tags.get(0).startsWith("-");
          boolean keepsFlat =
              leavesOut
                  ? !tags.contains("-" + DATA_CATALOGUE_FLAT)
                  : tags.contains(DATA_CATALOGUE_FLAT);
          if (!knownTags.containsAll(names) || !keepsFlat) {
            problems.add(file + ": " + row.getString(NAME) + " -> " + cell);
          }
        }
      }
    }
    assertTrue(filled > 0);
    assertEquals(List.of(), problems);
  }

  private Schema ontologySchema(String name, String tableName) {
    Schema schema = database.dropCreateSchema(name);
    schema.create(table(tableName).setTableType(TableType.ONTOLOGIES));
    return schema;
  }

  private Task loadTree(Schema schema, Set<String> profileTags) {
    Task task =
        new ImportOntologiesTask(
            schema,
            new TableStoreForCsvFilesClasspath(TREE_FOLDER),
            TREE_FOLDER,
            SEMANTICS,
            profileTags);
    task.run();
    return task;
  }

  private Set<String> resourceTypeNames(String dataSchemaName) {
    Column type =
        database.getSchema(dataSchemaName).getTable(COLLECTIONS).getMetadata().getColumn(TYPE);
    return termNames(type.getRefSchemaName(), type.getRefTableName());
  }

  private Set<String> termNames(String schemaName, String tableName) {
    Set<String> names = new HashSet<>();
    for (Row row : database.getSchema(schemaName).getTable(tableName).retrieveRows()) {
      names.add(row.getString(NAME));
    }
    return names;
  }

  private Set<String> refSchemasOfOntologyColumns(List<TableMetadata> tables) {
    Set<String> refSchemas = new HashSet<>();
    for (TableMetadata tableMetadata : tables) {
      for (Column column : tableMetadata.getLocalColumns()) {
        if (column.isOntology()) {
          refSchemas.add(column.getRefSchemaName());
        }
      }
    }
    return refSchemas;
  }

  private String storedChecksum(Schema schema) {
    return database
        .getSchema(schema.getName())
        .getTable(TREE)
        .getMetadata()
        .getSetting(CSV_CHECKSUM_SETTING);
  }
}
