package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.sql.SqlQuery.SUM_FIELD;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import graphql.ExecutionResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.json.JsonUtil;
import org.molgenis.emx2.sql.TestDatabaseFactory;

public class TestSumQuery {

  private static final String TEST_SUM_QUERY = "TestSumQuery";
  static Database database;
  static Schema schema;
  private static final String SAMPLES = "Samples";
  private static final String TYPE = "Type";

  private static final String TYPE_ARRAY = "TypeArray";
  private static final String NAME = "Name";
  private static final String GENDER = "Gender";
  private static final String N = "N";

  @BeforeAll
  public static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();

    // createColumn a schema to test with
    schema = database.dropCreateSchema(TEST_SUM_QUERY);

    // createColumn some tables with contents
    final Table typeTable = schema.create(table(TYPE).add(column(NAME).setPkey()));
    typeTable.insert(row(NAME, "Type a"), row(NAME, "Type b"), row(NAME, "Type c"));
    final Table genderTable = schema.create(table(GENDER).add(column(NAME).setPkey()));
    genderTable.insert(row(NAME, "M"), row(NAME, "F"));

    final Table samplesTable =
        schema.create(
            table(
                SAMPLES,
                column("N").setType(INT),
                column(TYPE).setType(REF).setRefTable(TYPE).setPkey(),
                column(TYPE_ARRAY).setType(REF_ARRAY).setRefTable(TYPE),
                column(GENDER).setType(REF).setRefTable(GENDER).setPkey()));

    samplesTable.insert(
        row(N, 23, TYPE, "Type a", GENDER, "M", TYPE_ARRAY, List.of("Type a", "Type b")),
        row(N, 5, TYPE, "Type a", GENDER, "F", TYPE_ARRAY, List.of("Type a")),
        row(N, 2, TYPE, "Type b", GENDER, "M", TYPE_ARRAY, List.of("Type b")),
        row(N, 9, TYPE, "Type b", GENDER, "F", TYPE_ARRAY, List.of("Type a", "Type b")));
  }

  @Test
  public void testSumPerRef() throws JsonProcessingException {
    assertEquals(Map.of("Type a", 28, "Type b", 11), sumPerValue(s(TYPE, s(NAME)), "/type/name"));
  }

  @Test
  public void testSumPerRefArray() throws JsonProcessingException {
    assertEquals(
        Map.of("Type a", 37, "Type b", 34), sumPerValue(s(TYPE_ARRAY, s(NAME)), "/typeArray/name"));
  }

  private static Map<String, Integer> sumPerValue(SelectColumn dimension, String name)
      throws JsonProcessingException {
    Map<String, Integer> sums = new HashMap<>();
    new ObjectMapper()
        .readTree(sumPer(dimension))
        .get("Samples_groupBy")
        .forEach(group -> sums.put(group.at(name).asText(), group.at("/_sum/n").asInt()));
    return sums;
  }

  @Test
  public void testSumPerCombinationOfRefArrayAndRef() throws JsonProcessingException {
    JsonNode groups =
        new ObjectMapper()
            .readTree(sumPer(s(TYPE_ARRAY, s(NAME)), s(TYPE, s(NAME))))
            .get("Samples_groupBy");
    Map<String, Integer> sums = new HashMap<>();
    groups.forEach(
        group ->
            sums.put(
                group.at("/typeArray/name").asText() + "," + group.at("/type/name").asText(),
                group.at("/_sum/n").asInt()));
    assertEquals(
        Map.of("Type a,Type a", 28, "Type a,Type b", 9, "Type b,Type a", 23, "Type b,Type b", 11),
        sums);
  }

  @Test
  public void testCountAndSumPerGroupInGraphql() throws JsonProcessingException {
    GraphqlExecutor graphql = new GraphqlExecutor(schema);
    ExecutionResult result =
        graphql.executeWithoutSession(
            """
            {Samples_groupBy {
              _count
              _sum {
                n
              }
              gender {
                name
              }
            }}
            """);
    JsonNode groups =
        new ObjectMapper()
            .readTree(JsonUtil.getWriter().writeValueAsString(result.toSpecification().get("data")))
            .get("Samples_groupBy");
    assertEquals(
        new ObjectMapper()
            .readTree(
                """
                [
                  {"_count": 2, "_sum": {"n": 14}, "gender": {"name": "F"}},
                  {"_count": 2, "_sum": {"n": 25}, "gender": {"name": "M"}}
                ]
                """),
        groups);
  }

  private static String sumPer(SelectColumn... dimensions) {
    List<SelectColumn> columns = new ArrayList<>(List.of(s(SUM_FIELD, s(N))));
    columns.addAll(List.of(dimensions));
    return schema
        .getTable(SAMPLES)
        .groupBy()
        .select(columns.toArray(SelectColumn[]::new))
        .retrieveJSON();
  }
}
