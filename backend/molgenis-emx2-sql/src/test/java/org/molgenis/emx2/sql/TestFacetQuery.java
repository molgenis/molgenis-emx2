package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.Username;

class TestFacetQuery {
  private static final String SCHEMA_NAME = TestFacetQuery.class.getSimpleName();
  private static final SelectColumn TOPICS = s("topics");
  private static final SelectColumn EVENT_TOPICS = s("events", s("topics"));

  private static Database database;
  private static Schema schema;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table("Study")
            .add(column("id").setPkey())
            .add(column("topics", ONTOLOGY_ARRAY).setRefTable("Topic"))
            .add(column("main topic", ONTOLOGY).setRefTable("Topic"))
            .add(column("related", REF_ARRAY).setRefTable("Study"))
            .add(column("site", REF).setRefTable("Site"))
            .add(column("other sites", REF_ARRAY).setRefTable("Site")),
        table("Site").add(column("number", INT).setPkey()),
        table("Cohort")
            .setInheritName("Study")
            .add(column("design", ONTOLOGY).setRefTable("Topic")),
        table("Event")
            .add(column("study", REF).setRefTable("Study").setPkey())
            .add(column("name").setPkey())
            .add(column("topics", ONTOLOGY_ARRAY).setRefTable("Topic"))
            .add(column("age", ONTOLOGY).setRefTable("Age"))
            .add(column("site", REF).setRefTable("Site")),
        table("Report").add(column("id").setPkey()).add(column("event", REF).setRefTable("Event")));
    schema
        .getTable("Study")
        .getMetadata()
        .add(column("events", REFBACK).setRefTable("Event").setRefBack("study"));

    schema
        .getTable("Topic")
        .insert(
            row("name", "health", "order", 1, "label", "Health", "definition", "All of health"),
            row("name", "heart", "order", 3, "parent", "health"),
            row("name", "lung", "order", 2, "parent", "health"),
            row("name", "asthma", "order", 4, "parent", "lung"),
            row("name", "unused", "order", 5));
    schema.getTable("Site").insert(row("number", 2), row("number", 10), row("number", 30));
    schema.getTable("Age").insert(row("name", "child"), row("name", "adult"));
    schema
        .getTable("Study")
        .insert(
            row("id", "s1", "topics", "heart,asthma", "main topic", "heart", "site", 10),
            row("id", "s2", "topics", "heart", "main topic", "asthma", "related", "s1", "site", 10),
            row("id", "s3", "site", 2, "other sites", "2,10"));
    schema.getTable("Cohort").insert(row("id", "c1", "topics", "lung", "design", "heart"));
    schema
        .getTable("Event")
        .insert(
            row("study", "s1", "name", "e1", "topics", "heart", "age", "child", "site", 2),
            row("study", "s1", "name", "e2", "topics", "heart", "age", "child", "site", 2),
            row("study", "s1", "name", "e3", "topics", "lung", "age", "adult", "site", 10),
            row("study", "s3", "name", "e1", "topics", "asthma", "age", "adult"));
  }

  @AfterEach
  void becomeAdmin() {
    database.becomeAdmin();
  }

  @Test
  void shouldCountTermsInUseIncludingAncestors() {
    assertEquals(
        Map.of("health", 3, "heart", 2, "lung", 2, "asthma", 1), counts(facet().select(TOPICS)));
    assertEquals(
        Map.of("health", 2, "heart", 1, "lung", 1, "asthma", 1),
        counts(facet().select(s("main topic"))));
  }

  @Test
  void shouldReturnOptionDetailsInOntologyOrder() {
    JsonNode options = options(facet().select(TOPICS));
    assertEquals(
        List.of("health", "lung", "heart", "asthma"),
        options.valueStream().map(option -> option.get("name").asText()).toList());
    assertEquals("Health", options.get(0).get("label").asText());
    assertEquals("All of health", options.get(0).get("definition").asText());
    assertTrue(options.get(0).get("parent").isNull());
    assertEquals("health", options.get(1).get("parent").asText());
  }

  @Test
  void shouldCountRowsAndNotReferencedRows() {
    assertEquals(
        Map.of("health", 2, "heart", 1, "lung", 2, "asthma", 1),
        counts(facet().select(EVENT_TOPICS)));
  }

  @Test
  void shouldFollowRefAndRefArray() {
    assertEquals(
        Map.of("health", 1, "heart", 1, "lung", 1, "asthma", 1),
        counts(facet().select(s("related", s("topics")))));
    assertEquals(
        Map.of("health", 3, "heart", 3, "lung", 3, "asthma", 3),
        counts(schema.facet("Event").select(s("study", s("topics")))));
  }

  @Test
  void shouldCountRowOnceWhenSeveralPathsHaveTheTerm() {
    assertEquals(
        Map.of("health", 4, "heart", 2, "lung", 3, "asthma", 2),
        counts(facet().select(TOPICS, EVENT_TOPICS)));
  }

  @Test
  void shouldIncludeSubclassColumnsAndCountOnSubclass() {
    assertEquals(Map.of("health", 1, "heart", 1), counts(facet().select(s("design"))));
    assertEquals(Map.of("health", 1, "lung", 1), counts(schema.facet("Cohort").select(TOPICS)));
  }

  @Test
  void shouldApplyFilterAndSearch() {
    assertEquals(
        Map.of("health", 1, "heart", 1),
        counts(facet().select(TOPICS).where(f("id", EQUALS, "s2"))));
    assertEquals(Map.of("health", 1, "heart", 1), counts(facet().select(TOPICS).search("s2")));
    assertEquals(Map.of(), counts(facet().select(TOPICS).where(f("id", EQUALS, "none"))));
  }

  @Test
  void shouldApplyNestedFilterToTheReferencedRowThatHasTheTerm() {
    Filter child = f("events", f("age", EQUALS, "child"));

    Map<String, Integer> sameRow = counts(facet().select(EVENT_TOPICS).where(child));
    assertEquals(Map.of("health", 1, "heart", 1), sameRow);

    Map<String, Integer> independent = counts(facet().select(EVENT_TOPICS).where(and(child)));
    assertEquals(Map.of("health", 1, "heart", 1, "lung", 1), independent);
  }

  @Test
  void shouldEqualAggregateCountWithTheOptionAddedToTheFilter() {
    Filter child = f("age", EQUALS, "child");
    Map<String, Integer> counts = counts(facet().select(EVENT_TOPICS).where(f("events", child)));
    for (String term : List.of("health", "heart", "lung", "asthma")) {
      Filter added = f("events", child, f("topics", MATCH_ANY_INCLUDING_CHILDREN, term));
      int expected =
          json(schema.agg("Study").select(s("count")).where(added), "Study_agg")
              .get("count")
              .asInt();
      assertEquals(expected, counts.getOrDefault(term, 0), term);
    }
  }

  @Test
  void shouldCountReferencedRowsInKeyOrder() {
    JsonNode options = options(facet().select(s("site")));
    assertEquals(
        List.of("2", "10"),
        options.valueStream().map(option -> option.get("name").asText()).toList());
    assertTrue(options.get(0).get("label").isNull());
    assertTrue(options.get(0).get("parent").isNull());
    assertEquals(Map.of("2", 1, "10", 2), counts(facet().select(s("site"))));
    assertEquals(Map.of("2", 1, "10", 1), counts(facet().select(s("other sites"))));
    assertEquals(Map.of("s1", 1), counts(facet().select(s("related"))));
  }

  @Test
  void shouldCountRowOnceWhenSeveralPathsReferToTheSameRow() {
    assertEquals(Map.of("2", 1, "10", 3), counts(facet().select(s("site"), s("other sites"))));
    assertEquals(Map.of("2", 1, "10", 1), counts(facet().select(s("events", s("site")))));
  }

  @Test
  void shouldApplyNestedFilterToTheRowThatHoldsTheReference() {
    Filter adult = f("age", EQUALS, "adult");
    Map<String, Integer> counts =
        counts(facet().select(s("events", s("site"))).where(f("events", adult)));
    assertEquals(Map.of("10", 1), counts);

    for (int site : List.of(2, 10)) {
      Filter added = f("events", adult, f("site", f("number", EQUALS, site)));
      int expected =
          json(schema.agg("Study").select(s("count")).where(added), "Study_agg")
              .get("count")
              .asInt();
      assertEquals(expected, counts.getOrDefault(String.valueOf(site), 0), "site " + site);
    }
  }

  @Test
  void shouldRejectReferencesWithoutASingleKeyColumn() {
    Query compositeKey = schema.facet("Report").select(s("event"));
    assertThrows(MolgenisException.class, compositeKey::retrieveJSON);
    Query refback = facet().select(s("events"));
    assertThrows(MolgenisException.class, refback::retrieveJSON);
    Query differentTables = facet().select(s("site"), s("related"));
    assertThrows(MolgenisException.class, differentTables::retrieveJSON);
  }

  @Test
  void shouldRejectInvalidPaths() {
    assertThrows(MolgenisException.class, () -> facet().retrieveJSON());
    assertThrows(MolgenisException.class, () -> facet().select(s("id")).retrieveJSON());
    assertThrows(MolgenisException.class, () -> facet().select(s("unknown")).retrieveJSON());
    assertThrows(
        MolgenisException.class,
        () -> facet().select(TOPICS, s("events", s("age"))).retrieveJSON());
  }

  @Test
  void shouldRequireCountForOwnColumnsAndViewerForReferencedTables() {
    asRole(Privileges.AGGREGATOR);
    assertThrows(MolgenisException.class, () -> facet().select(TOPICS).retrieveJSON());

    asRole(Privileges.COUNT);
    assertEquals(3, counts(facet().select(TOPICS)).get("health"));
    assertThrows(MolgenisException.class, () -> facet().select(EVENT_TOPICS).retrieveJSON());
    assertThrows(MolgenisException.class, () -> facet().select(s("site")).retrieveJSON());

    asRole(Privileges.VIEWER);
    assertEquals(2, counts(facet().select(s("site"))).get("10"));
    assertEquals(2, counts(facet().select(EVENT_TOPICS)).get("health"));
  }

  private static void asRole(Privileges role) {
    database.becomeAdmin();
    Username user = new Username(SCHEMA_NAME + "_" + role);
    database.getSchema(SCHEMA_NAME).addMember(user, role.toString());
    database.setActiveUser(user);
  }

  private static Query facet() {
    return database.getSchema(SCHEMA_NAME).facet("Study");
  }

  private static Map<String, Integer> counts(Query query) {
    Map<String, Integer> result = new LinkedHashMap<>();
    options(query)
        .forEach(option -> result.put(option.get("name").asText(), option.get("count").asInt()));
    return result;
  }

  private static JsonNode options(Query query) {
    return json(query, query.getSelect().getColumn());
  }

  private static JsonNode json(Query query, String field) {
    try {
      return new ObjectMapper().readTree(query.retrieveJSON()).get(field);
    } catch (IOException e) {
      throw new MolgenisException("Cannot parse result", e);
    }
  }
}
