package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.io.ImportOntologiesTask.CSV_CHECKSUM_SETTING;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvFilesClasspath;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestOmitOntologyTags {

  private static final String SCHEMA_NAME = TestOmitOntologyTags.class.getSimpleName();
  private static final String DATA_SCHEMA_A = SCHEMA_NAME + "_a";
  private static final String DATA_SCHEMA_B = SCHEMA_NAME + "_b";
  private static final String NESTED_SCHEMA = SCHEMA_NAME + "_nested";
  private static final String ONTOLOGY_SCHEMA = SCHEMA_NAME + "_ontologies";
  private static final String TREE_SCHEMA = SCHEMA_NAME + "_tree";
  private static final String RNA_PROFILE = "TestOmitOntologyTagsRna.yaml";
  private static final String NONE_PROFILE = "TestOmitOntologyTagsNone.yaml";
  private static final String LIBRARY_SOURCE = "Library source";
  private static final String TRANSCRIPTOMIC = "transcriptomic source";
  private static final String GENOMIC = "genomic source";
  private static final String VIRAL = "viral RNA source";
  private static final String PLAIN_CHECKSUM_PATH = "/_ontologies/Library source.csv";

  private Database database;

  @BeforeEach
  void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    for (String name : List.of(DATA_SCHEMA_A, DATA_SCHEMA_B, NESTED_SCHEMA, ONTOLOGY_SCHEMA)) {
      database.dropSchemaIfExists(name);
    }
  }

  @Test
  void omittedTagLeavesOutTermsWithThatTagOnly() {
    importProfile(DATA_SCHEMA_A, RNA_PROFILE);

    List<String> names = termNames();
    assertFalse(names.contains(TRANSCRIPTOMIC));
    assertTrue(names.contains(GENOMIC));
    assertTrue(names.contains(VIRAL));
  }

  @Test
  void omittedTermCannotBeReferencedButLoadedTermCan() {
    importProfile(DATA_SCHEMA_A, RNA_PROFILE);
    Table sample = database.getSchema(ONTOLOGY_SCHEMA).getTable("Sample");

    assertThrows(
        MolgenisException.class, () -> sample.insert(row("name", "a", "source", TRANSCRIPTOMIC)));
    sample.insert(row("name", "b", "source", GENOMIC));
    assertEquals(1, sample.retrieveRows().size());
  }

  @Test
  void omittingTermOmitsAllTermsBelowIt() {
    Schema schema = createTreeSchema();

    loadTree(schema, Set.of("RNA"));

    assertEquals(List.of("other"), treeNames(schema));
  }

  @Test
  void laterLoadWithOtherOmittedTagAddsTermsOfFirst() {
    Schema schema = createTreeSchema();

    loadTree(schema, Set.of("RNA"));
    loadTree(schema, Set.of("lrGS"));

    assertEquals(Set.of("leaf", "top", "mid", "other"), Set.copyOf(treeNames(schema)));
  }

  @Test
  void laterProfileThatOmitsLessAddsMissingTerms() {
    importProfile(DATA_SCHEMA_A, RNA_PROFILE);
    importProfile(DATA_SCHEMA_B, NONE_PROFILE);

    assertTrue(termNames().contains(TRANSCRIPTOMIC));
  }

  @Test
  void laterProfileThatOmitsMoreRemovesNothingAndSkipsTheTable() {
    importProfile(DATA_SCHEMA_A, NONE_PROFILE);
    importProfile(DATA_SCHEMA_B, RNA_PROFILE);

    assertTrue(termNames().contains(TRANSCRIPTOMIC));
    assertEquals(plainChecksum(), storedChecksum());
  }

  @Test
  void checksumIsPlainUnlessTermsAreOmitted() {
    importProfile(DATA_SCHEMA_A, NONE_PROFILE);
    assertEquals(plainChecksum(), storedChecksum());

    database.dropSchemaIfExists(DATA_SCHEMA_A);
    database.dropSchemaIfExists(ONTOLOGY_SCHEMA);
    importProfile(DATA_SCHEMA_A, RNA_PROFILE);
    assertNotNull(storedChecksum());
    assertNotEquals(plainChecksum(), storedChecksum());
  }

  @Test
  void unknownTagFailsBeforeAnySchemaIsCreatedButKnownTagInOtherOntologyPasses() {
    MolgenisException error =
        assertThrows(
            MolgenisException.class,
            () -> importProfile(DATA_SCHEMA_A, "TestOmitOntologyTagsUnknown.yaml"));
    assertTrue(error.getMessage().contains("TestOmitOntologyTagsUnknown.yaml"));
    assertTrue(error.getMessage().contains("RNAA"));
    assertNull(database.getSchema(DATA_SCHEMA_A));
    assertNull(database.getSchema(NESTED_SCHEMA));
    assertNull(database.getSchema(ONTOLOGY_SCHEMA));

    importProfile(DATA_SCHEMA_A, "TestOmitOntologyTagsCollection.yaml");
    assertNotNull(database.getSchema(DATA_SCHEMA_A));
    assertTrue(termNames().contains(TRANSCRIPTOMIC));
    assertEquals(plainChecksum(), storedChecksum());
  }

  private Schema createTreeSchema() {
    Schema schema = database.dropCreateSchema(TREE_SCHEMA);
    schema.create(table("Tree").setTableType(TableType.ONTOLOGIES));
    return schema;
  }

  private void loadTree(Schema schema, Set<String> omitTags) {
    String folder = "/TestOmitOntologyTagsTree";
    new ImportOntologiesTask(
            schema,
            new TableStoreForCsvFilesClasspath(folder),
            folder,
            "/_ontologies/_semantics.csv",
            omitTags)
        .run();
  }

  private List<String> treeNames(Schema schema) {
    return schema.getTable("Tree").retrieveRows().stream().map(this::name).toList();
  }

  private void importProfile(String schemaName, String profile) {
    new ImportProfileTask(database, schemaName, "test", profile, false).run();
  }

  private List<String> termNames() {
    return database.getSchema(ONTOLOGY_SCHEMA).getTable(LIBRARY_SOURCE).retrieveRows().stream()
        .map(this::name)
        .toList();
  }

  private String name(Row row) {
    return row.getString("name");
  }

  private String storedChecksum() {
    return database
        .getSchema(ONTOLOGY_SCHEMA)
        .getTable(LIBRARY_SOURCE)
        .getMetadata()
        .getSetting(CSV_CHECKSUM_SETTING);
  }

  private String plainChecksum() {
    return ImportOntologiesTask.computeClasspathResourceChecksum(PLAIN_CHECKSUM_PATH);
  }
}
