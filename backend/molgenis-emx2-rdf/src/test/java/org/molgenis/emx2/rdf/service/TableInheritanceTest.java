package org.molgenis.emx2.rdf.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Triple;
import org.eclipse.rdf4j.model.util.Values;
import org.eclipse.rdf4j.model.vocabulary.OWL;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.rdf.InMemoryRDFHandler;
import org.molgenis.emx2.rdf.RdfValidator;

class TableInheritanceTest extends RdfServiceTestRunner {
  static final String SCHEMA_NAME = TableInheritanceTest.class.getSimpleName();
  static final String EXTERNAL_SCHEMA_NAME = SCHEMA_NAME + "_EXTERNAL";

  static Schema tableInherTest;
  static Schema tableInherExtTest;

  private static final Triple INHER_ID1 =
      getTriple(SCHEMA_NAME, "Root/id=1", "Root/column/rootColumn", "id1 data");
  private static final Triple INHER_ID2 =
      getTriple(SCHEMA_NAME, "Root/id=2", "Child/column/childColumn", "id2 data");
  private static final Triple INHER_ID3 =
      getTriple(SCHEMA_NAME, "Root/id=3", "GrandchildTypeA/column/grandchildColumn", "id3 data");
  private static final Triple INHER_ID4 =
      getTriple(SCHEMA_NAME, "Root/id=4", "GrandchildTypeB/column/grandchildColumn", "id4 data");
  private static final Triple INHER_ID4_GRANDPARENT_FIELD =
      getTriple(SCHEMA_NAME, "Root/id=4", "Root/column/rootColumn", "id4 data for rootColumn");
  private static final Triple INHER_ID4_PARENT_FIELD =
      getTriple(SCHEMA_NAME, "Root/id=4", "Child/column/childColumn", "id4 data for childColumn");
  private static final Triple INHER_ID5 =
      getTriple(
          SCHEMA_NAME,
          "Root/id=5",
          EXTERNAL_SCHEMA_NAME,
          "ExternalChild/column/externalChildColumn",
          "id5 data");
  private static final Triple INHER_ID6 =
      getTriple(
          SCHEMA_NAME,
          "Root/id=6",
          EXTERNAL_SCHEMA_NAME,
          "ExternalGrandchild/column/externalGrandchildColumn",
          "id6 data");
  private static final Triple INHER_UNRELATED =
      getTriple(
          EXTERNAL_SCHEMA_NAME,
          "ExternalUnrelated/id=a",
          "ExternalUnrelated/column/externalUnrelatedColumn",
          "unrelated data");

  static Triple getTriple(
      String subjectSchemaName,
      String subjectLocalPart,
      String predicateSchemaName,
      String predicateLocalPart,
      String object) {
    return getTriple(
        getIri(subjectSchemaName, subjectLocalPart),
        getIri(predicateSchemaName, predicateLocalPart),
        Values.literal(object));
  }

  static Triple getTriple(
      String schemaName, String subjectLocalPart, String predicateLocalPart, String object) {
    return getTriple(schemaName, subjectLocalPart, schemaName, predicateLocalPart, object);
  }

  @BeforeAll
  static void beforeAll() {
    database.dropSchemaIfExists(EXTERNAL_SCHEMA_NAME); // must be deleted first

    // Use example from the catalogue schema since this has all the different issues.
    tableInherTest = database.dropCreateSchema(SCHEMA_NAME);
    tableInherTest.create(
        table(
            "Root",
            column("id", ColumnType.STRING).setKey(1),
            column("rootColumn", ColumnType.STRING)));
    tableInherTest.create(table("Child", column("childColumn")).setInheritName("Root"));
    // Same column name but not in shared parent, so test how this is handled.
    tableInherTest.create(
        table("GrandchildTypeA", column("grandchildColumn")).setInheritName("Child"));
    tableInherTest.create(
        table("GrandchildTypeB", column("grandchildColumn")).setInheritName("Child"));
    tableInherTest.getTable("Root").insert(row("id", "1", "rootColumn", "id1 data"));
    tableInherTest.getTable("Child").insert(row("id", "2", "childColumn", "id2 data"));
    tableInherTest
        .getTable("GrandchildTypeA")
        .insert(row("id", "3", "grandchildColumn", "id3 data"));
    tableInherTest
        .getTable("GrandchildTypeB")
        .insert(
            row(
                "id",
                "4",
                "rootColumn",
                "id4 data for rootColumn",
                "childColumn",
                "id4 data for childColumn",
                "grandchildColumn",
                "id4 data"));

    // Test for table that extends table from different schema
    tableInherExtTest = database.createSchema(EXTERNAL_SCHEMA_NAME);
    tableInherExtTest.create(
        table("ExternalChild", column("externalChildColumn"))
            .setImportSchema(tableInherTest.getName())
            .setInheritName("Root"));
    tableInherExtTest.create(
        table("ExternalGrandchild", column("externalGrandchildColumn"))
            .setInheritName("ExternalChild"));
    tableInherExtTest.create(
        table(
            "ExternalUnrelated",
            column("id", ColumnType.STRING).setKey(1),
            column("externalUnrelatedColumn")));
    tableInherExtTest
        .getTable("ExternalChild")
        .insert(row("id", "5", "externalChildColumn", "id5 data"));
    tableInherExtTest
        .getTable("ExternalGrandchild")
        .insert(row("id", "6", "externalGrandchildColumn", "id6 data"));
    tableInherExtTest
        .getTable("ExternalUnrelated")
        .insert(row("id", "a", "externalUnrelatedColumn", "unrelated data"));
  }

  @Test
  void testTableInheritanceAlwaysSamePredicate() throws IOException {
    InMemoryRDFHandler handler = parseRootRdf(List.of(tableInherTest, tableInherExtTest));
    // All should use the same predicate for rootColumn:
    // Root (is root of all inheritance)
    // Child extends Root
    // GrandChildTypeA extends Child
    // GrandChildTypeB extends Child
    // ExternalChild extends Root
    // ExternalGrandchild extends ExternalChild
    assertAll(
        () ->
            assertTrue(
                handler
                    .getResources()
                    .containsKey(Values.iri(getApi(SCHEMA_NAME) + "Root/column/rootColumn")),
                "There should be a predicate for the rootColumn in the Root table"),
        () ->
            assertFalse(
                handler
                    .getResources()
                    .containsKey(Values.iri(getApi(SCHEMA_NAME) + "Child/column/rootColumn")),
                "There should not be a predicate for the rootColumn in the Child table"),
        () ->
            assertFalse(
                handler
                    .getResources()
                    .containsKey(
                        Values.iri(getApi(SCHEMA_NAME) + "GrandchildTypeA/column/rootColumn")),
                "There should not be a predicate for the rootColumn in the GrandchildTypeA table"),
        () ->
            assertFalse(
                handler
                    .getResources()
                    .containsKey(
                        Values.iri(getApi(SCHEMA_NAME) + "GrandchildTypeB/column/rootColumn")),
                "There should not be a predicate for the rootColumn in the GrandchildTypeB table"),
        () ->
            assertFalse(
                handler
                    .getResources()
                    .containsKey(
                        Values.iri(getApi(SCHEMA_NAME) + "ExternalChild/column/rootColumn")),
                "There should not be a predicate for the rootColumn in the ExternalChild table"),
        () ->
            assertFalse(
                handler
                    .getResources()
                    .containsKey(
                        Values.iri(getApi(SCHEMA_NAME) + "ExternalGrandchild/column/rootColumn")),
                "There should not be a predicate for the rootColumn in the ExternalGrandchild table"));
  }

  @Test
  void testTableInheritanceRetrieveData() throws IOException {
    InMemoryRDFHandler handler = parseRootRdf(List.of(tableInherTest));
    new RdfValidator()
        .add(INHER_ID1, true)
        .add(INHER_ID2, true)
        .add(INHER_ID3, true)
        .add(INHER_ID4, true)
        .add(INHER_ID4_PARENT_FIELD, true)
        .add(INHER_ID4_GRANDPARENT_FIELD, true)
        .add(INHER_ID5, false) // different schema
        .add(INHER_ID6, false) // different schema
        .add(INHER_UNRELATED, false) // different schema
        .validate(handler);
  }

  @Test
  void testTableInheritanceRetrieveDataWithTableRoot() throws IOException {
    InMemoryRDFHandler handler = parseTableRdf(tableInherTest, "Root");
    new RdfValidator()
        .add(INHER_ID1, true)
        .add(INHER_ID2, true)
        .add(INHER_ID3, true)
        .add(INHER_ID4, true)
        .add(INHER_ID4_PARENT_FIELD, true)
        .add(INHER_ID4_GRANDPARENT_FIELD, true)
        .add(INHER_ID5, false) // different schema
        .add(INHER_ID6, false) // different schema
        .add(INHER_UNRELATED, false) // different schema
        .validate(handler);
  }

  @Test
  void testTableInheritanceRetrieveDataWithTableChild() throws IOException {
    // All subjects still use Root IRIs but offers a way to "filter out parent triples".
    InMemoryRDFHandler handler = parseTableRdf(tableInherTest, "Child");
    new RdfValidator()
        .add(INHER_ID1, false) // parent of selected table
        .add(INHER_ID2, true)
        .add(INHER_ID3, true) // child
        .add(INHER_ID4, true) // child
        .add(INHER_ID4_PARENT_FIELD, true) // child
        .add(INHER_ID4_GRANDPARENT_FIELD, true) // child
        .add(INHER_ID5, false) // different schema
        .add(INHER_ID6, false) // different schema
        .add(INHER_UNRELATED, false) // different schema
        .validate(handler);
  }

  @Test
  void testTableInheritanceRetrieveDataWithTableGrandchildTypeA() throws IOException {
    // All subjects still use Root IRIs but offers a way to "filter out parent triples".
    InMemoryRDFHandler handler = parseTableRdf(tableInherTest, "GrandchildTypeA");
    new RdfValidator()
        .add(INHER_ID1, false) // grandparent of selected table
        .add(INHER_ID2, false) // parent of selected table
        .add(INHER_ID3, true)
        .add(INHER_ID4, false) // sibling of selected table
        .add(INHER_ID4_PARENT_FIELD, false) // sibling of selected
        .add(INHER_ID4_GRANDPARENT_FIELD, false) // sibling of selected table
        .add(INHER_ID5, false) // different schema
        .add(INHER_ID6, false) // different schema
        .add(INHER_UNRELATED, false) // different schema
        .validate(handler);
  }

  @Test
  void testTableInheritanceRetrieveDataWithTableGrandchildTypeB() throws IOException {
    // All subjects still use Root IRIs but offers a way to "filter out parent triples".
    InMemoryRDFHandler handler = parseTableRdf(tableInherTest, "GrandchildTypeB");
    new RdfValidator()
        .add(INHER_ID1, false) // grandparent of selected table
        .add(INHER_ID2, false) // parent of selected table
        .add(INHER_ID3, false) // sibling of selected table
        .add(INHER_ID4, true)
        .add(INHER_ID4_PARENT_FIELD, true)
        .add(INHER_ID4_GRANDPARENT_FIELD, true)
        .add(INHER_ID5, false) // different schema
        .add(INHER_ID6, false) // different schema
        .add(INHER_UNRELATED, false) // different schema
        .validate(handler);
  }

  @Test
  void testTableInheritanceRetrieveDataWithRowId() throws IOException {
    InMemoryRDFHandler handler = parseRowRdf(tableInherTest, "Root", "id=4");
    new RdfValidator()
        .add(INHER_ID1, false) // not selected
        .add(INHER_ID2, false) // not selected
        .add(INHER_ID3, false) // not selected
        .add(INHER_ID4, true)
        .add(INHER_ID4_PARENT_FIELD, true)
        .add(INHER_ID4_GRANDPARENT_FIELD, true)
        .add(INHER_ID5, false) // not selected
        .add(INHER_ID6, false) // not selected
        .add(INHER_UNRELATED, false) // not selected
        .validate(handler);
  }

  @Test
  void testTableInheritanceExternalSchemaRetrieveData() throws IOException {
    InMemoryRDFHandler handler = parseRootRdf(List.of(tableInherExtTest));
    new RdfValidator()
        .add(INHER_ID1, false) // different schema
        .add(INHER_ID2, false) // different schema
        .add(INHER_ID3, false) // different schema
        .add(INHER_ID4, false) // different schema
        .add(INHER_ID4_PARENT_FIELD, false) // different schema
        .add(INHER_ID4_GRANDPARENT_FIELD, false) // different schema
        .add(INHER_ID5, true)
        .add(INHER_ID6, true)
        .add(INHER_UNRELATED, true)
        .validate(handler);
  }

  @Test
  void testTableInheritanceExternalSchemaDataWithTableExternalChild() throws IOException {
    // Note that even though the subject has an ID IRI based on table Root, this table is not part
    // of the selected scheme so this table cannot be selected:
    // `tableInherExtTest.getTable("Root")` == `null`
    InMemoryRDFHandler handler = parseTableRdf(tableInherExtTest, "ExternalChild");
    new RdfValidator()
        .add(INHER_ID1, false) // different schema
        .add(INHER_ID2, false) // different schema
        .add(INHER_ID3, false) // different schema
        .add(INHER_ID4, false) // different schema
        .add(INHER_ID4_PARENT_FIELD, false) // different schema
        .add(INHER_ID4_GRANDPARENT_FIELD, false) // different schema
        .add(INHER_ID5, true)
        .add(INHER_ID6, true)
        .add(INHER_UNRELATED, false) // not part of inheritance
        .validate(handler);
  }

  @Test
  void testTableInheritanceExternalSchemaDataWithRowId() throws IOException {
    // Note that even though the subject has an ID IRI based on table Root, this table is not part
    // of the selected scheme so this table cannot be selected:
    // `tableInherExtTest.getTable("Root")` == `null`
    InMemoryRDFHandler handler = parseRowRdf(tableInherExtTest, "ExternalChild", "id=5");
    new RdfValidator()
        .add(INHER_ID1, false) // not selected
        .add(INHER_ID2, false) // not selected
        .add(INHER_ID3, false) // not selected
        .add(INHER_ID4, false) // not selected
        .add(INHER_ID4_PARENT_FIELD, false) // not selected
        .add(INHER_ID4_GRANDPARENT_FIELD, false) // not selected
        .add(INHER_ID5, true)
        .add(INHER_ID6, false) // not selected
        .add(INHER_UNRELATED, false) // not selected
        .validate(handler);
  }

  @Test
  void testTableInheritanceRetrieveDataMultiSchema() throws IOException {
    InMemoryRDFHandler handler = parseRootRdf(List.of(tableInherTest, tableInherExtTest));
    new RdfValidator()
        .add(INHER_ID1, true)
        .add(INHER_ID2, true)
        .add(INHER_ID3, true)
        .add(INHER_ID4, true)
        .add(INHER_ID4_PARENT_FIELD, true)
        .add(INHER_ID4_GRANDPARENT_FIELD, true)
        .add(INHER_ID5, true)
        .add(INHER_ID6, true)
        .add(INHER_UNRELATED, true)
        .validate(handler);
  }

  @Nested
  class DiamondTableInheritanceTest {
    private static final String DIAMOND = SCHEMA_NAME + "_DIAMOND";
    private static final String DIAMOND_EXTERNAL = DIAMOND + "_EXTERNAL";

    private static Schema diamond;
    private static Schema diamondExternal;

    @BeforeAll
    static void beforeAll() {
      database.dropSchemaIfExists(DIAMOND_EXTERNAL); // must be deleted first
      diamond = database.dropCreateSchema(DIAMOND);
      diamond.create(table("Root", column("id", ColumnType.STRING).setKey(1)));
      diamond.create(table("Left", column("leftColumn")).setInheritName("Root"));
      diamond.create(table("Right", column("rightColumn")).setInheritName("Root"));
      diamond.create(table("Bottom", column("bottomColumn")).setInheritNames("Left", "Right"));
      diamond.getTable("Bottom").insert(row("id", "1", "bottomColumn", "bottom data"));

      diamondExternal = database.createSchema(DIAMOND_EXTERNAL);
      diamondExternal.create(
          table("ExternalBottom", column("externalColumn"))
              .setImportSchema(DIAMOND)
              .setInheritNames("Left", "Right"));
    }

    @Test
    void tableIsSubClassOfEachParent() throws IOException {
      InMemoryRDFHandler handler = parseTableRdf(diamond, "Bottom");
      new RdfValidator()
          .add(getIri(DIAMOND, "Bottom"), RDFS.SUBCLASSOF, getIri(DIAMOND, "Left"), true)
          .add(getIri(DIAMOND, "Bottom"), RDFS.SUBCLASSOF, getIri(DIAMOND, "Right"), true)
          .add(getIri(DIAMOND, "Bottom"), RDFS.SUBCLASSOF, OWL.THING, false)
          .validate(handler);
    }

    @Test
    void selectingSecondParentIncludesDiamondChild() throws IOException {
      InMemoryRDFHandler handler = parseTableRdf(diamond, "Right");
      new RdfValidator()
          .add(getTriple(DIAMOND, "Root/id=1", "Bottom/column/bottomColumn", "bottom data"), true)
          .validate(handler);
    }

    @Test
    void selectingChildDescribesAncestorsThroughBothParents() throws IOException {
      validateAncestorColumnsDescribed(parseTableRdf(diamond, "Bottom"));
    }

    @Test
    void selectingChildDescribesAncestorsInAnotherSchema() throws IOException {
      validateAncestorColumnsDescribed(parseTableRdf(diamondExternal, "ExternalBottom"));
    }

    private void validateAncestorColumnsDescribed(InMemoryRDFHandler handler) {
      new RdfValidator()
          .add(getIri(DIAMOND, "Left/column/leftColumn"), RDF.TYPE, OWL.DATATYPEPROPERTY, true)
          .add(getIri(DIAMOND, "Right/column/rightColumn"), RDF.TYPE, OWL.DATATYPEPROPERTY, true)
          .validate(handler);
    }
  }

  @Nested
  class ChainLeavingSchemaTest {
    private static final String CHAIN = SCHEMA_NAME + "_CHAIN";
    private static final String CHAIN_EXTERNAL = CHAIN + "_EXTERNAL";

    private static Schema chain;

    @BeforeAll
    static void beforeAll() {
      // the schemas depend on each other, so Leaf has to go before either can be dropped
      Schema previous = database.getSchema(CHAIN);
      if (previous != null && previous.getTable("Leaf") != null) {
        previous.getTable("Leaf").getMetadata().drop();
      }
      database.dropSchemaIfExists(CHAIN_EXTERNAL);
      chain = database.dropCreateSchema(CHAIN);
      Schema external = database.createSchema(CHAIN_EXTERNAL);
      chain.create(table("Base", column("id", ColumnType.STRING).setKey(1)));
      external.create(
          table("Mid", column("midColumn")).setImportSchema(CHAIN).setInheritName("Base"));
      chain.create(
          table("Leaf", column("leafColumn"))
              .setImportSchema(CHAIN_EXTERNAL)
              .setInheritName("Mid"));
      external.getTable("Mid").insert(row("id", "1", "midColumn", "mid data"));
    }

    @Test
    void selectingBaseIncludesTheParentInAnotherSchema() throws IOException {
      InMemoryRDFHandler handler = parseTableRdf(database.getSchema(CHAIN), "Base");
      new RdfValidator()
          .add(getIri(CHAIN_EXTERNAL, "Mid/column/midColumn"), RDF.TYPE, OWL.DATATYPEPROPERTY, true)
          .add(
              getTriple(CHAIN, "Base/id=1", CHAIN_EXTERNAL, "Mid/column/midColumn", "mid data"),
              true)
          .validate(handler);
    }
  }

  @Nested
  class Emx2TableInheritanceTest {
    private static final String EMX2_IRI_PATH = "/column/";
    private static final String TABLECLASS_PATH = EMX2_IRI_PATH + MG_TABLECLASS;

    // Tests should not modify the data!
    private static InMemoryRDFHandler rootRdf;
    private static InMemoryRDFHandler childRdf;
    private static InMemoryRDFHandler grandChildTypeARdf;
    private static InMemoryRDFHandler grandChildTypeBRdf;
    private static InMemoryRDFHandler externalChildRdf;
    private static InMemoryRDFHandler externalGrandChildRdf;
    private static InMemoryRDFHandler rowIdRdf;

    @BeforeAll
    static void beforeAll() throws IOException {
      rootRdf = parseTableRdf(tableInherTest, "Root");
      childRdf = parseTableRdf(tableInherTest, "Child");
      grandChildTypeARdf = parseTableRdf(tableInherTest, "GrandchildTypeA");
      grandChildTypeBRdf = parseTableRdf(tableInherTest, "GrandchildTypeB");
      externalChildRdf = parseTableRdf(tableInherExtTest, "ExternalChild");
      externalGrandChildRdf = parseTableRdf(tableInherExtTest, "ExternalGrandchild");
      rowIdRdf = parseRowRdf(tableInherTest, "Root", "id=4");
    }

    @Test
    void testPresenceEmx2Columns_root() {
      validateEmx2ColumnRdfPresence(rootRdf, true, true, true, false, false);
    }

    @Test
    void testPresenceEmx2Columns_child() {
      validateEmx2ColumnRdfPresence(childRdf, true, true, true, false, false);
    }

    @Test
    void testPresenceEmx2Columns_grandChildTypeA() {
      validateEmx2ColumnRdfPresence(grandChildTypeARdf, true, true, false, false, false);
    }

    @Test
    void testPresenceEmx2Columns_grandChildTypeB() {
      validateEmx2ColumnRdfPresence(grandChildTypeBRdf, true, false, true, false, false);
    }

    @Test
    void testPresenceEmx2Columns_externalChild() {
      validateEmx2ColumnRdfPresence(externalChildRdf, false, false, false, true, true);
    }

    @Test
    void testPresenceEmx2Columns_externalGrandChild() {
      validateEmx2ColumnRdfPresence(externalGrandChildRdf, false, false, false, true, true);
    }

    @Test
    void testPresenceEmx2Columns_rowId() {
      validateEmx2ColumnRdfPresence(rowIdRdf, true, true, true, false, false);
    }

    void validateEmx2ColumnRdfPresence(
        InMemoryRDFHandler handler,
        boolean child,
        boolean grandChildTypeA,
        boolean grandChildTypeB,
        boolean externalChild,
        boolean externalGrandChild) {
      new RdfValidator()
          // Root should always be present (used for primary key)
          .add(getIri(SCHEMA_NAME, "Root/column/rootColumn"), RDF.TYPE, OWL.DATATYPEPROPERTY, true)
          .add(
              getIri(SCHEMA_NAME, "Child/column/childColumn"),
              RDF.TYPE,
              OWL.DATATYPEPROPERTY,
              child)
          .add(
              getIri(SCHEMA_NAME, "GrandchildTypeA/column/grandchildColumn"),
              RDF.TYPE,
              OWL.DATATYPEPROPERTY,
              grandChildTypeA)
          .add(
              getIri(SCHEMA_NAME, "GrandchildTypeB/column/grandchildColumn"),
              RDF.TYPE,
              OWL.DATATYPEPROPERTY,
              grandChildTypeB)
          .add(
              getIri(EXTERNAL_SCHEMA_NAME, "ExternalChild/column/externalChildColumn"),
              RDF.TYPE,
              OWL.DATATYPEPROPERTY,
              externalChild)
          .add(
              getIri(EXTERNAL_SCHEMA_NAME, "ExternalGrandchild/column/externalGrandchildColumn"),
              RDF.TYPE,
              OWL.DATATYPEPROPERTY,
              externalGrandChild)
          .validate(handler);
    }

    @Test
    void testEmx2SubjectPresentForEmx2Predicates_root() {
      validateSubjectPresentForEachEmx2Predicate(rootRdf);
    }

    @Test
    void testEmx2SubjectPresentForEmx2Predicates_child() {
      validateSubjectPresentForEachEmx2Predicate(childRdf);
    }

    @Test
    void testEmx2SubjectPresentForEmx2Predicates_grandChildTypeA() {
      validateSubjectPresentForEachEmx2Predicate(grandChildTypeARdf);
    }

    @Test
    void testEmx2SubjectPresentForEmx2Predicates_grandChildTypeB() {
      validateSubjectPresentForEachEmx2Predicate(grandChildTypeBRdf);
    }

    @Test
    void testEmx2SubjectPresentForEmx2Predicates_externalChild() {
      validateSubjectPresentForEachEmx2Predicate(externalChildRdf);
    }

    @Test
    void testEmx2SubjectPresentForEmx2Predicates_externalGrandChild() {
      validateSubjectPresentForEachEmx2Predicate(externalGrandChildRdf);
    }

    @Test
    void testEmx2SubjectPresentForEmx2Predicates_rowId() {
      validateSubjectPresentForEachEmx2Predicate(rowIdRdf);
    }

    void validateSubjectPresentForEachEmx2Predicate(InMemoryRDFHandler handler) {
      // We currently do not check whether a column is described (based on if it has non-empty
      // values), only whether according to the table it will be described IF data is present.
      Set<String> emx2Predicates = getEmx2Predicates(handler);
      Set<String> emx2Subjects = getEmx2ColumnSubjects(handler);

      emx2Predicates.removeAll(emx2Subjects);
      assertTrue(
          emx2Predicates.isEmpty(),
          "Some predicates are missing a subject describing them: " + emx2Predicates);
    }

    @Test
    void testTableClassColumnPresentInSchema() {
      // Precondition: Ensures the mg_tableclass tests are not trivially passing.
      assertNotNull(tableInherTest.getTable("Root").getMetadata().getLocalColumn(MG_TABLECLASS));
      assertNotNull(tableInherTest.getTable("Child").getMetadata().getColumn(MG_TABLECLASS));
      assertNotNull(
          tableInherExtTest.getTable("ExternalChild").getMetadata().getColumn(MG_TABLECLASS));
    }

    @Test
    void testTableClassNotPresent_root() {
      validateNoTableClass(rootRdf);
    }

    @Test
    void testTableClassNotPresent_child() {
      validateNoTableClass(childRdf);
    }

    @Test
    void testTableClassNotPresent_grandChildTypeA() {
      validateNoTableClass(grandChildTypeARdf);
    }

    @Test
    void testTableClassNotPresent_grandChildTypeB() {
      validateNoTableClass(grandChildTypeBRdf);
    }

    @Test
    void testTableClassNotPresent_externalChild() {
      validateNoTableClass(externalChildRdf);
    }

    @Test
    void testTableClassNotPresent_externalGrandChild() {
      validateNoTableClass(externalGrandChildRdf);
    }

    @Test
    void testTableClassNotPresent_rowId() {
      validateNoTableClass(rowIdRdf);
    }

    void validateNoTableClass(InMemoryRDFHandler handler) {
      getEmx2ColumnSubjects(handler).forEach(this::failOnTableClass);
      getEmx2Predicates(handler).forEach(this::failOnTableClass);
    }

    void failOnTableClass(String iri) {
      if (iri.contains(TABLECLASS_PATH)) {
        fail("Table class was found: " + iri);
      }
    }

    private Set<String> getEmx2Predicates(InMemoryRDFHandler handler) {
      return handler.getResources().values().stream()
          .flatMap(predicatesMap -> predicatesMap.keySet().stream())
          .map(IRI::stringValue)
          .filter(predicate -> predicate.contains(EMX2_IRI_PATH))
          .collect(Collectors.toSet());
    }

    private Set<String> getEmx2ColumnSubjects(InMemoryRDFHandler handler) {
      return handler.getResources().keySet().stream()
          .map(Resource::stringValue)
          .filter(subject -> subject.contains(EMX2_IRI_PATH))
          .collect(Collectors.toSet());
    }
  }
}
