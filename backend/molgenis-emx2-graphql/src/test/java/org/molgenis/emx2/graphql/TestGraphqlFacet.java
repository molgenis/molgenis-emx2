package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.datamodels.DataModels.Profile.PET_STORE;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionDeniedException;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import org.molgenis.emx2.tasks.TaskServiceInMemory;

class TestGraphqlFacet {
  private static final String SCHEMA_NAME = TestGraphqlFacet.class.getSimpleName();
  private static final String SCHEMA_NAME_LINKED = SCHEMA_NAME + "_linked";
  private static final String SCHEMA_NAME_BASE = SCHEMA_NAME + "_base";
  private static final String COUNT = "count";
  private static final String NAME = "name";
  private static final String STUDY = "Study";

  private static Database database;
  private static GraphqlExecutor graphql;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME_BASE);
    database.dropSchemaIfExists(SCHEMA_NAME_LINKED);
    database.dropSchemaIfExists(SCHEMA_NAME);
    createLinkedSchemas();
    PET_STORE.getImportTask(database, SCHEMA_NAME, "", true).run();
    graphql = new GraphqlExecutor(database.getSchema(SCHEMA_NAME), new TaskServiceInMemory());
  }

  @Test
  void severalFacetsInOneRequestTakeAPathAFilterAndASearch() throws IOException {
    JsonNode data =
        execute(
                graphql,
                """
                {
                  all: Pet_facet(path: ["tags"]) { name label definition parent count }
                  filtered: Pet_facet(path: ["tags"], filter: {name: {equals: "spike"}}) { name count }
                  searched: Pet_facet(path: ["tags"], search: "spike") { name count }
                  nested: Order_facet(path: ["pet.tags"], filter: {pet: {name: {equals: "spike"}}}) {
                    name parent count
                  }
                  pets: Order_facet(path: ["pet"], filter: {pet: {name: {equals: "spike"}}}) {
                    name label count
                  }
                  spike: Order_agg(filter: {pet: {name: {equals: "spike"}}}) { count }
                  red: Pet_agg(filter: {tags: {_match_any_including_children: ["red"]}}) { count }
                }
                """)
            .get("data");

    assertEquals(data.at("/red/count").asInt(), countOf(data.get("all"), "red"));
    assertEquals(1, countOf(data.get("filtered"), "red"));
    assertEquals(1, countOf(data.get("filtered"), "colors"));
    assertEquals(data.get("filtered"), data.get("searched"));
    assertEquals(1, countOf(data.get("nested"), "red"));
    assertEquals(data.at("/spike/count").asInt(), countOf(data.get("pets"), "spike"));
  }

  @Test
  void aLinkAndABooleanOptionGoBackIntoTheFilterWithEquals() throws IOException {
    JsonNode data =
        execute(
                graphql,
                """
                {
                  categories: Pet_facet(path: ["category"]) { name count }
                  complete: Order_facet(path: ["complete"]) { name count }
                  cats: Pet_agg(filter: {category: {equals: [{name: "cat"}]}}) { count }
                  done: Order_agg(filter: {complete: {equals: true}}) { count }
                }
                """)
            .get("data");

    assertEquals(data.at("/cats/count").asInt(), countOf(data.get("categories"), "cat"));
    assertEquals(data.at("/done/count").asInt(), countOf(data.get("complete"), "true"));
  }

  private static void createLinkedSchemas() {
    Schema linked = database.createSchema(SCHEMA_NAME_LINKED);
    linked.create(
        table("Owners")
            .add(column(NAME).setPkey())
            .add(column("kind").setType(ENUM).setAllowedValues("person", "shelter")));
    linked.getTable("Owners").insert(row(NAME, "ann", "kind", "person"));

    Schema base = database.createSchema(SCHEMA_NAME_BASE);
    base.create(
        table("Topic").setTableType(TableType.ONTOLOGIES),
        table("Age").setTableType(TableType.ONTOLOGIES),
        table(STUDY)
            .add(column("id").setPkey())
            .add(
                column("owner")
                    .setType(REF)
                    .setRefSchemaName(SCHEMA_NAME_LINKED)
                    .setRefTable("Owners")),
        table("Event")
            .add(column("study").setType(REF).setRefTable(STUDY).setPkey())
            .add(column(NAME).setPkey())
            .add(column("topics").setType(ONTOLOGY_ARRAY).setRefTable("Topic"))
            .add(column("age").setType(ONTOLOGY).setRefTable("Age")));
    base.getTable(STUDY)
        .getMetadata()
        .add(column("events").setType(REFBACK).setRefTable("Event").setRefBack("study"));
    base.getTable("Topic").insert(row(NAME, "heart"), row(NAME, "lung"));
    base.getTable("Age").insert(row(NAME, "child"), row(NAME, "adult"));
    base.getTable(STUDY).insert(row("id", "s1", "owner", "ann"));
    base.getTable("Event")
        .insert(
            row("study", "s1", NAME, "e1", "topics", "heart", "age", "child"),
            row("study", "s1", NAME, "e2", "topics", "lung", "age", "adult"));
  }

  @Test
  void theDocumentedPathAsAStringAndNestedFiltersRun() throws IOException {
    GraphqlExecutor base = executorFor(SCHEMA_NAME_BASE);
    JsonNode data =
        execute(
                base,
                """
                {
                  same: Study_facet(path: "events.topics", filter: { events: { age: { name: { equals: "child" } } } }) { name count }
                  apart: Study_facet(path: "events.topics", filter: { _and: [{ events: { age: { name: { equals: "child" } } } }] }) { name count }
                }
                """)
            .get("data");

    assertEquals(1, data.get("same").size());
    assertEquals(1, countOf(data.get("same"), "heart"));
    assertEquals(2, data.get("apart").size());
  }

  @Test
  void aCountThatTheUserMayNotSeeGivesTheErrorOfTheCube() throws IOException {
    Username user = new Username(SCHEMA_NAME + "_counter");
    database.getSchema(SCHEMA_NAME_BASE).addMember(user, Privileges.COUNT.toString());
    database.getSchema(SCHEMA_NAME_LINKED).addMember(user, Privileges.EXISTS.toString());
    database.setActiveUser(user);
    try {
      GraphqlExecutor counter = executorFor(SCHEMA_NAME_BASE);
      String options =
          execute(counter, "{ Study_facet(path: \"owner.kind\") { name } }").toString();
      assertTrue(options.contains("\"person\""), options);

      String refusedByCube =
          refusal(counter, "{ Study_cube { _count _by(path: \"owner.kind\") { name } } }");
      String refused = refusal(counter, "{ Study_facet(path: \"owner.kind\") { name count } }");
      String message = "A count needs RANGE on table 'Owners'";
      assertTrue(refusedByCube.endsWith(message), refusedByCube);
      assertTrue(refused.endsWith(message), refused);
    } finally {
      database.becomeAdmin();
    }
  }

  private static String refusal(GraphqlExecutor executor, String query) {
    return assertThrows(PermissionDeniedException.class, () -> execute(executor, query))
        .getMessage();
  }

  private static GraphqlExecutor executorFor(String schemaName) {
    return new GraphqlExecutor(database.getSchema(schemaName), new TaskServiceInMemory());
  }

  @Test
  void invalidPathsAreExplained() {
    assertTrue(errorFor("[\"unknown\"]").contains("Pet has no column unknown"));
    assertTrue(errorFor("[\"name.tags\"]").contains("name of Pet is not a link"));
    assertTrue(errorFor("[\"name\"]").contains("cannot be a facet"));
    assertTrue(errorFor("[\"tags\", \"category\"]").contains("same table"));
    assertTrue(errorFor("[]").contains("at least one path"));
  }

  @Test
  void theCountFieldIsNotThereForExists() throws IOException {
    Username user = new Username(SCHEMA_NAME + "_exists");
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.removeMember(SqlDatabase.ANONYMOUS);
    schema.addMember(user, Privileges.EXISTS.toString());
    database.setActiveUser(user);
    try {
      GraphqlExecutor exists =
          new GraphqlExecutor(database.getSchema(SCHEMA_NAME), new TaskServiceInMemory());
      String options = execute(exists, "{ Pet_facet(path: [\"tags\"]) { name } }").toString();
      assertTrue(options.contains("\"red\""), options);
      MolgenisException refused =
          assertThrows(
              MolgenisException.class,
              () -> execute(exists, "{ Pet_facet(path: [\"tags\"]) { name count } }"));
      assertTrue(refused.getMessage().contains(COUNT), refused.getMessage());
    } finally {
      database.becomeAdmin();
    }
  }

  private static int countOf(JsonNode options, String name) {
    return options
        .valueStream()
        .filter(option -> name.equals(option.get("name").asText()))
        .findFirst()
        .orElseThrow()
        .get(COUNT)
        .asInt();
  }

  private static String errorFor(String path) {
    String query = "{ Pet_facet(path: " + path + ") { name } }";
    return assertThrows(MolgenisException.class, () -> execute(graphql, query)).getMessage();
  }

  private static JsonNode execute(GraphqlExecutor executor, String query) throws IOException {
    return new ObjectMapper()
        .readTree(convertExecutionResultToJson(executor.executeWithoutSession(query)));
  }
}
