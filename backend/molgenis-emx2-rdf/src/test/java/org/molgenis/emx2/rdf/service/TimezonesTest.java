package org.molgenis.emx2.rdf.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.rdf.RdfUtils.SETTING_RDF_CONFIG;

import java.io.IOException;
import java.util.Set;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.base.CoreDatatype;
import org.eclipse.rdf4j.model.util.Values;
import org.eclipse.rdf4j.model.vocabulary.DCTERMS;
import org.junit.jupiter.api.*;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.DefaultTimeZone;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.rdf.InMemoryRDFHandler;
import org.molgenis.emx2.rdf.generators.RdfApiGeneratorFactory;
import org.molgenis.emx2.sql.TestDatabaseFactory;

@DefaultTimeZone("Europe/Helsinki")
class TimezonesTest extends RdfServiceTestRunner {
  private static final String SCHEMA_NAME = TimezonesTest.class.getSimpleName();
  private static final String SCHEMA_NAME_PARENT = SCHEMA_NAME + "_PARENT";
  private static final String SCHEMA_NAME_CHILD = SCHEMA_NAME + "_CHILD";

  // Subjects (rows from Child use the IRI of their root table: Parent)
  private static final IRI EVENT = getIri(SCHEMA_NAME, "Events/id=1");
  private static final IRI CHILD = getIri(SCHEMA_NAME_PARENT, "Parent/id=1");

  static Schema schema;
  static Schema schemaParent;
  static Schema schemaChild;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(
            "Events",
            column("id").setPkey(),
            column("winter").setType(ColumnType.DATETIME).setSemantics("dcterms:created"),
            column("summer").setType(ColumnType.DATETIME).setSemantics("dcterms:modified")));
    schema
        .getTable("Events")
        .insert(row("id", "1", "winter", "2026-01-01T12:34:56", "summer", "2026-07-01T12:34:56"));

    // Cross-schema inheritance
    database.dropSchemaIfExists(SCHEMA_NAME_CHILD);
    schemaParent = database.dropCreateSchema(SCHEMA_NAME_PARENT);
    schemaParent.create(
        table(
            "Parent",
            column("id").setPkey(),
            column("parentTime").setType(ColumnType.DATETIME).setSemantics("dcterms:created")));
    schemaChild = database.dropCreateSchema(SCHEMA_NAME_CHILD);
    schemaChild.create(
        table(
                "Child",
                column("childTime").setType(ColumnType.DATETIME).setSemantics("dcterms:modified"))
            .setImportSchema(SCHEMA_NAME_PARENT)
            .setInheritName("Parent"));
    schemaChild
        .getTable("Child")
        .insert(
            row(
                "id",
                "1",
                "parentTime",
                "2028-01-01T12:34:56",
                "childTime",
                "2029-07-01T12:34:56"));
    schemaParent.getMetadata().setSetting(SETTING_RDF_CONFIG, "timezones: true");
    schemaChild.getMetadata().setSetting(SETTING_RDF_CONFIG, "timezones: false");
  }

  @BeforeEach
  void beforeEach() {
    schema.getMetadata().removeSetting(SETTING_RDF_CONFIG);
  }

  @AfterAll
  static void afterAll() {
    database.dropSchemaIfExists(SCHEMA_NAME);
    database.dropSchemaIfExists(SCHEMA_NAME_CHILD);
    database.dropSchemaIfExists(SCHEMA_NAME_PARENT);
  }

  @Test
  void testTimezonesConfigDefault() throws IOException {
    InMemoryRDFHandler rdf = parseSchemaRdf(RdfApiGeneratorFactory.SEMANTIC, schema);

    assertAll(
        () -> assertDateTime(rdf, EVENT, DCTERMS.CREATED, "2026-01-01T12:34:56"),
        () -> assertDateTime(rdf, EVENT, DCTERMS.MODIFIED, "2026-07-01T12:34:56"));
  }

  @Test
  void testTimezonesConfigTrue() throws IOException {
    schema.getMetadata().setSetting(SETTING_RDF_CONFIG, "timezones: true");
    InMemoryRDFHandler rdf = parseSchemaRdf(RdfApiGeneratorFactory.SEMANTIC, schema);

    assertAll(
        () -> assertDateTime(rdf, EVENT, DCTERMS.CREATED, "2026-01-01T12:34:56+02:00"),
        () -> assertDateTime(rdf, EVENT, DCTERMS.MODIFIED, "2026-07-01T12:34:56+03:00"));
  }

  @Disabled("Follow-up: RootRdfGenerator does not apply the config of each schema yet")
  @Test
  void testRootAppliesConfigPerSchema() throws IOException {}

  /**
   * Even though parent table in different schema says the column should be with timezone, only the
   * current schema's setting is used.
   */
  @Test
  void testInheritedColumnsUseConfigOfRequestedSchema() throws IOException {
    InMemoryRDFHandler rdf = parseSchemaRdf(RdfApiGeneratorFactory.SEMANTIC, schemaChild);

    assertAll(
        () -> assertDateTime(rdf, CHILD, DCTERMS.CREATED, "2028-01-01T12:34:56"),
        () -> assertDateTime(rdf, CHILD, DCTERMS.MODIFIED, "2029-07-01T12:34:56"));
  }

  /** Asserts the exact values for {@code predicate} of {@code subject}. */
  private static void assertDateTime(
      InMemoryRDFHandler rdf, IRI subject, IRI predicate, String dateTime) {
    assertEquals(
        Set.of(Values.literal(dateTime, CoreDatatype.XSD.DATETIME)),
        rdf.getResources().get(subject).get(predicate));
  }
}
