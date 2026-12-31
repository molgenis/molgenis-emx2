package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Operator.MATCH_ANY_INCLUDING_CHILDREN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;

/** A filter on a linked table gives the same rows when it selects one linked row or many. */
class SqlReferenceFilterTest {

  private static final String SCHEMA_NAME = SqlReferenceFilterTest.class.getSimpleName();
  private static final int MANY = SqlQuery.MAX_KEYS_FOR_OVERLAP + 20;
  private static final String BOXES = "Boxes";
  private static final String ID = "id";
  private static final String GROUP = "group";

  private static Schema schema;

  @BeforeAll
  static void setup() {
    schema = TestDatabaseFactory.getTestDatabase().dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table("Things", column(ID).setPkey(), column(GROUP)),
        table(
            "Sites",
            column("region").setPkey(),
            column("nr").setType(INT).setPkey(),
            column(GROUP)),
        table(
            BOXES,
            column(ID).setPkey(),
            column("thing").setType(REF).setRefTable("Things"),
            column("things").setType(REF_ARRAY).setRefTable("Things"),
            column("site").setType(REF).setRefTable("Sites"),
            column("sites").setType(REF_ARRAY).setRefTable("Sites"),
            column("kind").setType(ONTOLOGY).setRefTable("Kinds"),
            column("kinds").setType(ONTOLOGY_ARRAY).setRefTable("Kinds")),
        table(
            "Crates",
            column("region").setPkey(),
            column("nr").setType(INT).setPkey(),
            column("things").setType(REF_ARRAY).setRefTable("Things"),
            column("kinds").setType(ONTOLOGY_ARRAY).setRefTable("Kinds")));
    schema.create(table("OpenCrates", column("color")).setInheritName("Crates"));
    schema.create(
        table("Studies", column("nr").setType(INT).setPkey()),
        table(
            "Contacts",
            column("study").setType(REF).setRefTable("Studies").setPkey(),
            column("first").setPkey(),
            column("last").setPkey()),
        table(
            "Events",
            column("study").setType(REF).setRefTable("Studies").setPkey(),
            column(ID).setPkey(),
            column("contact").setType(REF).setRefTable("Contacts").setRefLink("study"),
            column("contacts").setType(REF_ARRAY).setRefTable("Contacts").setRefLink("study")));
    addRefBacks("Things", "thing", "things");
    addRefBacks("Sites", "site", "sites");

    List<Row> things = new ArrayList<>();
    List<Row> sites = new ArrayList<>();
    List<Row> kinds = new ArrayList<>(List.of(row("name", "all"), row("name", "other")));
    for (int i = 1; i <= MANY; i++) {
      things.add(row(ID, "t" + i, GROUP, "many"));
      sites.add(row("region", "x", "nr", i, GROUP, "many"));
      kinds.add(row("name", "k" + i, "parent", "all"));
    }
    things.addAll(List.of(row(ID, "solo", GROUP, "one"), row(ID, "rest", GROUP, "rest")));
    sites.add(row("region", "y", "nr", 1, GROUP, "one"));
    sites.add(row("region", "y", "nr", 2, GROUP, "rest"));
    schema.getTable("Things").insert(things);
    schema.getTable("Sites").insert(sites);
    schema.getTable("Kinds").insert(kinds);
    schema
        .getTable(BOXES)
        .insert(
            box("b1", "t1", "x", 1)
                .set("things", "t2,rest")
                .set("sites.region", "x,y")
                .set("sites.nr", "2,2")
                .set("kind", "k1")
                .set("kinds", "k1,other"),
            box("b2", "solo", "y", 1)
                .set("things", "solo")
                .set("sites.region", "y")
                .set("sites.nr", "1")
                .set("kind", "all")
                .set("kinds", "all"),
            box("b3", "rest", "y", 2)
                .set("things", "rest")
                .set("sites.region", "y")
                .set("sites.nr", "2")
                .set("kind", "other")
                .set("kinds", "other"),
            row(ID, "b4"));
    schema
        .getTable("OpenCrates")
        .insert(
            row("region", "x", "nr", 1, "color", "red", "things", "t1,rest", "kinds", "k1,other"),
            row("region", "x", "nr", 2, "color", "blue", "things", "rest", "kinds", "other"),
            row("region", "y", "nr", 1, "color", "green", "things", "rest", "kinds", "other"));
    schema.getTable("Studies").insert(row("nr", 1));
    schema
        .getTable("Contacts")
        .insert(
            row("study", 1, "first", "a", "last", "b"), row("study", 1, "first", "c", "last", "d"));
    schema
        .getTable("Events")
        .insert(
            row(ID, "one", "study", 1, "contact.first", "a", "contact.last", "b"),
            row(ID, "two", "study", 1).set("contacts.first", "a,c").set("contacts.last", "b,d"),
            row(ID, "onlyStudy", "study", 1));
  }

  private static void addRefBacks(String table, String ref, String refArray) {
    schema
        .getTable(table)
        .getMetadata()
        .add(
            column("boxOfRef").setType(REFBACK).setRefTable(BOXES).setRefBack(ref),
            column("boxesOfArray").setType(REFBACK).setRefTable(BOXES).setRefBack(refArray));
  }

  private static Row box(String id, String thing, String region, int nr) {
    return row(ID, id, "thing", thing, "site.region", region, "site.nr", nr);
  }

  /** Reads JSON, because {@code retrieveRows} joins the linked tables and has no such filter. */
  private static String found(String table, String column, Filter filter) throws IOException {
    String json = schema.getTable(table).query().select(s(column)).where(filter).retrieveJSON();
    return new ObjectMapper()
        .readTree(json).findValuesAsText(column).stream()
            .distinct()
            .sorted()
            .collect(Collectors.joining(" "));
  }

  @ParameterizedTest
  @CsvSource({
    "thing,many,b1", "things,many,b1", "site,many,b1", "sites,many,b1",
    "thing,one,b2", "things,one,b2", "site,one,b2", "sites,one,b2",
    "thing,rest,b3", "things,rest,b1 b3", "site,rest,b3", "sites,rest,b1 b3",
    "thing,none,''", "things,none,''", "site,none,''", "sites,none,''"
  })
  void aFilterOnALinkedTable_findsTheRowsThatLinkToIt(String link, String group, String boxes)
      throws IOException {
    assertEquals(boxes, found(BOXES, ID, f(link, f(GROUP, EQUALS, group))));
  }

  @ParameterizedTest
  @CsvSource({
    "Things,id,boxOfRef,t1", "Things,id,boxesOfArray,rest t2",
    "Sites,group,boxOfRef,many", "Sites,group,boxesOfArray,many rest"
  })
  void aFilterOnARefback_findsTheRowsThatAreLinkedTo(
      String table, String column, String refBack, String expected) throws IOException {
    assertEquals(expected, found(table, column, f(refBack, f(ID, EQUALS, "b1"))));
  }

  @ParameterizedTest
  @CsvSource({
    "MATCH_ANY_INCLUDING_CHILDREN,all,b1 b2",
    "MATCH_ANY_INCLUDING_CHILDREN,k1,b1",
    "MATCH_ANY_INCLUDING_CHILDREN,absent,''",
    "MATCH_ANY_INCLUDING_PARENTS,k1,b1 b2",
    "MATCH_ANY_INCLUDING_PARENTS,all,b2",
    "SEARCH_INCLUDING_PARENTS,k,b1 b2",
    "SEARCH_INCLUDING_PARENTS,k3,b2",
    "MATCH_PATH,all,b1 b2",
    "MATCH_PATH,k1,b1 b2"
  })
  void aFilterOnTheHierarchyOfAnOntology_isTheSameForOneTermAndForAnArray(
      Operator operator, String term, String boxes) throws IOException {
    assertEquals(boxes, found(BOXES, ID, f("kind", operator, term)));
    assertEquals(boxes, found(BOXES, ID, f("kinds", operator, term)));
    assertEquals(
        boxes,
        schema.getTable(BOXES).query().where(f("kinds", operator, term)).retrieveRows().stream()
            .map(row -> row.getString(ID))
            .sorted()
            .collect(Collectors.joining(" ")));
  }

  @Test
  void aFilterOnManyLinkedRows_worksInsideOr_andBelowAnotherLink() throws IOException {
    Filter many = f("things", f(GROUP, EQUALS, "many"));
    assertEquals("b1 b4", found(BOXES, ID, or(many, f(ID, EQUALS, "b4"))));
    assertEquals("rest t2", found("Things", ID, f("boxesOfArray", many)));
    assertEquals("t1", found("Things", ID, f("boxOfRef", many)));
  }

  @Test
  void aFilterOnManyLinkedRows_worksOnAnInheritedColumnWithACompositeKey() throws IOException {
    Filter things = f("things", f(GROUP, EQUALS, "many"));
    Filter kinds = f("kinds", MATCH_ANY_INCLUDING_CHILDREN, "all");
    assertEquals("red", found("OpenCrates", "color", things));
    assertEquals("red", found("OpenCrates", "color", kinds));
    assertEquals("1", found("Crates", "nr", things));
    assertEquals(
        List.of("red"),
        schema.getTable("OpenCrates").query().where(kinds).retrieveRows().stream()
            .map(row -> row.getString("color"))
            .toList());
  }

  @Test
  void anOrBesideAColumn_worksInAFilterOnALinkedTable() throws IOException {
    Filter t2OrRest = or(f(ID, EQUALS, "t2"), f(ID, EQUALS, "rest"));
    Filter manyOrOne = f(GROUP, EQUALS, "many", "one");
    Filter orFirst = f("things", t2OrRest, manyOrOne);
    assertEquals("b1", found(BOXES, ID, orFirst));
    assertEquals("b1", found(BOXES, ID, f("things", manyOrOne, t2OrRest)));
    assertEquals("b1", found(BOXES, ID, f("things", and(t2OrRest), manyOrOne)));
    assertAggAndGroupByCountOne(orFirst);
  }

  @Test
  void aLinkInsideALinkWithTheSameName_worksBesideAColumn() throws IOException {
    Filter names = f("name", EQUALS, "k1", "all", "other");
    Filter parentIsTopTermAll = f("parent", f("parent", IS_NULL, true), f("name", EQUALS, "all"));
    Filter parentIsOtherTerm = f("parent", f("parent", IS_NULL, true), f("name", EQUALS, "other"));
    Filter parentHasParent =
        f("parent", f("parent", f("name", EQUALS, "all")), f("name", EQUALS, "all"));
    assertEquals("k1", found("Kinds", "name", and(names, parentIsTopTermAll)));
    assertEquals("", found("Kinds", "name", and(names, parentIsOtherTerm)));
    assertEquals("", found("Kinds", "name", and(names, parentHasParent)));
  }

  @Test
  void aCountAndAGroupedCount_useTheSameFilter() {
    assertAggAndGroupByCountOne(f("things", f(GROUP, EQUALS, "many")));
  }

  @ParameterizedTest
  @CsvSource({
    "Boxes,thing,b4,b1 b2 b3",
    "Boxes,things,b4,b1 b2 b3",
    "Boxes,site,b4,b1 b2 b3",
    "Boxes,sites,b4,b1 b2 b3",
    "Events,contact,onlyStudy two,one",
    "Events,contacts,one onlyStudy,two"
  })
  void isEmpty_separatesTheRowsWithAndWithoutALink(
      String table, String link, String without, String with) throws IOException {
    assertEachQueryFinds(table, f(link, IS_NULL, true), without);
    assertEachQueryFinds(table, f(link, IS_NULL, false), with);
  }

  @Test
  void isEmptyOnALinkWithACompositeKey_worksBelowAnotherLink() throws IOException {
    Filter hasSite = f("site", IS_NULL, false);
    assertEquals("rest solo t1", found("Things", ID, f("boxOfRef", hasSite)));
    assertEquals(
        "{\"Things\": [{\"id\": \"t1\", \"boxOfRef\": [{\"id\": \"b1\"}]}]}",
        schema
            .query("Things")
            .select(s(ID), s("boxOfRef", s(ID)).where(hasSite))
            .where(f(ID, EQUALS, "t1"))
            .retrieveJSON());
  }

  private static void assertEachQueryFinds(String table, Filter filter, String ids)
      throws IOException {
    assertEquals(ids, found(table, ID, filter));
    assertEquals(
        ids,
        schema.getTable(table).query().where(filter).retrieveRows().stream()
            .map(row -> row.getString(ID))
            .sorted()
            .collect(Collectors.joining(" ")));
    assertAggAndGroupByCount(table, filter, ids.split(" ").length);
  }

  private static void assertAggAndGroupByCountOne(Filter filter) {
    assertAggAndGroupByCount(BOXES, filter, 1);
  }

  private static void assertAggAndGroupByCount(String table, Filter filter, int count) {
    assertEquals(
        "{\"%s_agg\": {\"count\": %d}}".formatted(table, count),
        schema.agg(table).select(s("count")).where(filter).retrieveJSON());
    assertEquals(
        "{\"%s_groupBy\":[{\"_count\":%d}]}".formatted(table, count),
        schema.groupBy(table).select(s("_count")).where(filter).retrieveJSON());
  }
}
