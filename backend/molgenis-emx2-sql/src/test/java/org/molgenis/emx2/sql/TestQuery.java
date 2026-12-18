package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Operator.MATCH_ANY_INCLUDING_CHILDREN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.utils.StopWatch;

public class TestQuery {
  static Database database;
  static Schema schema;
  static final String PERSON = "Person";

  @BeforeAll
  public static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();

    // createColumn a schema to test with
    schema = database.dropCreateSchema("TestQuery");

    // createColumn some tables with contents
    Table person =
        schema.create(
            table(PERSON)
                .add(column("ID").setType(INT).setPkey())
                .add(column("First_Name").setKey(2).setRequired(true))
                .add(column("Last_Name").setKey(2).setRequired(true))
                .add(column("Father").setType(REF).setRefTable(PERSON))
                .add(column("Mother").setType(REF).setRefTable(PERSON)));

    Row donald =
        new Row().setInt("ID", 1).setString("First_Name", "Donald").setString("Last_Name", "Duck");
    Row katrien =
        new Row().setInt("ID", 2).setString("First_Name", "Katrien").setString("Last_Name", "Duck");

    Row kwik =
        new Row()
            .setInt("ID", 3)
            .setString("First_Name", "Kwik")
            .setString("Last_Name", "Duck")
            .setInt("Father", 1)
            .setInt("Mother", 2);
    Row kwek =
        new Row()
            .setInt("ID", 4)
            .setString("First_Name", "Kwek")
            .setString("Last_Name", "Duck")
            .setInt("Father", 1)
            .setInt("Mother", 2);
    Row kwak =
        new Row()
            .setInt("ID", 5)
            .setString("First_Name", "Kwak")
            .setString("Last_Name", "Duck")
            .setInt("Father", 1)
            .setInt("Mother", 2);

    person.insert(donald, katrien, kwik, kwek, kwak);
  }

  @Test
  public void testQuery0() {
    StopWatch.start("testQuery1");

    Schema s = database.getSchema("TestQuery");

    StopWatch.print("got schema");

    Query q = s.query("Person", s("First_Name"), s("Last_Name"), s("Father"));
    q.where(f("Last_Name", EQUALS, "Duck"), f("Father", f("First_Name", EQUALS, "Donald")));

    System.out.println(q.retrieveJSON());

    assertEquals(3, q.retrieveRows().size());
  }

  @Test
  public void testQuery1() {

    StopWatch.start("testQuery1");

    Schema s = database.getSchema("TestQuery");

    StopWatch.print("got schema");

    Query q = s.getTable("Person").query();
    q.select(s("First_Name"), s("Last_Name"), s("Father"));
    q.where(f("Last_Name", EQUALS, "Duck"), f("Father", f("First_Name", EQUALS, "Donald")));

    StopWatch.print("created query");

    List<Row> rows = q.retrieveRows();
    for (Row r : rows) {
      System.out.println(r);
    }

    // count kwik, kwek and kwak
    assertEquals(3, rows.size());

    StopWatch.print("query complete");

    q = s.getTable("Person").query();
    q.select(s("First_Name"), s("Last_Name"), s("Father"));
    q.where(f("Last_Name", EQUALS, "Duck"), f("Father", f("First_Name", EQUALS, "Donald")));

    rows = q.retrieveRows();
    assertEquals(3, rows.size());

    StopWatch.print("created query second time, to check caching effects");
  }

  @Test
  public void newQueryTest() {
    List<Row> rows =
        schema
            .getTable(PERSON)
            .select(s("ID"), s("First_Name"), s("Last_Name"), s("Mother"))
            .where(f("Mother", f("ID", EQUALS, 2)))
            .limit(1)
            .offset(1)
            .retrieveRows();

    assertEquals(1, rows.size());
    assertEquals((Integer) 2, rows.get(0).getInteger("Mother"));

    rows =
        schema
            .getTable(PERSON)
            .select(s("ID"), s("First_Name"), s("Last_Name"), s("Mother"))
            .where(f("Mother", f("First_Name", EQUALS, "Katrien ")))
            .limit(1)
            .offset(1)
            .retrieveRows();
    assertEquals(1, rows.size());
    assertEquals((Integer) 2, rows.get(0).getInteger("Mother"));
  }

  @Test
  void orderByRefColumnAsc() {
    final String unorderd =
        schema
            .getTable(PERSON)
            .select(s("ID"), s("First_Name"), s("Last_Name"))
            .retrieveRows()
            .stream()
            .map(r -> r.getString("First_Name"))
            .collect(Collectors.joining(","));

    final String orderdbyRefDefaultOrder =
        schema
            .getTable(PERSON)
            .select(s("ID"), s("First_Name"), s("Last_Name"))
            .orderBy("Mother")
            .retrieveRows()
            .stream()
            .map(r -> r.getString("First_Name"))
            .collect(Collectors.joining(","));

    final String orderdbyRefAsc =
        schema
            .getTable(PERSON)
            .select(s("ID"), s("First_Name"), s("Last_Name"))
            .orderBy("Mother", Order.ASC)
            .retrieveRows()
            .stream()
            .map(r -> r.getString("First_Name"))
            .collect(Collectors.joining(","));

    final String orderdbyRefDesc =
        schema
            .getTable(PERSON)
            .select(s("ID"), s("First_Name"), s("Last_Name"))
            .orderBy("Mother", Order.DESC)
            .retrieveRows()
            .stream()
            .map(r -> r.getString("First_Name"))
            .collect(Collectors.joining(","));

    assertEquals("Donald,Katrien,Kwik,Kwek,Kwak", unorderd);
    assertEquals("Kwik,Kwek,Kwak,Donald,Katrien", orderdbyRefDefaultOrder);
    assertEquals("Kwik,Kwek,Kwak,Donald,Katrien", orderdbyRefAsc);
    assertEquals("Donald,Katrien,Kwik,Kwek,Kwak", orderdbyRefDesc);
  }

  @Test
  public void testRowQueryFilteredThroughRefToRefArrayReturnsEachRowOnce() {
    Schema refFilters = createRefFiltersSchema();

    assertEquals(
        List.of("i1", "i2", "i3"),
        ids(
            refFilters
                .getTable("Instrument")
                .query()
                .select(s("id"))
                .where(f("participant", f("subpopulations", f("name", EQUALS, "x", "y"))))
                .retrieveRows(),
            "id"));
  }

  @Test
  public void testCompositeKeyRowQueryFilteredThroughRefToRefArrayReturnsEachRowOnce() {
    Schema compositeRefArrayFilter =
        database.dropCreateSchema(TestQuery.class.getSimpleName() + "_compositeRefArrayFilter");
    compositeRefArrayFilter.create(
        table("Resources", column("id").setPkey()),
        table(
            "Subpopulations",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("name").setPkey()),
        table(
            "Participants",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("id").setPkey(),
            column("subpopulations")
                .setType(REF_ARRAY)
                .setRefTable("Subpopulations")
                .setRefLink("resource")),
        table(
            "Instruments",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("name").setPkey()),
        table(
            "Records",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("participant")
                .setType(REF)
                .setRefTable("Participants")
                .setRefLink("resource")
                .setPkey(),
            column("instrument")
                .setType(REF)
                .setRefTable("Instruments")
                .setRefLink("resource")
                .setPkey()));
    compositeRefArrayFilter.getTable("Resources").insert(row("id", "r1"));
    compositeRefArrayFilter
        .getTable("Subpopulations")
        .insert(
            row("resource", "r1", "name", "a"),
            row("resource", "r1", "name", "b"),
            row("resource", "r1", "name", "c"));
    compositeRefArrayFilter
        .getTable("Participants")
        .insert(
            row("resource", "r1", "id", "p1", "subpopulations", "a,b"),
            row("resource", "r1", "id", "p2", "subpopulations", "a,c"),
            row("resource", "r1", "id", "p3", "subpopulations", "c"));
    compositeRefArrayFilter.getTable("Instruments").insert(row("resource", "r1", "name", "i1"));
    compositeRefArrayFilter
        .getTable("Records")
        .insert(
            row("resource", "r1", "participant", "p1", "instrument", "i1"),
            row("resource", "r1", "participant", "p2", "instrument", "i1"),
            row("resource", "r1", "participant", "p3", "instrument", "i1"));

    assertEquals(
        List.of("p1", "p2"),
        ids(
            compositeRefArrayFilter
                .getTable("Records")
                .query()
                .select(s("participant", s("id")))
                .where(f("participant", f("subpopulations", f("name", EQUALS, "a", "b"))))
                .retrieveRows(),
            "participant"));
  }

  private static List<String> ids(List<Row> rows, String column) {
    return rows.stream().map(row -> row.getString(column)).sorted().toList();
  }

  private static Schema createRefFiltersSchema() {
    Schema schema = database.dropCreateSchema(TestQuery.class.getSimpleName() + "_refFilters");
    schema.create(
        table("Tag", column("name").setPkey()),
        table(
            "Participant",
            column("id").setPkey(),
            column("subpopulations").setType(REF_ARRAY).setRefTable("Tag"),
            column("diseases").setType(ONTOLOGY_ARRAY).setRefTable("Disease"),
            column("disease").setType(ONTOLOGY).setRefTable("Disease"),
            column("instruments")
                .setType(REFBACK)
                .setRefTable("Instrument")
                .setRefBack("participant")),
        table(
            "Instrument",
            column("id").setPkey(),
            column("participant").setType(REF).setRefTable("Participant"),
            column("tags").setType(REF_ARRAY).setRefTable("Tag")));
    schema.getTable("Tag").insert(row("name", "x"), row("name", "y"));
    schema.getTable("Disease").insert(row("name", "root"), row("name", "leaf", "parent", "root"));
    schema
        .getTable("Participant")
        .insert(
            row("id", "p1", "subpopulations", "x,y", "diseases", "leaf", "disease", "leaf"),
            row("id", "p2", "subpopulations", "x"),
            row("id", "p3"),
            row("id", "p4", "subpopulations", new String[0]));
    schema
        .getTable("Instrument")
        .insert(
            row("id", "i1", "participant", "p1", "tags", "x,y"),
            row("id", "i2", "participant", "p1", "tags", "x"),
            row("id", "i3", "participant", "p2"),
            row("id", "i4", "participant", "p3"),
            row("id", "i5", "participant", "p4"),
            row("id", "i6"));
    return schema;
  }

  @Test
  public void testRefbackFilterReturnsEachRowOnce() {
    Schema refFilters = createRefFiltersSchema();
    Table participant = refFilters.getTable("Participant");

    assertEquals(
        List.of("p1"),
        ids(
            participant
                .query()
                .select(s("id"))
                .where(f("instruments", f("id", EQUALS, "i1", "i2")))
                .retrieveRows(),
            "id"));
    assertEquals(
        List.of("p1"),
        ids(
            participant
                .query()
                .select(s("id"))
                .where(f("instruments", f("tags", f("name", EQUALS, "x"))))
                .retrieveRows(),
            "id"));
  }

  @Test
  public void testCompositeKeyRefbackFilterReturnsEachRowOnce() {
    Schema compositeRefbackFilter =
        database.dropCreateSchema(TestQuery.class.getSimpleName() + "_compositeRefbackFilter");
    compositeRefbackFilter.create(
        table("Resources", column("id").setPkey()),
        table(
            "Participants",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("id").setPkey(),
            column("records").setType(REFBACK).setRefTable("Records").setRefBack("participant")),
        table(
            "Records",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("participant")
                .setType(REF)
                .setRefTable("Participants")
                .setRefLink("resource")
                .setPkey(),
            column("name").setPkey()));
    compositeRefbackFilter.getTable("Resources").insert(row("id", "r1"));
    compositeRefbackFilter
        .getTable("Participants")
        .insert(row("resource", "r1", "id", "p1"), row("resource", "r1", "id", "p2"));
    compositeRefbackFilter
        .getTable("Records")
        .insert(
            row("resource", "r1", "participant", "p1", "name", "n1"),
            row("resource", "r1", "participant", "p1", "name", "n2"),
            row("resource", "r1", "participant", "p2", "name", "n3"));

    assertEquals(
        List.of("p1"),
        ids(
            compositeRefbackFilter
                .getTable("Participants")
                .query()
                .select(s("id"))
                .where(f("records", f("name", EQUALS, "n1", "n2")))
                .retrieveRows(),
            "id"));
  }

  @Test
  public void testIsNullInRefArrayFilterDoesNotMatchEmptyArray() {
    Schema refFilters = createRefFiltersSchema();

    assertEquals(
        List.of(),
        ids(
            refFilters
                .getTable("Instrument")
                .query()
                .select(s("id"))
                .where(f("participant", f("subpopulations", f("name", IS_NULL, true))))
                .retrieveRows(),
            "id"));
  }

  @Test
  public void testMatchAnyIncludingChildrenOnOntologyArrayThroughRefAndAtRoot() {
    Schema refFilters = createRefFiltersSchema();

    assertEquals(
        List.of("i1", "i2"),
        ids(
            refFilters
                .getTable("Instrument")
                .query()
                .select(s("id"))
                .where(f("participant", f("diseases", f(MATCH_ANY_INCLUDING_CHILDREN, "root"))))
                .retrieveRows(),
            "id"));
    assertEquals(
        List.of("p1"),
        ids(
            refFilters
                .getTable("Participant")
                .query()
                .select(s("id"))
                .where(f("diseases", f(MATCH_ANY_INCLUDING_CHILDREN, "root")))
                .retrieveRows(),
            "id"));
  }

  @Test
  public void testMatchAnyIncludingChildrenOnSingleOntologyFilter() {
    Schema refFilters = createRefFiltersSchema();

    assertEquals(
        List.of("p1"),
        ids(
            refFilters
                .getTable("Participant")
                .query()
                .select(s("id"))
                .where(f("disease", f(MATCH_ANY_INCLUDING_CHILDREN, "root")))
                .retrieveRows(),
            "id"));
  }

  @Test
  public void testIsNullSubfilterOnRefDoesNotMatchNullRef() {
    Schema refFilters = createRefFiltersSchema();

    assertEquals(
        List.of(),
        ids(
            refFilters
                .getTable("Instrument")
                .query()
                .select(s("id"))
                .where(f("participant", f("id", IS_NULL, true)))
                .retrieveRows(),
            "id"));
  }
}
