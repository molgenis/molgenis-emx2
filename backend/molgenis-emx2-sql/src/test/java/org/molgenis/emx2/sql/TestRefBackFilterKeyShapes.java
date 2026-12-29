package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Operator.MATCH_ALL;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;

class TestRefBackFilterKeyShapes {
  private static final String SCHEMA_NAME = TestRefBackFilterKeyShapes.class.getSimpleName();
  private static final String PERSONS = "Persons";
  private static final String SAMPLES = "Samples";
  private static final String NAME = "name";
  private static final String RESOURCE = "resource";
  private static final Map<String, List<String>> ALL =
      Map.of(
          PERSONS, List.of("a", "b", "c"),
          SAMPLES, List.of("r1 a", "r2 a", "r1 b", "r2 b", "r1 c"));

  private static Schema schema;

  /** table, refback, key of a linking row, filter that finds this row, keys it links to */
  static Stream<Arguments> shapes() {
    return Stream.of(
        arguments(PERSONS, "card", "a", f("person", EQUALS, "a"), List.of("a")),
        arguments(PERSONS, "orders", "x", f("id", EQUALS, "x"), List.of("a")),
        arguments(PERSONS, "groups", "x", f("id", EQUALS, "x"), List.of("a", "b")),
        arguments(
            PERSONS,
            "teams",
            row("code", "x", "nr", "1"),
            f("code", EQUALS, "x"),
            List.of("a", "b")),
        arguments(
            PERSONS, "projects", row("owner", "o1", "id", "x"), f("id", EQUALS, "x"), List.of("a")),
        arguments(
            PERSONS,
            "teamVisits",
            row("team.code", "x", "team.nr", "1"),
            f("team", f("code", EQUALS, "x")),
            List.of("a")),
        arguments(
            PERSONS,
            "teamGroups",
            row("team.code", "x", "team.nr", "1"),
            f("team", f("code", EQUALS, "x")),
            List.of("a", "b")),
        arguments(SAMPLES, "notes", "x", f("id", EQUALS, "x"), List.of("r1 a")),
        arguments(SAMPLES, "boxes", "x", f("id", EQUALS, "x"), List.of("r1 a", "r2 b")),
        arguments(
            SAMPLES,
            "labels",
            row(RESOURCE, "r1", "id", "x"),
            f("id", EQUALS, "x"),
            List.of("r1 a")),
        arguments(
            SAMPLES,
            "racks",
            row(RESOURCE, "r1", "id", "x"),
            f("id", EQUALS, "x"),
            List.of("r1 a", "r1 b")));
  }

  /** table, refback, keys of two linking rows, the one key both rows link to */
  static Stream<Arguments> twoLinkingRows() {
    return Stream.of(
        arguments(PERSONS, "teams", row("code", "x", "nr", "1"), row("code", "y", "nr", "2"), "a"),
        arguments(SAMPLES, "boxes", "x", "y", "r1 a"),
        arguments(
            SAMPLES,
            "racks",
            row(RESOURCE, "r1", "id", "x"),
            row(RESOURCE, "r1", "id", "y"),
            "r1 a"));
  }

  @BeforeAll
  static void setUp() {
    Database database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    Column id = column("id").setPkey();
    Column resource = column("resource").setType(REF).setRefTable("Resources").setPkey();
    schema.create(
        table(PERSONS, column(NAME).setPkey()),
        table("Cards", column("person").setType(REF).setRefTable(PERSONS).setPkey()),
        table("Orders", id, column("person").setType(REF).setRefTable(PERSONS)),
        table("Groups", id, column("members").setType(REF_ARRAY).setRefTable(PERSONS)),
        table(
            "Teams",
            column("code").setPkey(),
            column("nr").setPkey(),
            column("members").setType(REF_ARRAY).setRefTable(PERSONS)),
        table("Owners", column("id").setPkey()),
        table(
            "Projects",
            column("owner").setType(REF).setRefTable("Owners").setPkey(),
            column("id").setPkey(),
            column("person").setType(REF).setRefTable(PERSONS)),
        table(
            "TeamVisits",
            column("team").setType(REF).setRefTable("Teams").setPkey(),
            column("person").setType(REF).setRefTable(PERSONS)),
        table(
            "TeamGroups",
            column("team").setType(REF).setRefTable("Teams").setPkey(),
            column("members").setType(REF_ARRAY).setRefTable(PERSONS)),
        table("Resources", column("resource").setPkey()),
        table(SAMPLES, resource, column(NAME).setPkey()),
        table("Notes", id, column("sample").setType(REF).setRefTable(SAMPLES)),
        table("Boxes", id, column("samples").setType(REF_ARRAY).setRefTable(SAMPLES)),
        table(
            "Labels",
            resource,
            id,
            column("sample").setType(REF).setRefTable(SAMPLES).setRefLink("resource")),
        table(
            "Racks",
            resource,
            id,
            column("samples").setType(REF_ARRAY).setRefTable(SAMPLES).setRefLink("resource")));
    schema.getTable("Resources").getMetadata().add(refBack("samples", SAMPLES, "resource"));
    schema
        .getTable(PERSONS)
        .getMetadata()
        .add(
            refBack("card", "Cards", "person"),
            refBack("orders", "Orders", "person"),
            refBack("groups", "Groups", "members"),
            refBack("teams", "Teams", "members"),
            refBack("projects", "Projects", "person"),
            refBack("teamVisits", "TeamVisits", "person"),
            refBack("teamGroups", "TeamGroups", "members"));
    schema
        .getTable(SAMPLES)
        .getMetadata()
        .add(
            refBack("notes", "Notes", "sample"),
            refBack("boxes", "Boxes", "samples"),
            refBack("labels", "Labels", "sample"),
            refBack("racks", "Racks", "samples"));

    schema.getTable(PERSONS).insert(row(NAME, "a"), row(NAME, "b"), row(NAME, "c"));
    schema.getTable("Cards").insert(row("person", "a"));
    schema.getTable("Orders").insert(row("id", "x", "person", "a"));
    schema.getTable("Groups").insert(row("id", "x", "members", "a,b"));
    schema
        .getTable("Teams")
        .insert(
            row("code", "x", "nr", "1", "members", "a,b"),
            row("code", "y", "nr", "2", "members", "a"));
    schema.getTable("Owners").insert(row("id", "o1"));
    schema.getTable("Projects").insert(row("owner", "o1", "id", "x", "person", "a"));
    schema.getTable("TeamVisits").insert(row("team.code", "x", "team.nr", "1", "person", "a"));
    schema.getTable("TeamGroups").insert(row("team.code", "x", "team.nr", "1", "members", "a,b"));
    schema.getTable("Resources").insert(row(RESOURCE, "r1"), row(RESOURCE, "r2"));
    schema
        .getTable(SAMPLES)
        .insert(
            row(RESOURCE, "r1", NAME, "a"),
            row(RESOURCE, "r1", NAME, "b"),
            row(RESOURCE, "r1", NAME, "c"),
            row(RESOURCE, "r2", NAME, "a"),
            row(RESOURCE, "r2", NAME, "b"));
    schema.getTable("Notes").insert(row("id", "x", "sample.resource", "r1", "sample.name", "a"));
    schema
        .getTable("Boxes")
        .insert(
            row("id", "x", "samples.resource", "r1,r2", "samples.name", "a,b"),
            row("id", "y", "samples.resource", "r1", "samples.name", "a"));
    schema.getTable("Labels").insert(row("id", "x", "resource", "r1", "sample", "a"));
    schema
        .getTable("Racks")
        .insert(
            row("id", "x", "resource", "r1", "samples", "a,b"),
            row("id", "y", "resource", "r1", "samples", "a"));
  }

  @ParameterizedTest(name = "{0}.{1}")
  @MethodSource("shapes")
  void equalsReturnsLinkedRows(
      String table, String refBack, Object key, Filter nested, List<String> linked) {
    assertEquals(json(table, linked), keysWhere(table, f(refBack, EQUALS, key)));
  }

  @ParameterizedTest(name = "{0}.{1}")
  @MethodSource("shapes")
  void matchAllReturnsLinkedRows(
      String table, String refBack, Object key, Filter nested, List<String> linked) {
    assertEquals(json(table, linked), keysWhere(table, f(refBack, MATCH_ALL, key)));
  }

  @ParameterizedTest(name = "{0}.{1}")
  @MethodSource("shapes")
  void matchAllWithoutValuesReturnsAllRows(
      String table, String refBack, Object key, Filter nested, List<String> linked) {
    assertEquals(json(table, ALL.get(table)), keysWhere(table, f(refBack, MATCH_ALL, List.of())));
  }

  @ParameterizedTest(name = "{0}.{1}")
  @MethodSource("shapes")
  void isNullSeparatesRowsWithAndWithoutLink(
      String table, String refBack, Object key, Filter nested, List<String> linked) {
    List<String> notLinked = ALL.get(table).stream().filter(k -> !linked.contains(k)).toList();
    assertAll(
        () -> assertEquals(json(table, linked), keysWhere(table, f(refBack, IS_NULL, false))),
        () -> assertEquals(json(table, notLinked), keysWhere(table, f(refBack, IS_NULL, true))));
  }

  @ParameterizedTest(name = "{0}.{1}")
  @MethodSource("shapes")
  void nestedFilterReturnsLinkedRows(
      String table, String refBack, Object key, Filter nested, List<String> linked) {
    assertEquals(json(table, linked), keysWhere(table, f(refBack, nested)));
  }

  @ParameterizedTest(name = "{0}.{1}")
  @MethodSource("twoLinkingRows")
  void matchAllWithTwoValuesReturnsRowsLinkedToBoth(
      String table, String refBack, Object key, Object otherKey, String linkedToBoth) {
    assertEquals(
        json(table, List.of(linkedToBoth)), keysWhere(table, f(refBack, MATCH_ALL, key, otherKey)));
  }

  @ParameterizedTest
  @EnumSource(
      value = Operator.class,
      names = {"EQUALS", "MATCH_ALL"})
  void filterOnNestedFieldReturnsLinkedRows(Operator operator) {
    assertEquals(
        "{\"Resources\": [{\"samples\": [{\"name\": \"a\"}], \"resource\": \"r1\"},"
            + " {\"samples\": [{\"name\": \"b\"}], \"resource\": \"r2\"}]}",
        schema
            .query("Resources")
            .select(s(RESOURCE), s("samples", s(NAME)).where(f("boxes", operator, "x")))
            .orderBy(RESOURCE)
            .retrieveJSON());
  }

  @ParameterizedTest(name = "{0}.{1}")
  @MethodSource("shapes")
  void rowQueryReturnsLinkedRows(
      String table, String refBack, Object key, Filter nested, List<String> linked) {
    List<String> notLinked = ALL.get(table).stream().filter(k -> !linked.contains(k)).toList();
    assertAll(
        () -> assertEquals(sorted(linked), rowKeysWhere(table, f(refBack, EQUALS, key))),
        () -> assertEquals(sorted(linked), rowKeysWhere(table, f(refBack, MATCH_ALL, key))),
        () -> assertEquals(sorted(linked), rowKeysWhere(table, f(refBack, IS_NULL, false))),
        () -> assertEquals(sorted(notLinked), rowKeysWhere(table, f(refBack, IS_NULL, true))),
        () -> assertEquals(sorted(linked), rowKeysWhere(table, f(refBack, nested))));
  }

  private static List<String> rowKeysWhere(String table, Filter filter) {
    if (PERSONS.equals(table)) {
      return sorted(
          schema.query(table).select(s(NAME)).where(filter).retrieveRows().stream()
              .map(row -> row.getString(NAME))
              .toList());
    }
    return sorted(
        schema.query(table).select(s(NAME), s(RESOURCE)).where(filter).retrieveRows().stream()
            .map(row -> row.getString(RESOURCE) + " " + row.getString(NAME))
            .toList());
  }

  private static List<String> sorted(List<String> keys) {
    return keys.stream().sorted().toList();
  }

  private static Column refBack(String name, String refTable, String refBack) {
    return column(name).setType(REFBACK).setRefTable(refTable).setRefBack(refBack);
  }

  private static String keysWhere(String table, Filter filter) {
    Query query = schema.query(table).where(filter);
    if (PERSONS.equals(table)) {
      return query.select(s(NAME)).orderBy(NAME).retrieveJSON();
    }
    Map<String, Order> byKey = new LinkedHashMap<>();
    byKey.put(NAME, Order.ASC);
    byKey.put(RESOURCE, Order.ASC);
    return query.select(s(NAME), s(RESOURCE, s(RESOURCE))).orderBy(byKey).retrieveJSON();
  }

  /** a Persons key is a name, a Samples key is "resource name" */
  private static String json(String table, List<String> keys) {
    return keys.stream()
        .map(
            key -> {
              if (PERSONS.equals(table)) {
                return "{\"name\": \"" + key + "\"}";
              }
              String[] parts = key.split(" ");
              return "{\"name\": \""
                  + parts[1]
                  + "\", \"resource\": {\"resource\": \""
                  + parts[0]
                  + "\"}}";
            })
        .collect(Collectors.joining(", ", "{\"" + table + "\": [", "]}"));
  }
}
