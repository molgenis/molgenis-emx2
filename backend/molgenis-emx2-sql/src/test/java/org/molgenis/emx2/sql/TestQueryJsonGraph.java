package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.TRIGRAM_SEARCH;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.datamodels.DataModels.Profile.PET_STORE;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.utils.StopWatch;

public class TestQueryJsonGraph {

  static Database db;
  static Schema schema;

  @BeforeAll
  public static void setup() {
    db = TestDatabaseFactory.getTestDatabase();
    String schemaName = TestQueryJsonGraph.class.getSimpleName();
    db.dropSchemaIfExists(schemaName);
    PET_STORE.getImportTask(db, schemaName, "", true).run();
    schema = db.getSchema(schemaName);

    schema.create(
        table("Person")
            .add(column("name").setPkey())
            .add(column("father").setType(REF).setRefTable("Person"))
            .add(column("mother").setType(REF).setRefTable("Person"))
            .add(column("children").setType(REF_ARRAY).setRefTable("Person"))
            .add(column("cousins").setType(REF_ARRAY).setRefTable("Person")));

    schema
        .getTable("Person")
        .insert(
            new Row()
                .set("name", "opa1")
                .set("children", "ma,pa")
                .set("cousins", "opa2"), // sorry for this example
            new Row().set("name", "opa2"),
            new Row().set("name", "oma1"),
            new Row().set("name", "oma2"),
            new Row()
                .set("name", "ma")
                .set("father", "opa2")
                .set("mother", "oma2")
                .set("children", "kind"),
            new Row()
                .set("name", "pa")
                .set("father", "opa1")
                .set("mother", "oma1")
                .set("children", "kind"),
            new Row().set("name", "kind").set("father", "pa").set("mother", "ma"));

    /*
    <pre>
    name | father | mother | children | cousins
    opa1 |        |        | ma,pa    | opa2
    opa2
    oma1
    oma2
    ma   | opa2   | oma2   | kind
    pa   | opa1   | opa1   | kind
    kind | pa     | ma
    </pre>
     */
  }

  @Test
  public void testQuery() {

    StopWatch.print("begin");

    Query s = schema.getTable("Pet").query();
    s.select(s("name"), s("status"), s("category", s("name")));
    String result = s.retrieveJSON();
    System.out.println(result);
    assertTrue(result.contains("spike"));

    s = schema.getTable("Person").query();

    s.select(
        s("name"),
        s("father", s("name"), s("father", s("name")), s("mother", s("name"))),
        s("mother", s("name"), s("father", s("name")), s("mother", s("name"))),
        s("children", s("name"), s("children", s("name"))),
        s("children_agg", s("count")),
        s("cousins", s("name"), s("cousins", s("name"))));

    result = s.retrieveJSON();
    System.out.println(result);
    assertTrue(result.contains("\"children\": [{\"name\": \"kind\"}]}"));

    // smoke test limit offset
    s = schema.getTable("Person").query();
    s.limit(2).offset(1).retrieveJSON();

    StopWatch.print("complete");
  }

  @Test
  public void testSearch() {
    Query s = schema.getTable("Person").query();
    s.select(s("name"));
    s.search("opa");

    String result = s.retrieveJSON();
    System.out.println("search for 'opa':\n " + result);
    assertTrue(result.contains("opa"));

    s = schema.getTable("Person").query();
    s.select(s("name"), s("children", s("name"), s("children", s("name"))), s("father", s("name")));

    s.search("opa");

    result = s.retrieveJSON();
    System.out.println("search for 'opa' also in grandparents:\n " + result);
    assertTrue(result.contains("opa"));

    StopWatch.print("complete");

    s.where(
        f("name", EQUALS, "opa1"),
        f("children", f("name", EQUALS, "ma"), f("children", f("name", EQUALS, "kind"))));

    result = s.retrieveJSON();
    System.out.println(result);
    assertTrue(result.contains("opa1"));

    s.where(f("children", f("children", f("name", EQUALS, "kind"))));
    result = s.retrieveJSON();
    System.out.println(result);
    assertTrue(result.contains("kind"));

    //
    //    s.search("opa");

    // {father : {name: { eq:[opa2]}, mother: {name: {eq: oma1}, father: {name: {eq: opa2}}
    //
    //    s.where(
    //        "name",
    //        eq("pa"),
    //        "father",
    //        Map.of("name", eq("opa2"), "mother", Map.of("name", eq("oma2"))));

    //    s.where("father", "name")
    //        .eq("opa1")
    //        .and("father", "mother", "name")
    //        .eq("opa2")
    //        .and("father", "father", "name")
    //        .eq("opa2");

    StopWatch.print("complete");

    s = schema.query("Person");
    s.select(s("name"));
    s.where(f("name", TRIGRAM_SEARCH, "opa"));

    result = s.retrieveJSON();
    System.out.println();
    assertTrue(result.contains("opa"));
  }

  @Test
  public void testAgg() {
    String aggSchemaName = TestQueryJsonGraph.class.getSimpleName() + "_testAgg";
    db.dropSchemaIfExists(aggSchemaName);
    PET_STORE.getImportTask(db, aggSchemaName, "", true).run();
    Schema aggSchema = db.getSchema(aggSchemaName);

    String json = aggSchema.query("Order_agg", s("max", s("quantity"))).retrieveJSON();
    assertTrue(json.contains("{\"Order_agg\": {\"max\": {\"quantity\": 7}}}"));
  }

  @Test
  public void testGroupedCountRefusesTextColumns() {
    Schema schema = db.dropCreateSchema(TestQueryJsonGraph.class.getSimpleName() + "_texts");
    schema.create(
        table(
            "Test",
            column("id").setPkey(),
            column("tag"),
            column("tag_array").setType(STRING_ARRAY)));
    schema.getTable("Test").insert(row("id", 1, "tag", "blue", "tag_array", "blue"));

    for (String column : List.of("tag", "tag_array")) {
      Query groupBy = schema.groupBy("Test").select(s("_count"), s(column));
      MolgenisException refused =
          assertThrows(MolgenisException.class, groupBy::retrieveJSON, column);
      assertTrue(refused.getMessage().contains("cannot be a dimension"), refused.getMessage());
    }
  }

  @Test
  public void testGroupedCountPerTwoRefsToOneTableCountsEachPair() throws JsonProcessingException {
    ObjectMapper mapper = new ObjectMapper();
    Schema petStore = db.getSchema(TestQueryJsonGraph.class.getSimpleName());
    // create a simple test table to pet store just to make sure
    Table table =
        petStore.create(
            table("testGroupBy")
                .add(column("id").setPkey())
                .add(column("col1").setType(REF).setRefTable("Category"))
                .add(column("col2").setType(REF).setRefTable("Category")));

    table.insert(row("id", "1", "col1", "cat", "col2", "cat"));
    table.insert(row("id", "2", "col1", "cat", "col2", "dog"));
    table.insert(row("id", "3", "col1", "dog", "col2", "cat"));
    table.insert(row("id", "4", "col1", "dog", "col2", "dog"));
    table.insert(row("id", "5", "col1", "dog", "col2", "dog"));

    Map<String, List<Map<String, Object>>> result =
        mapper.readValue(
            table
                .groupBy()
                .select(s("_count"), s("col1", s("name")), s("col2", s("name")))
                .retrieveJSON(),
            Map.class);

    assertEquals(4, result.get("TestGroupBy_groupBy").size());

    assertEquals("cat", ((Map) result.get("TestGroupBy_groupBy").get(0).get("col1")).get("name"));
    assertEquals("cat", ((Map) result.get("TestGroupBy_groupBy").get(0).get("col2")).get("name"));
    assertEquals(1, result.get("TestGroupBy_groupBy").get(0).get("_count"));

    assertEquals("cat", ((Map) result.get("TestGroupBy_groupBy").get(1).get("col1")).get("name"));
    assertEquals("dog", ((Map) result.get("TestGroupBy_groupBy").get(1).get("col2")).get("name"));
    assertEquals(1, result.get("TestGroupBy_groupBy").get(1).get("_count"));

    assertEquals("dog", ((Map) result.get("TestGroupBy_groupBy").get(2).get("col1")).get("name"));
    assertEquals("cat", ((Map) result.get("TestGroupBy_groupBy").get(2).get("col2")).get("name"));
    assertEquals(1, result.get("TestGroupBy_groupBy").get(2).get("_count"));

    assertEquals("dog", ((Map) result.get("TestGroupBy_groupBy").get(3).get("col1")).get("name"));
    assertEquals("dog", ((Map) result.get("TestGroupBy_groupBy").get(3).get("col2")).get("name"));
    assertEquals(2, result.get("TestGroupBy_groupBy").get(3).get("_count"));
  }

  @Test
  public void testGroupedCountPerCompositeRefsWithOneWordNameCountsPerPair()
      throws JsonProcessingException {
    Schema groupBy =
        db.dropCreateSchema(TestQueryJsonGraph.class.getSimpleName() + "_compositeGroupBy");
    groupBy.create(
        table("Resources", column("id").setPkey()),
        table(
            "Instruments",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("name").setPkey()),
        table(
            "Events",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("name").setPkey()),
        table(
            "Records",
            column("resource").setType(REF).setRefTable("Resources").setPkey(),
            column("id").setPkey(),
            column("instrument").setType(REF).setRefTable("Instruments").setRefLink("resource"),
            column("collection event").setType(REF).setRefTable("Events").setRefLink("resource")));
    groupBy.getTable("Resources").insert(row("id", "r1"));
    groupBy
        .getTable("Instruments")
        .insert(row("resource", "r1", "name", "i1"), row("resource", "r1", "name", "i2"));
    groupBy
        .getTable("Events")
        .insert(row("resource", "r1", "name", "e1"), row("resource", "r1", "name", "e2"));
    groupBy
        .getTable("Records")
        .insert(
            row("resource", "r1", "id", "1", "instrument", "i1", "collection event", "e1"),
            row("resource", "r1", "id", "2", "instrument", "i1", "collection event", "e1"),
            row("resource", "r1", "id", "3", "instrument", "i1", "collection event", "e2"),
            row("resource", "r1", "id", "4", "instrument", "i2", "collection event", "e2"));

    Map<String, List<Map<String, Object>>> result =
        new ObjectMapper()
            .readValue(
                groupBy
                    .getTable("Records")
                    .groupBy()
                    .select(
                        s("_count"), s("instrument", s("name")), s("collection event", s("name")))
                    .retrieveJSON(),
                Map.class);

    List<Map<String, Object>> groups = result.get("Records_groupBy");
    assertEquals(3, groups.size());
    assertEquals(2, groups.get(0).get("_count"));
    assertEquals("i1", ((Map) groups.get(0).get("instrument")).get("name"));
    assertEquals("e1", ((Map) groups.get(0).get("collectionEvent")).get("name"));
    assertEquals(1, groups.get(1).get("_count"));
    assertEquals(1, groups.get(2).get("_count"));
  }
}
