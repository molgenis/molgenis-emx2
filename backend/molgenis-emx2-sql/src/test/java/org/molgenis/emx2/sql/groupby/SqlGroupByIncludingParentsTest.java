package org.molgenis.emx2.sql.groupby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.MATCH_ANY_INCLUDING_CHILDREN;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.SelectGroup.group;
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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionDeniedException;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.SelectPath;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlGroupByIncludingParentsTest {

  private static final String SCHEMA_NAME = SqlGroupByIncludingParentsTest.class.getSimpleName();
  private static final String STUDY = "Study";
  private static final String TOPICS = "topics";
  private static final String MAIN_TOPIC = "main topic";
  private static final String LEAD_TOPIC = "lead topic";
  private static final String EVENTS = "events";
  private static final String EVENT_TOPICS = "events.topics";
  private static final String NAME = "name";
  private static final String PARENT = "parent";
  private static final String DEFINITION = "definition";
  private static final String HEALTH = "health";
  private static final String HEART = "heart";
  private static final String LUNG = "lung";
  private static final String ASTHMA = "asthma";
  private static final String COUNT = "_count";
  private static final String BY = "_by";
  private static final String OPTION = "option";

  private static Database database;
  private static Schema schema;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    createTables();
    insertTerms();
    insertRows();
  }

  private static void createTables() {
    schema.create(
        table("Topic").setTableType(TableType.ONTOLOGIES),
        table("Age").setTableType(TableType.ONTOLOGIES),
        table("Cycle").setTableType(TableType.ONTOLOGIES));
    schema.create(
        table(STUDY)
            .add(column("id").setPkey())
            .add(column(TOPICS, ONTOLOGY_ARRAY).setRefTable("Topic"))
            .add(column(MAIN_TOPIC, ONTOLOGY).setRefTable("Topic"))
            .add(column(LEAD_TOPIC, REF).setRefTable("Topic"))
            .add(column("cycle", ONTOLOGY_ARRAY).setRefTable("Cycle"))
            .add(column("related", REF_ARRAY).setRefTable(STUDY))
            .add(column("status", ENUM).setAllowedValues("open", "closed")),
        table("Cohort").setInheritName(STUDY).add(column("design", ONTOLOGY).setRefTable("Topic")),
        table("Event")
            .add(column("study", REF).setRefTable(STUDY).setPkey())
            .add(column(NAME).setPkey())
            .add(column(TOPICS, ONTOLOGY_ARRAY).setRefTable("Topic"))
            .add(column("age", ONTOLOGY).setRefTable("Age")));
    schema
        .getTable(STUDY)
        .getMetadata()
        .add(column(EVENTS, REFBACK).setRefTable("Event").setRefBack("study"));
  }

  private static void insertTerms() {
    schema
        .getTable("Topic")
        .insert(
            row(NAME, HEALTH, "order", 1, "label", "Health", DEFINITION, "All of health"),
            row(NAME, HEART, "order", 3, PARENT, HEALTH),
            row(NAME, LUNG, "order", 2, PARENT, HEALTH),
            row(NAME, ASTHMA, "order", 4, PARENT, LUNG),
            row(NAME, "unused", "order", 5));
    schema.getTable("Age").insert(row(NAME, "child"), row(NAME, "adult"));
    schema.getTable("Cycle").insert(row(NAME, "a", PARENT, "b"), row(NAME, "b", PARENT, "a"));
  }

  private static void insertRows() {
    schema
        .getTable(STUDY)
        .insert(
            row("id", "s1", TOPICS, "heart,asthma", MAIN_TOPIC, HEART)
                .setString(LEAD_TOPIC, HEART)
                .setString("cycle", "a")
                .setString("status", "open"),
            row("id", "s2", TOPICS, HEART, MAIN_TOPIC, ASTHMA)
                .setString(LEAD_TOPIC, ASTHMA)
                .setString("cycle", "b")
                .setString("related", "s1"),
            row("id", "s3"));
    schema.getTable("Cohort").insert(row("id", "c1", TOPICS, LUNG, "design", HEART));
    schema
        .getTable("Event")
        .insert(
            row("study", "s1", NAME, "e1", TOPICS, HEART, "age", "child"),
            row("study", "s1", NAME, "e2", TOPICS, HEART, "age", "child"),
            row("study", "s1", NAME, "e3", TOPICS, LUNG, "age", "adult"),
            row("study", "s3", NAME, "e1", TOPICS, ASTHMA, "age", "adult"));
  }

  @BeforeEach
  void becomeAdmin() {
    database.becomeAdmin();
  }

  private static Stream<Arguments> ontologyPaths() {
    return Stream.of(
        ontologyPath(TOPICS, name -> f(TOPICS, MATCH_ANY_INCLUDING_CHILDREN, name)),
        ontologyPath(MAIN_TOPIC, name -> f(MAIN_TOPIC, MATCH_ANY_INCLUDING_CHILDREN, name)),
        ontologyPath("design", name -> f("design", MATCH_ANY_INCLUDING_CHILDREN, name)),
        ontologyPath(
            EVENT_TOPICS, name -> f(EVENTS, f(TOPICS, MATCH_ANY_INCLUDING_CHILDREN, name))),
        ontologyPath(
            "related.topics", name -> f("related", f(TOPICS, MATCH_ANY_INCLUDING_CHILDREN, name))));
  }

  private static Arguments ontologyPath(String column, Function<String, Filter> filter) {
    return Arguments.of(column, filter);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("ontologyPaths")
  void theCountOfATermIsTheCountOfTheAggregateWithThatTermAndItsChildren(
      String column, Function<String, Filter> filter) {
    Map<String, Integer> counts = counts(groupBy(byParents(path(column))));
    assertFalse(counts.isEmpty());
    for (String term : List.of(HEALTH, HEART, LUNG, ASTHMA)) {
      assertEquals(aggregateCount(filter.apply(term)), counts.getOrDefault(term, 0), term);
    }
  }

  @Test
  void aRowCountsOncePerTermWhenSeveralPathsOrTermsReachIt() {
    assertEquals(
        Map.of(HEALTH, 4, HEART, 2, LUNG, 3, ASTHMA, 2),
        counts(groupBy(byParents(path(TOPICS), path(EVENT_TOPICS)))));
    assertEquals(
        counts(groupBy(byParents(path(TOPICS)))),
        counts(groupBy(byParents(path(TOPICS), path(TOPICS)))));
  }

  @Test
  void withAll_aRowCountsUnderATermThatEveryPathReachesThroughItsChildren() {
    SelectColumn all = byParents(path(TOPICS), path(EVENT_TOPICS)).needsEveryPath(true);
    assertEquals(Map.of(HEALTH, 1, HEART, 1, LUNG, 1), counts(groupBy(all)));
  }

  @Test
  void theTopFilterSelectsRows_andTheFilterOfThePathLimitsTheLinkedRows() {
    Filter child = f(EVENTS, f("age", EQUALS, "child"));
    assertEquals(
        Map.of(HEALTH, 1, HEART, 1, LUNG, 1),
        counts(groupBy(byParents(path(EVENT_TOPICS))).where(child)));
    assertEquals(
        Map.of(HEALTH, 1, HEART, 1),
        counts(groupBy(byParents(path(EVENT_TOPICS, child))).where(child)));
  }

  @Test
  void theRowsWithoutATermStayInTheGroupWithoutAValue() {
    JsonNode groups = groups(groupBy(byParents(path(TOPICS))));
    assertTrue(groups.get(groups.size() - 1).path(OPTION).isNull());
    assertEquals(1, groups.get(groups.size() - 1).get(COUNT).asInt());
  }

  @Test
  void termsComeInTheOrderOfTheOntology_withTheirParentAndDefinition() {
    JsonNode groups = groups(groupBy(byParents(path(TOPICS))));
    assertEquals(List.of(HEALTH, LUNG, HEART, ASTHMA), names(groups));
    JsonNode health = groups.get(0).get(OPTION);
    assertEquals("Health", health.get("label").asText());
    assertEquals("All of health", health.get(DEFINITION).asText());
    assertTrue(health.get(PARENT).isNull());
    assertEquals(HEALTH, groups.get(1).get(OPTION).get(PARENT).asText());

    JsonNode cohorts = groups(schema.groupBy("Cohort").select(s(COUNT), byParents(path(TOPICS))));
    assertEquals(List.of(HEALTH, LUNG), names(cohorts));

    Query onEvents = schema.groupBy(STUDY).select(s(EVENTS, byParents(path(TOPICS)), s(COUNT)));
    List<String> namesPerEvent = new ArrayList<>();
    groups(onEvents)
        .forEach(
            group -> {
              JsonNode option = group.path(EVENTS).path(OPTION);
              if (option.isObject()) {
                namesPerEvent.add(option.get(NAME).asText());
              }
            });
    assertEquals(List.of(HEALTH, LUNG, HEART, ASTHMA), namesPerEvent);
  }

  @Test
  void parentAndDefinitionNeedNoParentsCounted_andAreOnlyInTheAnswerWhenSelected() {
    JsonNode terms = groups(groupBy(by(path(MAIN_TOPIC))));
    assertEquals(List.of(ASTHMA, HEART), names(terms));
    assertEquals(LUNG, terms.get(0).get(OPTION).get(PARENT).asText());

    JsonNode unselected =
        groups(groupBy(s(BY).as(OPTION).paths(path(MAIN_TOPIC)).includingParents(true)));
    assertFalse(unselected.get(0).get(OPTION).has(PARENT));
    assertFalse(unselected.get(0).get(OPTION).has(DEFINITION));
  }

  @Test
  void parentAndDefinitionFollowTheTableAtTheEndOfThePath() {
    for (SelectColumn by :
        List.of(
            by(path(LEAD_TOPIC)),
            by(path(LEAD_TOPIC), path(MAIN_TOPIC)),
            by(path(MAIN_TOPIC), path(LEAD_TOPIC)))) {
      JsonNode asthma = groups(groupBy(by)).get(0).get(OPTION);
      assertEquals(ASTHMA, asthma.get(NAME).asText());
      assertEquals(LUNG, asthma.get(PARENT).asText(), asthma.toString());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"status", "related"})
  void parentAndDefinitionAreNullForWhatIsNoOntologyTerm(String column) {
    JsonNode option = groups(groupBy(by(path(column)))).get(0).get(OPTION);
    assertTrue(option.get(PARENT).isNull(), option.toString());
    assertTrue(option.get(DEFINITION).isNull(), option.toString());
  }

  private static Stream<String> columnsWithoutTerms() {
    return Stream.of("status", LEAD_TOPIC, "related");
  }

  @Test
  void aLevelWithTheParentsCountsOnlyTheLevelsDownToIt() {
    assertEquals(
        Map.of(HEALTH, 3, HEART, 2, LUNG, 2), counts(groupBy(byParents(path(TOPICS)).level(2))));
    assertEquals(Map.of(HEALTH, 3), counts(groupBy(byParents(path(TOPICS)).level(1))));
    assertEquals(
        counts(groupBy(byParents(path(TOPICS)))),
        counts(groupBy(byParents(path(TOPICS)).level(9))));
  }

  @Test
  void theRowsWithoutATermStayInTheGroupWithoutAValueAtALevel() {
    JsonNode groups = groups(groupBy(byParents(path(TOPICS)).level(2)));
    assertTrue(groups.get(groups.size() - 1).path(OPTION).isNull());
    assertEquals(1, groups.get(groups.size() - 1).get(COUNT).asInt());
  }

  @Test
  void namedGroupsTakeTheTermsWithTheirParents() {
    SelectColumn named = byParents(path(TOPICS)).groups(group("breathing", LUNG, ASTHMA));
    assertEquals(Map.of("breathing", 2, HEALTH, 3, HEART, 2), counts(groupBy(named)));
    JsonNode groups = groups(groupBy(named));
    assertEquals(List.of("breathing", HEALTH, HEART), names(groups));
    assertTrue(groups.get(0).get(OPTION).get(PARENT).isNull());
  }

  @Test
  void otherWithTheParentsIsRefused() {
    Query groupBy = groupBy(byParents(path(TOPICS)).groups(group("breathing", LUNG)).other("rest"));
    MolgenisException refused = assertThrows(MolgenisException.class, groupBy::retrieveJSON);
    assertTrue(
        refused.getMessage().contains("'other' cannot go with 'includingParents'"),
        refused.getMessage());
  }

  @Test
  void aLoopOfParentsEnds() {
    Map<String, Integer> counts = counts(groupBy(byParents(path("cycle"))).timeout(2));
    assertEquals(Map.of("a", 2, "b", 2), counts);
    counts.forEach(
        (term, count) ->
            assertEquals(
                aggregateCount(f("cycle", MATCH_ANY_INCLUDING_CHILDREN, term)), count, term));
    assertEquals(counts, counts(groupBy(byParents(path("cycle")).level(1)).timeout(2)));
    assertEquals(Map.of("a", 1, "b", 1), counts(groupBy(by(path("cycle")).level(1)).timeout(2)));
  }

  @ParameterizedTest
  @MethodSource("columnsWithoutTerms")
  void theParentsOfWhatIsNoOntology_areRefused(String column) {
    Query groupBy = groupBy(byParents(path(column)));
    MolgenisException refused = assertThrows(MolgenisException.class, groupBy::retrieveJSON);
    assertTrue(
        refused.getMessage().contains("'includingParents' needs an ontology"),
        refused.getMessage());
  }

  @Test
  void existsSeesTheTermsWithoutCounts() {
    asRole(Privileges.EXISTS);
    Query groupBy = studies().select(s("_exists"), byParents(path(TOPICS)));
    assertEquals(List.of(HEALTH, LUNG, HEART, ASTHMA), names(groups(groupBy)));
    Query counted = studies().select(s(COUNT), byParents(path(TOPICS)));
    assertThrows(PermissionDeniedException.class, counted::retrieveJSON);
  }

  @Test
  void aggregatorSeesRoundedCounts_andCountExactOnes() {
    asRole(Privileges.AGGREGATOR);
    assertEquals(
        Map.of(HEALTH, 10, HEART, 10, LUNG, 10, ASTHMA, 10),
        counts(studies().select(s(COUNT), byParents(path(TOPICS)))));
    asRole(Privileges.COUNT);
    assertEquals(
        Map.of(HEALTH, 3, HEART, 2, LUNG, 2, ASTHMA, 1),
        counts(studies().select(s(COUNT), byParents(path(TOPICS)))));
  }

  private static void asRole(Privileges role) {
    database.becomeAdmin();
    Username user = new Username(SCHEMA_NAME + "_" + role);
    database.getSchema(SCHEMA_NAME).addMember(user, role.toString());
    database.setActiveUser(user);
  }

  private static SelectColumn by(SelectPath... paths) {
    return s(BY, s(PARENT), s(DEFINITION)).as(OPTION).paths(paths);
  }

  private static SelectColumn byParents(SelectPath... paths) {
    return by(paths).includingParents(true);
  }

  private static Query studies() {
    return database.getSchema(SCHEMA_NAME).groupBy(STUDY);
  }

  private static Query groupBy(SelectColumn by) {
    return studies().select(s(COUNT), by);
  }

  private static int aggregateCount(Filter filter) {
    return json(schema.agg(STUDY).select(s("count")).where(filter))
        .get("Study_agg")
        .get("count")
        .asInt();
  }

  private static Map<String, Integer> counts(Query query) {
    Map<String, Integer> result = new LinkedHashMap<>();
    for (JsonNode group : groups(query)) {
      JsonNode option = group.path(OPTION);
      if (option.isObject()) {
        result.put(option.get(NAME).asText(), group.get(COUNT).asInt());
      }
    }
    return result;
  }

  private static List<String> names(JsonNode groups) {
    return groups
        .valueStream()
        .map(group -> group.path(OPTION))
        .filter(JsonNode::isObject)
        .map(option -> option.get(NAME).asText())
        .toList();
  }

  private static JsonNode groups(Query query) {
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
