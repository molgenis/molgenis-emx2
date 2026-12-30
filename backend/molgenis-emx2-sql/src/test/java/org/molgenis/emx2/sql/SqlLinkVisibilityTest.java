package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.Constants.TEXT_SEARCH_COLUMN_NAME;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.BETWEEN;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Operator.LIKE;
import static org.molgenis.emx2.Operator.TEXT_SEARCH;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;

/**
 * Person ann has variant v1. A finding has a person in its key, and a report points to it. The key
 * of a carrier is only a person, and a letter points to it. The studies are in another schema than
 * their people.
 */
class SqlLinkVisibilityTest {

  private static final String SCHEMA_NAME = SqlLinkVisibilityTest.class.getSimpleName();
  private static final String TERMS_SCHEMA = SCHEMA_NAME + "_terms";
  private static final String PEOPLE = "People";
  private static final String VARIANTS = "Variants";
  private static final String FINDINGS = "Findings";
  private static final String REPORTS = "Reports";
  private static final String KINDS = "Kinds";
  private static final String ID = "id";
  private static final String NR = "nr";
  private static final String SEX = "sex";
  private static final String POSITION = "position";
  private static final String CARRIERS = "carriers";
  private static final String FIRST_CARRIER = "first carrier";
  private static final String KIND = "kind";
  private static final String PERSON = "person";
  private static final String FINDING = "finding";
  private static final String FINDINGS_FIELD = "findings";
  private static final String VARIANT = "variant";
  private static final String VARIANTS_FIELD = "variants";
  private static final String VIEWER = "Viewer";
  private static final String NO_ROLE = "None";
  private static final String STUDY_SCHEMA = SCHEMA_NAME + "_study";
  private static final String STUDIES = "Studies";
  private static final String STUDY_VIEWER = "StudyViewer";
  private static final String CARRIER = "carrier";
  private static final String LETTERS = "Letters";
  private static final String NOTE = "note";
  private static final String ONLY_VARIANTS = "OnlyVariants";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(STUDY_SCHEMA);
    database.dropSchemaIfExists(SCHEMA_NAME);
    Schema terms = database.dropCreateSchema(TERMS_SCHEMA);
    terms.create(table(KINDS).setTableType(TableType.ONTOLOGIES));
    terms.getTable(KINDS).insert(row("name", "deletion"));
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(PEOPLE, column(ID).setPkey(), column(SEX)),
        table(
            VARIANTS,
            column(ID).setPkey(),
            column(POSITION).setType(INT),
            column(KIND).setType(ONTOLOGY).setRefSchemaName(TERMS_SCHEMA).setRefTable(KINDS),
            column(FIRST_CARRIER).setType(REF).setRefTable(PEOPLE),
            column(CARRIERS).setType(REF_ARRAY).setRefTable(PEOPLE)),
        table(
            FINDINGS,
            column(PERSON).setType(REF).setRefTable(PEOPLE).setPkey(),
            column(NR).setType(INT).setPkey(),
            column(VARIANT).setType(REF).setRefTable(VARIANTS)),
        table(REPORTS, column(ID).setPkey(), column(FINDING).setType(REF).setRefTable(FINDINGS)),
        table("Carriers", column(PERSON).setType(REF).setRefTable(PEOPLE).setPkey(), column(NOTE)),
        table(LETTERS, column(ID).setPkey(), column(CARRIER).setType(REF).setRefTable("Carriers")));
    schema
        .getTable(VARIANTS)
        .getMetadata()
        .add(column(FINDINGS_FIELD).setType(REFBACK).setRefTable(FINDINGS).setRefBack(VARIANT));
    schema
        .getTable(PEOPLE)
        .getMetadata()
        .add(
            column(VARIANTS_FIELD).setType(REFBACK).setRefTable(VARIANTS).setRefBack(CARRIERS),
            column(FINDINGS_FIELD).setType(REFBACK).setRefTable(FINDINGS).setRefBack(PERSON));
    schema.getTable(PEOPLE).insert(row(ID, "ann", SEX, "f"), row(ID, "bob", SEX, "m"));
    schema
        .getTable(VARIANTS)
        .insert(
            row(ID, "v1", POSITION, 100, KIND, "deletion", FIRST_CARRIER, "ann", CARRIERS, "ann"),
            row(ID, "v2", POSITION, 200));
    schema.getTable(FINDINGS).insert(row(PERSON, "ann", NR, 1, VARIANT, "v1"));
    schema
        .getTable(REPORTS)
        .insert(row(ID, "r1", "finding.person", "ann", "finding.nr", 1), row(ID, "r2"));
    schema.getTable("Carriers").insert(row(PERSON, "ann", NOTE, "x"));
    schema.getTable(LETTERS).insert(row(ID, "l1", CARRIER, "ann"));
    schema.createRole("Reader");
    for (String readable : List.of(VARIANTS, FINDINGS, REPORTS, "Carriers", LETTERS)) {
      schema.grant("Reader", new TablePermission(readable).select(true));
    }
    for (String role : List.of("Count", "Aggregator", "Range", "Exists")) {
      addMember(schema, role, "Reader", role);
    }
    addMember(schema, NO_ROLE, "Reader");
    addMember(schema, VIEWER, VIEWER);
    addMember(terms, VIEWER, VIEWER);
    schema.createRole("VariantReader");
    schema.grant("VariantReader", new TablePermission(VARIANTS).select(true));
    addMember(schema, ONLY_VARIANTS, "VariantReader", "Count");
    createStudies(schema);
  }

  private static void createStudies(Schema people) {
    Schema schema = database.dropCreateSchema(STUDY_SCHEMA);
    schema.create(
        table(
            STUDIES,
            column(ID).setPkey(),
            column(PERSON).setType(REF).setRefSchemaName(SCHEMA_NAME).setRefTable(PEOPLE)));
    schema.getTable(STUDIES).insert(row(ID, "s1", PERSON, "ann"));
    addMember(schema, STUDY_VIEWER, VIEWER);
    addMember(people, STUDY_VIEWER, "Count");
  }

  private static void addMember(Schema schema, String name, String... roles) {
    Username user = user(name);
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    for (String role : roles) {
      schema.addMember(user, role);
    }
  }

  private static Username user(String name) {
    return new Username(SCHEMA_NAME + "_" + name);
  }

  @ParameterizedTest
  @ValueSource(strings = {NO_ROLE, "Exists", "Range", "Aggregator", "Count"})
  void withoutViewerOnTheLinkedTable_rowsHaveNoKeyOfIt(String role) {
    for (String table : List.of(VARIANTS, FINDINGS, REPORTS, LETTERS)) {
      for (Row found : as(role, schema -> schema.getTable(table).retrieveRows())) {
        assertFalse(found.toString().contains("ann"), found.toString());
      }
      List<Row> streamed = new ArrayList<>();
      as(role, schema -> streamAll(schema, table, streamed));
      assertFalse(streamed.toString().contains("ann"), streamed.toString());
      String json = as(role, schema -> schema.query(table).retrieveJSON());
      assertFalse(json.contains("ann"), json);
    }
    List<Row> variants = as(role, schema -> schema.getTable(VARIANTS).retrieveRows());
    assertEquals(List.of(100, 200), variants.stream().map(r -> r.getInteger(POSITION)).toList());
  }

  @ParameterizedTest
  @ValueSource(strings = {NO_ROLE, "Exists", "Range", "Aggregator", "Count"})
  void withoutViewerOnTheLinkedTable_aQueryThatNamesTheLinkIsRefused(String role) {
    for (String link : List.of(FIRST_CARRIER, CARRIERS, FINDINGS_FIELD)) {
      assertRefused(role, schema -> schema.getTable(VARIANTS).select(s(link)).retrieveRows());
    }
    assertRefused(role, schema -> schema.getTable(REPORTS).select(s(FINDING)).retrieveRows());
    for (String link : List.of(FIRST_CARRIER, CARRIERS)) {
      assertRefused(role, schema -> schema.query(VARIANTS, s(link, s(ID))).retrieveJSON());
    }
    assertRefused(
        role, schema -> schema.query(REPORTS, s(FINDING, s(PERSON, s(ID)))).retrieveJSON());
    assertRefused(role, schema -> schema.query(REPORTS, s("finding.person")).retrieveJSON());
    SelectColumn searchText = s(TEXT_SEARCH_COLUMN_NAME);
    assertRefused(role, schema -> schema.query(VARIANTS, searchText).retrieveJSON());
    assertRefused(role, schema -> schema.getTable(VARIANTS).select(searchText).retrieveRows());
  }

  @ParameterizedTest
  @ValueSource(strings = {NO_ROLE, "Exists", "Range", "Aggregator", "Count"})
  void withoutViewerOnTheLinkedTable_noAggregateShowsItsKey(String role) {
    for (String aggregate : List.of("max", "min")) {
      for (String stored : List.of(FIRST_CARRIER, TEXT_SEARCH_COLUMN_NAME)) {
        assertRefused(
            role, schema -> schema.query("Variants_agg", s(aggregate, s(stored))).retrieveJSON());
      }
    }
    MolgenisException refused =
        assertThrows(
            MolgenisException.class,
            () ->
                as(
                    role,
                    schema ->
                        schema
                            .groupBy(REPORTS)
                            .select(s("_count"), s(FINDING, s(PERSON, s(ID))))
                            .retrieveJSON()));
    assertTrue(refused.getMessage().contains("on table 'People'"), refused.getMessage());
    assertRefused(role, schema -> schema.query(REPORTS, s("finding.person_agg")).retrieveJSON());
    SelectColumn searchText = s(TEXT_SEARCH_COLUMN_NAME + "_agg");
    assertRefused(role, schema -> schema.query(VARIANTS, searchText).retrieveJSON());
  }

  @ParameterizedTest
  @ValueSource(strings = {NO_ROLE, "Exists", "Range", "Aggregator", "Count"})
  void withoutViewerOnTheLinkedTable_noFilterGoesThroughTheLink(String role) {
    for (String link : List.of(FIRST_CARRIER, CARRIERS)) {
      for (Filter filter :
          List.of(
              f(link, EQUALS, "ann"),
              f(link, IS_NULL, false),
              f(link, f(ID, EQUALS, "ann")),
              f(link, f(SEX, EQUALS, "f")),
              or(f(ID, EQUALS, "v2"), f(link, f(ID, EQUALS, "ann"))))) {
        assertFilterRefused(role, VARIANTS, filter);
      }
    }
    assertFilterRefused(role, VARIANTS, f(FINDINGS_FIELD, IS_NULL, false));
    assertFilterRefused(role, VARIANTS, f(FINDINGS_FIELD, f(PERSON, f(ID, EQUALS, "ann"))));
    assertFilterRefused(role, REPORTS, f(FINDING, f(PERSON, f(ID, EQUALS, "ann"))));
    assertFilterRefused(role, REPORTS, f("finding.person", EQUALS, "ann"));
    assertFilterRefused(role, REPORTS, f(FINDING, IS_NULL, false));
    assertFilterRefused(role, VARIANTS, f(TEXT_SEARCH_COLUMN_NAME, LIKE, "ann"));
    Filter onTheKeyAndTheNote = f(CARRIER, EQUALS, "ann");
    onTheKeyAndTheNote.addSubfilters(f(NOTE, EQUALS, "x"));
    assertFilterRefused(role, LETTERS, onTheKeyAndTheNote);
    assertEquals(List.of("r1"), idsInEachWay(role, REPORTS, f(FINDING, f(NR, EQUALS, 1))));
  }

  @ParameterizedTest
  @ValueSource(strings = {NO_ROLE, "Exists", "Range", "Aggregator", "Count"})
  void withoutViewerOnTheLinkedTable_aSearchFindsTheOtherColumnsOnly(String role) {
    assertEquals(List.of(), found(role, "ann"));
    assertEquals(List.of("v1"), found(role, "v1"));
    assertEquals(List.of("v2"), found(role, "200"));
    assertEquals(List.of(), jsonIds(role, VARIANTS, f(ID, TEXT_SEARCH, "ann")));
    assertEquals(List.of("v1"), jsonIds(role, VARIANTS, f(ID, TEXT_SEARCH, "v1")));
    String groupBy = as(role, schema -> groupByOfFound(schema, "ann"));
    assertFalse(groupBy.contains("100"), groupBy);
  }

  @Test
  void anOntologyWithoutARoleInItsSchema_isHiddenAsAnyOtherLink() {
    Row variant = as("Count", schema -> schema.getTable(VARIANTS).retrieveRows()).getFirst();
    assertFalse(variant.toString().contains("deletion"), variant.toString());
    assertFilterRefused("Count", VARIANTS, f(KIND, EQUALS, "deletion"));
    assertEquals(List.of(), found("Count", "deletion"));
  }

  @Test
  void theRoleInTheSchemaOfTheLinkedTableCounts() {
    try {
      database.setActiveUser(user(STUDY_VIEWER));
      Schema studies = database.getSchema(STUDY_SCHEMA);
      Row study = studies.getTable(STUDIES).retrieveRows().getFirst();
      assertEquals("s1", study.getString(ID));
      assertFalse(study.toString().contains("ann"), study.toString());
      for (Query query :
          List.of(
              studies.query(STUDIES, s(PERSON, s(ID))),
              studies.query(STUDIES, s(PERSON, s(SEX))),
              studies.query(STUDIES, s(ID)).where(f(PERSON, EQUALS, "ann")),
              studies.query(STUDIES, s(ID)).where(f(PERSON, f(SEX, EQUALS, "f"))))) {
        MolgenisException refused = assertThrows(MolgenisException.class, query::retrieveJSON);
        assertTrue(refused.getMessage().contains("VIEWER"), refused.getMessage());
      }
      assertEquals(List.of(), idsIn(studies.query(STUDIES, s(ID)).search("ann").retrieveJSON()));
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void aGroupedCount_countsPeopleInARegion_withViewerOnVariantsOnly() {
    Filter inRegion = f(FINDINGS_FIELD, f(VARIANT, f(POSITION, BETWEEN, 50, 150)));
    String count = as(ONLY_VARIANTS, schema -> groupBy(schema, PEOPLE, "_count", inRegion));
    assertTrue(count.contains("\"_count\":1}"), count);
  }

  @Test
  void aViewerOfAllTables_seesFiltersAndFindsEachKey() {
    Row variant = as(VIEWER, schema -> schema.getTable(VARIANTS).retrieveRows()).getFirst();
    assertEquals("ann", variant.getString(FIRST_CARRIER));
    assertEquals("ann", variant.getString(CARRIERS));
    assertEquals("deletion", variant.getString(KIND));
    Row report = as(VIEWER, schema -> schema.getTable(REPORTS).retrieveRows()).getFirst();
    assertEquals("ann", report.getString("finding.person"));
    for (String link : List.of(FIRST_CARRIER, CARRIERS)) {
      assertEquals(List.of("v1"), idsInEachWay(VIEWER, VARIANTS, f(link, EQUALS, "ann")));
      assertEquals(List.of("v1"), idsInEachWay(VIEWER, VARIANTS, f(link, f(ID, EQUALS, "ann"))));
    }
    assertEquals(List.of("v1"), found(VIEWER, "ann"));
    assertEquals(List.of("v1"), found(VIEWER, "deletion"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Exists", "Range", "Aggregator", "Count"})
  void aGroupedCountRefusesAFilterOnTheKey_andCountsThroughTheLink(String role) {
    for (Filter filter :
        List.of(
            f(CARRIERS, EQUALS, "ann"),
            f(CARRIERS, f(ID, EQUALS, "ann")),
            f(FIRST_CARRIER, f(ID, EQUALS, "ann")),
            f(TEXT_SEARCH_COLUMN_NAME, LIKE, "ann"))) {
      assertRefused(role, schema -> groupBy(schema, VARIANTS, "_exists", filter));
    }
    assertRefused(
        role, schema -> groupBy(schema, REPORTS, "_exists", f(FINDING, f(PERSON, EQUALS, "ann"))));
    Filter inRegion = f(VARIANTS_FIELD, f(POSITION, BETWEEN, 50, 150));
    String exists = as(role, schema -> groupBy(schema, PEOPLE, "_exists", inRegion));
    assertTrue(exists.contains("true"), exists);
    if (!"Exists".equals(role)) {
      String count = as(role, schema -> groupBy(schema, PEOPLE, "_count", inRegion));
      assertTrue(count.contains("Count".equals(role) ? "1}" : "10}"), count);
    }
  }

  private static String groupBy(Schema schema, String table, String field, Filter filter) {
    return schema.groupBy(table).select(s(field)).where(filter).retrieveJSON().replace(" ", "");
  }

  private static String groupByOfFound(Schema schema, String term) {
    return schema.groupBy(VARIANTS).select(s("_exists"), s(POSITION)).search(term).retrieveJSON();
  }

  private static List<String> found(String user, String term) {
    List<String> ids =
        as(
            user,
            schema -> ids(schema.getTable(VARIANTS).select(s(ID)).search(term).retrieveRows()));
    String json = as(user, schema -> schema.query(VARIANTS, s(ID)).search(term).retrieveJSON());
    assertEquals(ids, idsIn(json));
    assertEquals(ids, idsInEachWay(user, VARIANTS, f(TEXT_SEARCH, term)));
    return ids;
  }

  private static void assertFilterRefused(String user, String table, Filter filter) {
    assertRefused(user, schema -> schema.query(table, s(ID)).where(filter).retrieveJSON());
    assertRefused(
        user, schema -> schema.getTable(table).select(s(ID)).where(filter).retrieveRows());
  }

  private static void assertRefused(String user, Function<Schema, Object> query) {
    MolgenisException exception = assertThrows(MolgenisException.class, () -> as(user, query));
    assertTrue(exception.getMessage().contains("VIEWER"), exception.getMessage());
  }

  private static List<String> idsInEachWay(String user, String table, Filter filter) {
    List<String> ids =
        as(user, schema -> ids(schema.getTable(table).select(s(ID)).where(filter).retrieveRows()));
    assertEquals(ids, jsonIds(user, table, filter));
    return ids;
  }

  private static List<String> jsonIds(String user, String table, Filter filter) {
    return idsIn(as(user, schema -> schema.query(table, s(ID)).where(filter).retrieveJSON()));
  }

  private static List<String> idsIn(String json) {
    return Pattern.compile("\"id\": *\"(\\w+)\"")
        .matcher(json)
        .results()
        .map(match -> match.group(1))
        .toList();
  }

  private static List<String> ids(List<Row> rows) {
    return rows.stream().map(found -> found.getString(ID)).toList();
  }

  private static Object streamAll(Schema schema, String table, List<Row> target) {
    schema.getTable(table).query().streamRows(target::add);
    return target;
  }

  private static <T> T as(String user, Function<Schema, T> query) {
    try {
      database.setActiveUser(user(user));
      return query.apply(database.getSchema(SCHEMA_NAME));
    } finally {
      database.becomeAdmin();
    }
  }
}
