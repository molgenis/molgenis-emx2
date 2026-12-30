package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.DATE_ARRAY;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ENUM_ARRAY;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.INT_ARRAY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.PERIOD;
import static org.molgenis.emx2.ColumnType.PERIOD_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IN_BIN;
import static org.molgenis.emx2.Operator.MATCH_ANY_INCLUDING_CHILDREN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.SelectPath.path;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionDeniedException;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectPath;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlCubeFacetTest {

  private static final String SCHEMA_NAME = SqlCubeFacetTest.class.getSimpleName();
  private static final String STUDY = "Study";
  private static final String TOPICS = "topics";
  private static final String EVENTS = "events";
  private static final String EVENT_TOPICS = "events.topics";
  private static final String SITE = "site";
  private static final String OTHER_SITES = "other sites";
  private static final String NAME = "name";
  private static final String HEALTH = "health";
  private static final String HEART = "heart";
  private static final String LUNG = "lung";
  private static final String ASTHMA = "asthma";
  private static final String COUNT = "count";

  private static Database database;
  private static Schema schema;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    createTables();
    insertOptions();
    insertRows();
  }

  private static void createTables() {
    schema.create(
        table("Topic").setTableType(TableType.ONTOLOGIES),
        table("Age").setTableType(TableType.ONTOLOGIES),
        table("Cycle").setTableType(TableType.ONTOLOGIES),
        table("Site").add(column("number", INT).setPkey()).add(column("region")));
    schema.create(
        table(STUDY)
            .add(column("id").setPkey())
            .add(column(TOPICS, ONTOLOGY_ARRAY).setRefTable("Topic"))
            .add(column("main topic", ONTOLOGY).setRefTable("Topic"))
            .add(column("lead topic", REF).setRefTable("Topic"))
            .add(column("other topics", REF_ARRAY).setRefTable("Topic"))
            .add(column("cycle", ONTOLOGY_ARRAY).setRefTable("Cycle"))
            .add(column("related", REF_ARRAY).setRefTable(STUDY))
            .add(column(SITE, REF).setRefTable("Site"))
            .add(column(OTHER_SITES, REF_ARRAY).setRefTable("Site"))
            .add(column("status", ENUM).setAllowedValues("open", "closed"))
            .add(column("flags", ENUM_ARRAY).setAllowedValues("a", "b"))
            .add(column("public", BOOL))
            .add(column("size", INT).setGroupBreaks("10", "20"))
            .add(column("sizes", INT_ARRAY))
            .add(column("durations", PERIOD_ARRAY).setGroupBreaks("P1Y", "P5Y"))
            .add(column("dates", DATE_ARRAY))
            .add(column("duration", PERIOD).setGroupBreaks("P1Y", "P5Y"))
            .add(column("start", DATE))
            .add(column("plain number", INT))
            .add(column("plain period", PERIOD))
            .add(column("note")),
        table("Cohort").setInheritName(STUDY).add(column("design", ONTOLOGY).setRefTable("Topic")),
        table("Event")
            .add(column("study", REF).setRefTable(STUDY).setPkey())
            .add(column(NAME).setPkey())
            .add(column(TOPICS, ONTOLOGY_ARRAY).setRefTable("Topic"))
            .add(column("age", ONTOLOGY).setRefTable("Age"))
            .add(column(SITE, REF).setRefTable("Site"))
            .add(column("extra sites", REF_ARRAY).setRefTable("Site")),
        table("Visit")
            .add(column("id").setPkey())
            .add(column("kind"))
            .add(column("study", REF).setRefTable(STUDY)),
        table("Report").add(column("id").setPkey()).add(column("event", REF).setRefTable("Event")));
    schema
        .getTable(STUDY)
        .getMetadata()
        .add(column(EVENTS, REFBACK).setRefTable("Event").setRefBack("study"))
        .add(column("visits", REFBACK).setRefTable("Visit").setRefBack("study"));
  }

  private static void insertOptions() {
    schema
        .getTable("Topic")
        .insert(
            row(NAME, HEALTH, "order", 1, "label", "Health", "definition", "All of health"),
            row(NAME, HEART, "order", 3, "parent", HEALTH),
            row(NAME, LUNG, "order", 2, "parent", HEALTH),
            row(NAME, ASTHMA, "order", 4, "parent", LUNG),
            row(NAME, "unused", "order", 5));
    schema
        .getTable("Site")
        .insert(
            row("number", 2, "region", "south"),
            row("number", 10, "region", "north"),
            row("number", 30));
    schema.getTable("Cycle").insert(row(NAME, "a", "parent", "b"), row(NAME, "b", "parent", "a"));
    schema.getTable("Age").insert(row(NAME, "child"), row(NAME, "adult"));
  }

  private static void insertRows() {
    schema
        .getTable(STUDY)
        .insert(
            row(
                "id",
                "s1",
                TOPICS,
                "heart,asthma",
                "main topic",
                HEART,
                "lead topic",
                HEART,
                "other topics",
                "heart,asthma",
                "cycle",
                "a",
                SITE,
                10,
                "status",
                "open",
                "flags",
                "a,b",
                "public",
                true,
                "size",
                5,
                "sizes",
                "5,6,15",
                "durations",
                "P2Y,P3Y,P6Y",
                "dates",
                "2020-03-01,2020-04-01,2021-01-01",
                "duration",
                "P2Y",
                "start",
                "2020-03-01"),
            row(
                "id",
                "s2",
                TOPICS,
                HEART,
                "main topic",
                ASTHMA,
                "lead topic",
                ASTHMA,
                "cycle",
                "b",
                "related",
                "s1",
                SITE,
                10,
                "status",
                "closed",
                "flags",
                "a",
                "public",
                false,
                "size",
                15,
                "durations",
                "P2Y",
                "dates",
                "2021-05-01",
                "duration",
                "P6Y",
                "start",
                "2020-07-01"),
            row(
                "id",
                "s3",
                SITE,
                2,
                OTHER_SITES,
                "2,10",
                "status",
                "open",
                "public",
                true,
                "size",
                30,
                "start",
                "2021-01-01"));
    schema.getTable("Cohort").insert(row("id", "c1", TOPICS, LUNG, "design", HEART));
    schema
        .getTable("Event")
        .insert(
            row(
                "study",
                "s1",
                NAME,
                "e1",
                TOPICS,
                HEART,
                "age",
                "child",
                SITE,
                2,
                "extra sites",
                "2,10"),
            row("study", "s1", NAME, "e2", TOPICS, HEART, "age", "child", SITE, 2),
            row("study", "s1", NAME, "e3", TOPICS, LUNG, "age", "adult", SITE, 10),
            row("study", "s3", NAME, "e1", TOPICS, ASTHMA, "age", "adult"));
    schema
        .getTable("Visit")
        .insert(
            row("id", "v1", "study", "s1", "kind", "home"),
            row("id", "v2", "study", "s1", "kind", "clinic"),
            row("id", "v3", "study", "s2", "kind", "home"));
  }

  @AfterEach
  void becomeAdmin() {
    database.becomeAdmin();
  }

  @Test
  void termsAreCountedWithTheirAncestors() {
    assertEquals(Map.of(HEALTH, 3, HEART, 2, LUNG, 2, ASTHMA, 1), counts(facet(path(TOPICS))));
    assertEquals(
        Map.of(HEALTH, 2, HEART, 1, LUNG, 1, ASTHMA, 1), counts(facet(path("main topic"))));
  }

  @Test
  void termsHaveDetailsAndComeInTheOrderOfTheOntology() {
    JsonNode options = options(facet(path(TOPICS)));
    assertEquals(List.of(HEALTH, LUNG, HEART, ASTHMA), names(options));
    assertEquals("Health", options.get(0).get("label").asText());
    assertEquals("All of health", options.get(0).get("definition").asText());
    assertTrue(options.get(0).get("parent").isNull());
    assertEquals(HEALTH, options.get(1).get("parent").asText());
    assertEquals(LUNG, options.get(1).get("label").asText());
  }

  @Test
  void rowsAreCountedAndNotLinkedRows() {
    assertEquals(
        Map.of(HEALTH, 2, HEART, 1, LUNG, 2, ASTHMA, 1), counts(facet(path(EVENT_TOPICS))));
  }

  @Test
  void pathsFollowRefsAndRefArrays() {
    assertEquals(
        Map.of(HEALTH, 1, HEART, 1, LUNG, 1, ASTHMA, 1), counts(facet(path("related.topics"))));
    assertEquals(
        Map.of(HEALTH, 3, HEART, 3, LUNG, 3, ASTHMA, 3),
        counts(schema.facet("Event", path("study.topics"))));
  }

  @Test
  void aRowIsCountedOnceWhenSeveralPathsHaveTheTerm() {
    assertEquals(
        Map.of(HEALTH, 4, HEART, 2, LUNG, 3, ASTHMA, 2),
        counts(facet(path(TOPICS), path(EVENT_TOPICS))));
    assertEquals(counts(facet(path(TOPICS))), counts(facet(path(TOPICS), path(TOPICS))));
  }

  @Test
  void columnsOfSubclassesCanBeCounted() {
    assertEquals(Map.of(HEALTH, 1, HEART, 1), counts(facet(path("design"))));
    assertEquals(Map.of(HEALTH, 1, LUNG, 1), counts(schema.facet("Cohort", path(TOPICS))));
  }

  @Test
  void theFilterAndTheSearchSelectRows() {
    assertEquals(
        Map.of(HEALTH, 1, HEART, 1), counts(facet(path(TOPICS)).where(f("id", EQUALS, "s2"))));
    assertEquals(Map.of(HEALTH, 1, HEART, 1), counts(facet(path(TOPICS)).search("s2")));
    assertEquals(Map.of(), counts(facet(path(TOPICS)).where(f("id", EQUALS, "none"))));
    assertEquals(
        "{\"Study_facet\":[]}", facet(path(TOPICS)).where(f("id", EQUALS, "none")).retrieveJSON());
  }

  @Test
  void aNestedFilterAppliesToTheLinkedRowThatHasTheTerm() {
    Filter child = f(EVENTS, f("age", EQUALS, "child"));

    assertEquals(Map.of(HEALTH, 1, HEART, 1), counts(facet(path(EVENT_TOPICS)).where(child)));
    assertEquals(
        Map.of(HEALTH, 1, HEART, 1, LUNG, 1), counts(facet(path(EVENT_TOPICS)).where(and(child))));
  }

  @Test
  void theCountEqualsTheAggregateWithTheOptionAddedToTheFilter() {
    Filter child = f("age", EQUALS, "child");
    Map<String, Integer> counts = counts(facet(path(EVENT_TOPICS)).where(f(EVENTS, child)));
    for (String term : List.of(HEALTH, HEART, LUNG, ASTHMA)) {
      Filter added = f(EVENTS, child, f(TOPICS, MATCH_ANY_INCLUDING_CHILDREN, term));
      assertEquals(aggregateCount(added), counts.getOrDefault(term, 0), term);
    }
  }

  @Test
  void linkedRowsAreCountedInTheOrderOfTheirKey() {
    JsonNode options = options(facet(path(SITE)));
    assertEquals(List.of("2", "10"), names(options));
    assertEquals("2", options.get(0).get("label").asText());
    assertTrue(options.get(0).get("parent").isNull());
    assertTrue(options.get(0).get("definition").isNull());
    assertEquals(Map.of("2", 1, "10", 2), counts(facet(path(SITE))));
    assertEquals(Map.of("2", 1, "10", 1), counts(facet(path(OTHER_SITES))));
    assertEquals(Map.of("s1", 1), counts(facet(path("related"))));
  }

  @Test
  void aRefbackToATableWithOneKeyColumnCanBeCounted() {
    assertEquals(Map.of("v1", 1, "v2", 1, "v3", 1), counts(facet(path("visits"))));
  }

  @Test
  void aRowIsCountedOnceWhenSeveralPathsLeadToTheSameRow() {
    assertEquals(Map.of("2", 1, "10", 3), counts(facet(path(SITE), path(OTHER_SITES))));
    assertEquals(Map.of("2", 1, "10", 1), counts(facet(path("events.site"))));
  }

  @Test
  void aNestedFilterAppliesToTheRowThatHoldsTheLink() {
    Filter adult = f("age", EQUALS, "adult");
    Map<String, Integer> counts = counts(facet(path("events.site")).where(f(EVENTS, adult)));
    assertEquals(Map.of("10", 1), counts);
    for (int site : List.of(2, 10)) {
      Filter added = f(EVENTS, adult, f(SITE, f("number", EQUALS, site)));
      assertEquals(
          aggregateCount(added), counts.getOrDefault(String.valueOf(site), 0), "site " + site);
    }
  }

  @Test
  void theFilterOfAPathLimitsItsLinkedRows() {
    SelectPath adults = path(EVENT_TOPICS, f(EVENTS, f("age", EQUALS, "adult")));
    assertEquals(Map.of(HEALTH, 2, LUNG, 2, ASTHMA, 1), counts(facet(adults)));
  }

  private static Stream<Arguments> columnsThatCanBeFacets() {
    return Stream.of(
        option(TOPICS, name -> f(TOPICS, MATCH_ANY_INCLUDING_CHILDREN, name)),
        option("related", name -> f("related", f("id", EQUALS, name))),
        option("visits", name -> f("visits", f("id", EQUALS, name))),
        option(SITE, name -> f(SITE, f("number", EQUALS, name))),
        option("events.site", name -> f(EVENTS, f(SITE, f("number", EQUALS, name)))),
        option("status", name -> f("status", EQUALS, name)),
        option("flags", name -> f("flags", EQUALS, name)),
        option("public", name -> f("public", EQUALS, name)),
        option("size", name -> f("size", IN_BIN, name)),
        option("durations", name -> f("durations", IN_BIN, name)),
        option("dates", name -> f("dates", IN_BIN, name)),
        option("duration", name -> f("duration", IN_BIN, name)),
        option("start", name -> f("start", IN_BIN, name)),
        option("lead topic", name -> f("lead topic", f(NAME, EQUALS, name))),
        option("other topics", name -> f("other topics", f(NAME, EQUALS, name))));
  }

  private static Arguments option(String column, Function<String, Filter> filter) {
    return Arguments.of(column, filter);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("columnsThatCanBeFacets")
  void optionsHaveTheNamesOfByAndTheCountsOfTheAggregate(
      String column, Function<String, Filter> filter) {
    JsonNode options = options(facet(path(column)));
    assertFalse(options.isEmpty());

    List<String> expected = new ArrayList<>();
    for (JsonNode group : byGroups(column)) {
      expected.add(group.get(NAME).asText() + "=" + group.get("label").asText());
    }
    List<String> found = new ArrayList<>();
    for (JsonNode option : options) {
      String name = option.get(NAME).asText();
      found.add(name + "=" + option.get("label").asText());
      assertEquals(
          aggregateCount(filter.apply(name)), option.get(COUNT).asInt(), column + " " + name);
    }

    if (TOPICS.equals(column)) {
      assertTrue(found.containsAll(expected), found + " " + expected);
    } else {
      assertEquals(expected, found);
      options.forEach(
          option -> {
            assertTrue(option.get("parent").isNull());
            assertTrue(option.get("definition").isNull());
          });
    }
  }

  private static List<JsonNode> byGroups(String column) {
    JsonNode groups =
        json(schema.cube(STUDY).select(s("_count"), s("_by").as("option").paths(path(column))))
            .get("Study_cube");
    return groups.valueStream().map(g -> g.path("option")).filter(JsonNode::isObject).toList();
  }

  private static Stream<Arguments> columnsWithAFilter() {
    Filter north = f("region", EQUALS, "north");
    Filter home = f("kind", EQUALS, "home");
    Filter heart = f(TOPICS, f(NAME, EQUALS, HEART));
    return Stream.of(
        filtered(
            OTHER_SITES,
            f(OTHER_SITES, north),
            name -> f(OTHER_SITES, north, f("number", EQUALS, name))),
        filtered("visits", f("visits", home), name -> f("visits", home, f("id", EQUALS, name))),
        filtered(
            "events.extra sites",
            f(EVENTS, f("extra sites", north)),
            name -> f(EVENTS, f("extra sites", north, f("number", EQUALS, name)))),
        filtered(TOPICS, heart, name -> and(heart, f(TOPICS, MATCH_ANY_INCLUDING_CHILDREN, name))),
        filtered(
            "lead topic",
            f("lead topic", f(NAME, EQUALS, HEART)),
            name -> f("lead topic", f(NAME, EQUALS, HEART), f(NAME, EQUALS, name))));
  }

  private static Arguments filtered(
      String column, Filter facetFilter, Function<String, Filter> filter) {
    return Arguments.of(column, facetFilter, filter);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("columnsWithAFilter")
  void optionsOfAFilteredFacetHaveTheCountsOfTheAggregate(
      String column, Filter facetFilter, Function<String, Filter> filter) {
    JsonNode options = options(facet(path(column)).where(facetFilter));
    assertFalse(options.isEmpty());
    for (JsonNode option : options) {
      String name = option.get(NAME).asText();
      assertEquals(
          aggregateCount(filter.apply(name)), option.get(COUNT).asInt(), column + " " + name);
    }
  }

  @Test
  void aPlainLinkToAnOntologyIsALinkAndNotATerm() {
    JsonNode options = options(facet(path("other topics")));
    assertEquals(List.of(ASTHMA, HEART), names(options));
    options.forEach(
        option -> {
          assertEquals(1, option.get(COUNT).asInt());
          assertTrue(option.get("parent").isNull());
          assertTrue(option.get("definition").isNull());
        });
    assertRefused("plain link", path(TOPICS), path("lead topic"));
    assertRefused("plain link", path("lead topic"), path(TOPICS));
  }

  @Test
  void aLoopOfParentsCountsEachTermOnce() {
    Map<String, Integer> counts = counts(facet(path("cycle")).timeout(2));
    assertEquals(Map.of("a", 2, "b", 2), counts);
    counts.forEach(
        (term, count) ->
            assertEquals(
                aggregateCount(f("cycle", MATCH_ANY_INCLUDING_CHILDREN, term)), count, term));
  }

  @Test
  void aColumnThatCannotBeAFacetGivesAnError() {
    assertRefused("cannot be a facet", path("note"));
    assertRefused("cannot be a facet", path("id"));
    assertRefused("cannot be a facet", path("plain number"));
    assertRefused("cannot be a facet", path("plain period"));
    assertRefused("cannot be a facet", path("sizes"));
    assertRefused("key of several columns", path(EVENTS));
    assertRefused("key of several columns", schema.facet("Report", path("event")));
    assertRefused("same table", path(SITE), path("related"));
    assertRefused("same table", path(TOPICS), path("events.age"));
    assertRefused("has no column unknown", path("unknown"));
    assertRefused("is not a link", path("note.topics"));
    assertRefused("at least one path");
  }

  @Test
  void existsSeesTheOptionsWithoutCounts() {
    asRole(Privileges.EXISTS);
    JsonNode options = options(facet(path(TOPICS)));
    assertEquals(List.of(HEALTH, LUNG, HEART, ASTHMA), names(options));
    options.forEach(option -> assertFalse(option.has(COUNT)));
  }

  @Test
  void rangeAndAggregatorSeeRoundedCounts() {
    for (Privileges role : List.of(Privileges.RANGE, Privileges.AGGREGATOR)) {
      asRole(role);
      assertEquals(
          Map.of(HEALTH, 10, HEART, 10, LUNG, 10, ASTHMA, 10), counts(facet(path(TOPICS))));
    }
  }

  @Test
  void countSeesExactCountsAndNoLinkedRows() {
    asRole(Privileges.COUNT);
    assertEquals(3, counts(facet(path(TOPICS))).get(HEALTH));
    assertEquals(2, counts(facet(path(EVENT_TOPICS))).get(HEALTH));
    assertEquals(2, counts(facet(path("status"))).get("open"));
    Query sites = facet(path(SITE));
    assertThrows(PermissionDeniedException.class, sites::retrieveJSON);
    Query searched = facet(path(TOPICS)).search("s2");
    assertThrows(PermissionDeniedException.class, searched::retrieveJSON);
  }

  @Test
  void viewerSeesLinkedRowsAndCanSearch() {
    asRole(Privileges.VIEWER);
    assertEquals(2, counts(facet(path(SITE))).get("10"));
    assertEquals(2, counts(facet(path(EVENT_TOPICS))).get(HEALTH));
    assertEquals(1, counts(facet(path(TOPICS)).search("s2")).get(HEART));
  }

  private static void asRole(Privileges role) {
    database.becomeAdmin();
    Username user = new Username(SCHEMA_NAME + "_" + role);
    database.getSchema(SCHEMA_NAME).addMember(user, role.toString());
    database.setActiveUser(user);
  }

  private static void assertRefused(String message, SelectPath... paths) {
    assertRefused(message, facet(paths));
  }

  private static void assertRefused(String message, Query query) {
    MolgenisException refused = assertThrows(MolgenisException.class, query::retrieveJSON);
    assertTrue(refused.getMessage().contains(message), refused.getMessage());
  }

  private static Query facet(SelectPath... paths) {
    return database.getSchema(SCHEMA_NAME).getTable(STUDY).facet(paths);
  }

  private static int aggregateCount(Filter filter) {
    return json(schema.agg(STUDY).select(s(COUNT)).where(filter))
        .get("Study_agg")
        .get(COUNT)
        .asInt();
  }

  private static Map<String, Integer> counts(Query query) {
    Map<String, Integer> result = new LinkedHashMap<>();
    options(query)
        .forEach(option -> result.put(option.get(NAME).asText(), option.get(COUNT).asInt()));
    return result;
  }

  private static List<String> names(JsonNode options) {
    return options.valueStream().map(option -> option.get(NAME).asText()).toList();
  }

  private static JsonNode options(Query query) {
    return json(query).iterator().next();
  }

  private static JsonNode json(Query query) {
    try {
      return new ObjectMapper().readTree(query.retrieveJSON());
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot parse result", e);
    }
  }
}
