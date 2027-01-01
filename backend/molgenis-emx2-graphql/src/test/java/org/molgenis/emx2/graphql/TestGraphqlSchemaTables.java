package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.graphql.GraphqlExecutor.convertExecutionResultToJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import graphql.ExecutionResult;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.ColumnDisplay;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestGraphqlSchemaTables {

  private static final String PARENT_SCHEMA =
      TestGraphqlSchemaTables.class.getSimpleName() + "Parent";
  private static final String CHILD_SCHEMA =
      TestGraphqlSchemaTables.class.getSimpleName() + "Child";
  private static final String PARENT_TABLE = "Shape type";
  private static final String PARENT_TABLE_ID = "ShapeType";
  private static final String PARENT_COLUMN = "name";
  private static final String CHILD_TABLE = "MyShape";
  private static final String CHILD_COLUMN = "surface";
  private static final String NON_INHERITING_TABLE = "Note";
  private static final String NON_INHERITING_COLUMN = "id";
  private static final String LINK_TABLE = "Link";
  private static final String LINK_REF_COLUMN = "note";
  private static final String LINK_LABEL_COLUMN = "label";
  private static final String DISPLAY_TABLE = "Described";
  private static final String DISPLAY_TITLE_COLUMN = "headline";
  private static final String DISPLAY_REF_COLUMN = "target";
  private static final String DISPLAY_QUERY = "{_schema{tables{name,columns{name,display}}}}";
  private static final String TABLES_QUERY =
      "{_schema{tables{name,inheritName,inheritSchemaName,inheritId,rowLabelTemplate,columns{name,inherited}}}}";

  private static final String DIAMOND_SCHEMA =
      TestGraphqlSchemaTables.class.getSimpleName() + "Diamond";
  private static final String DIAMOND_QUERY =
      "{_schema{tables{name,tableType,inheritName,inheritNames,columns{name,columnType,key,inherited}}}}";

  private static GraphqlExecutor graphql;
  private static GraphqlExecutor diamondGraphql;
  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(CHILD_SCHEMA);
    database.dropSchemaIfExists(PARENT_SCHEMA);
    Schema parent = database.createSchema(PARENT_SCHEMA);
    parent.create(
        table(PARENT_TABLE).add(column(PARENT_COLUMN).setPkey().setDisplay(ColumnDisplay.TITLE)));
    Schema child = database.createSchema(CHILD_SCHEMA);
    child.create(
        table(CHILD_TABLE)
            .setInheritName(PARENT_TABLE)
            .setImportSchema(PARENT_SCHEMA)
            .add(column(CHILD_COLUMN)));
    child.create(table(NON_INHERITING_TABLE).add(column(NON_INHERITING_COLUMN).setPkey()));
    child.create(
        table(LINK_TABLE)
            .add(
                column(LINK_REF_COLUMN)
                    .setType(REF)
                    .setRefTable(NON_INHERITING_TABLE)
                    .setRequired(true)
                    .setKey(1))
            .add(column(LINK_LABEL_COLUMN).setRequired(true).setKey(1)));
    child.create(
        table(DISPLAY_TABLE)
            .add(column("id").setPkey())
            .add(column(DISPLAY_TITLE_COLUMN).setDisplay(ColumnDisplay.SUBTITLE))
            .add(
                column(DISPLAY_REF_COLUMN)
                    .setType(REF_ARRAY)
                    .setRefTable(NON_INHERITING_TABLE)
                    .setDisplay(ColumnDisplay.CARDS)));
    graphql = new GraphqlExecutor(child);

    Schema diamond = database.dropCreateSchema(DIAMOND_SCHEMA);
    diamond.create(table("Root").add(column("id").setPkey()));
    diamond.create(table("Left").setInheritName("Root").add(column("leftColumn")));
    diamond.create(table("Right").setInheritName("Root").add(column("rightColumn")));
    diamond.create(table("Bottom").setInheritNames("Left", "Right").add(column("bottomColumn")));
    diamondGraphql = new GraphqlExecutor(diamond);
  }

  @Test
  void schemaReturnsAllParentsAndTheFirstAsInheritName() throws IOException {
    JsonNode bottom = tableByName(executeDiamond(DIAMOND_QUERY), "Bottom");
    assertParentsAreLeftAndRight(bottom);
    assertTrue(isInherited(bottom, "leftColumn"), bottom.toString());
    assertTrue(isInherited(bottom, "rightColumn"), bottom.toString());
    assertFalse(isInherited(bottom, "bottomColumn"), bottom.toString());
  }

  @Test
  void diamondReadFromSchemaAndSentBackThroughChangeKeepsBothParents() throws IOException {
    JsonNode before = executeDiamond(DIAMOND_QUERY);
    assertParentsAreLeftAndRight(tableByName(before, "Bottom"));
    List<Map<?, ?>> diamond = new ArrayList<>();
    for (String tableName : List.of("Root", "Left", "Right", "Bottom")) {
      diamond.add(withoutInheritedColumns(tableByName(before, tableName)));
    }

    executeDiamond(
        "mutation change($tables:[MolgenisTableInput]){change(tables:$tables){message}}",
        Map.of("tables", diamond));

    assertParentsAreLeftAndRight(tableByName(executeDiamond(DIAMOND_QUERY), "Bottom"));
    TableMetadata metadata =
        database.getSchema(DIAMOND_SCHEMA).getMetadata().getTableMetadata("Bottom");
    assertNull(metadata.getLocalColumn("leftColumn"));
    assertNull(metadata.getLocalColumn("rightColumn"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {"OnlyInheritName|''", "EmptyInheritNames|,inheritNames:[]"})
  void changeWithInheritNameCreatesSubclass(String tableName, String inheritNames)
      throws IOException {
    executeDiamond(
        "mutation{change(tables:[{name:\"%s\",inheritName:\"Left\"%s}]){message}}"
            .formatted(tableName, inheritNames));

    JsonNode created = tableByName(executeDiamond(DIAMOND_QUERY), tableName);
    assertEquals("Left", created.path(GraphqlConstants.INHERIT_NAME).asText());
    assertTrue(isInherited(created, "leftColumn"), created.toString());
  }

  @Test
  void changeWithLongerInheritNamesAddsTheParent() throws IOException {
    String change = "mutation{change(tables:[{name:\"Later\",inheritNames:[%s]}]){message}}";
    executeDiamond(change.formatted("\"Left\""));
    assertFalse(
        isInParents(tableByName(executeDiamond(DIAMOND_QUERY), "Later"), "Right"), "not yet added");

    executeDiamond(change.formatted("\"Left\",\"Right\""));

    assertParentsAreLeftAndRight(tableByName(executeDiamond(DIAMOND_QUERY), "Later"));
    assertThrows(MolgenisException.class, () -> executeDiamond(change.formatted("\"Right\"")));
    assertParentsAreLeftAndRight(tableByName(executeDiamond(DIAMOND_QUERY), "Later"));
  }

  private static boolean isInParents(JsonNode table, String parentName) {
    return table.path("inheritNames").toString().contains(parentName);
  }

  private static Map<?, ?> withoutInheritedColumns(JsonNode table) {
    Iterator<JsonNode> columns = table.path(GraphqlConstants.COLUMNS).iterator();
    while (columns.hasNext()) {
      ObjectNode column = (ObjectNode) columns.next();
      if (column.remove(GraphqlConstants.INHERITED).asBoolean()) {
        columns.remove();
      }
    }
    return new ObjectMapper().convertValue(table, Map.class);
  }

  private static void assertParentsAreLeftAndRight(JsonNode table) {
    assertEquals("Left", table.path(GraphqlConstants.INHERIT_NAME).asText(), table.toString());
    assertEquals("[\"Left\",\"Right\"]", table.path("inheritNames").toString(), table.toString());
  }

  @Test
  void schemaReturnsInheritSchemaName() throws IOException {
    JsonNode child = tableByName(execute(TABLES_QUERY), CHILD_TABLE);
    assertEquals(PARENT_TABLE, child.get(GraphqlConstants.INHERIT_NAME).asText());
    assertEquals(PARENT_SCHEMA, child.get(GraphqlConstants.INHERIT_SCHEMA_NAME).asText());
  }

  @Test
  void schemaReturnsNullInheritSchemaNameForNonInheritingTable() throws IOException {
    JsonNode note = tableByName(execute(TABLES_QUERY), NON_INHERITING_TABLE);
    JsonNode inheritSchemaName = note.path(GraphqlConstants.INHERIT_SCHEMA_NAME);
    assertTrue(inheritSchemaName.isMissingNode() || inheritSchemaName.isNull(), note.toString());
  }

  @Test
  void changeMutationPreservesInheritSchemaName() throws IOException {
    assertEquals(
        PARENT_SCHEMA,
        tableByName(execute(TABLES_QUERY), CHILD_TABLE)
            .get(GraphqlConstants.INHERIT_SCHEMA_NAME)
            .asText());

    execute(
        """
        mutation{change(tables:[
          {name:"MyShape",inheritName:"%s",inheritSchemaName:"%s",columns:[{name:"surface"}]},
          {name:"Note"}
        ]){message}}"""
            .formatted(PARENT_TABLE, PARENT_SCHEMA));

    assertEquals(
        PARENT_SCHEMA,
        tableByName(execute(TABLES_QUERY), CHILD_TABLE)
            .get(GraphqlConstants.INHERIT_SCHEMA_NAME)
            .asText());
  }

  @Test
  void schemaReturnsPascalCaseInheritIdForInheritingTable() throws IOException {
    JsonNode child = tableByName(execute(TABLES_QUERY), CHILD_TABLE);
    assertEquals(
        PARENT_TABLE_ID, child.path(GraphqlConstants.INHERIT_ID).asText(), child.toString());
  }

  @Test
  void schemaReturnsNoInheritIdForNonInheritingTable() throws IOException {
    JsonNode note = tableByName(execute(TABLES_QUERY), NON_INHERITING_TABLE);
    JsonNode inheritId = note.path(GraphqlConstants.INHERIT_ID);
    assertTrue(inheritId.isMissingNode() || inheritId.isNull(), note.toString());
  }

  @Test
  void schemaMarksOnlyParentColumnsInheritedForInheritingTable() throws IOException {
    JsonNode child = tableByName(execute(TABLES_QUERY), CHILD_TABLE);
    assertTrue(isInherited(child, PARENT_COLUMN), child.toString());
    assertFalse(isInherited(child, CHILD_COLUMN), child.toString());
  }

  @Test
  void schemaMarksNoColumnInheritedForNonInheritingTable() throws IOException {
    JsonNode note = tableByName(execute(TABLES_QUERY), NON_INHERITING_TABLE);
    assertFalse(isInherited(note, NON_INHERITING_COLUMN), note.toString());
  }

  @Test
  void schemaExposesRowLabelTemplateForSingleColumnKey() throws IOException {
    JsonNode note = tableByName(execute(TABLES_QUERY), NON_INHERITING_TABLE);
    assertEquals(
        "${" + NON_INHERITING_COLUMN + "}", note.get("rowLabelTemplate").asText(), note.toString());
  }

  @Test
  void schemaExposesRowLabelTemplateForCompositeKeyWithReference() throws IOException {
    JsonNode link = tableByName(execute(TABLES_QUERY), LINK_TABLE);
    assertEquals(
        "${" + LINK_REF_COLUMN + "." + NON_INHERITING_COLUMN + "} ${" + LINK_LABEL_COLUMN + "}",
        link.get("rowLabelTemplate").asText(),
        link.toString());
  }

  @Test
  void schemaExposesDisplayAndKeepsItThroughChange() throws IOException {
    JsonNode described = tableByName(execute(DISPLAY_QUERY), DISPLAY_TABLE);
    assertEquals("SUBTITLE", columnField(described, DISPLAY_TITLE_COLUMN, "display"));
    assertEquals("CARDS", columnField(described, DISPLAY_REF_COLUMN, "display"));
    assertEquals("", columnField(described, "id", "display"));
    assertEquals(
        "TITLE",
        columnField(tableByName(execute(DISPLAY_QUERY), CHILD_TABLE), PARENT_COLUMN, "display"));

    execute(
        """
        mutation{change(tables:[{name:"%s",columns:[
          {name:"id",key:1},
          {name:"%s",display:"title"},
          {name:"%s",columnType:"REF_ARRAY",refTableName:"%s",display:"links"}
        ]}]){message}}"""
            .formatted(
                DISPLAY_TABLE, DISPLAY_TITLE_COLUMN, DISPLAY_REF_COLUMN, NON_INHERITING_TABLE));

    described = tableByName(execute(DISPLAY_QUERY), DISPLAY_TABLE);
    assertEquals("TITLE", columnField(described, DISPLAY_TITLE_COLUMN, "display"));
    assertEquals("LINKS", columnField(described, DISPLAY_REF_COLUMN, "display"));

    execute(
        """
        mutation{change(tables:[{name:"%s",columns:[
          {name:"id",key:1},
          {name:"%s",display:""},
          {name:"%s",columnType:"REF_ARRAY",refTableName:"%s",display:" "}
        ]}]){message}}"""
            .formatted(
                DISPLAY_TABLE, DISPLAY_TITLE_COLUMN, DISPLAY_REF_COLUMN, NON_INHERITING_TABLE));

    described = tableByName(execute(DISPLAY_QUERY), DISPLAY_TABLE);
    assertEquals("", columnField(described, DISPLAY_TITLE_COLUMN, "display"));
    assertEquals("", columnField(described, DISPLAY_REF_COLUMN, "display"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "STRING|display:\"grid\"|Unknown display 'grid'",
        "HEADING|display:\"title\"|display"
      })
  void invalidDisplayIsRefusedNamingTableAndColumnThroughChangeTables(
      String type, String field, String reason) throws IOException {
    String column = "bad" + type;
    String mutation =
        """
        mutation{change(tables:[{name:"%s",columns:[
          {name:"%s",columnType:"%s",%s}
        ]}]){message}}"""
            .formatted(DISPLAY_TABLE, column, type, field);

    MolgenisException e = assertThrows(MolgenisException.class, () -> execute(mutation));

    assertTrue(e.getMessage().contains(reason), e.getMessage());
    assertTrue(e.getMessage().contains(DISPLAY_TABLE), e.getMessage());
    assertTrue(e.getMessage().contains(column), e.getMessage());
    assertFalse(execute(DISPLAY_QUERY).toString().contains(column));
  }

  @ParameterizedTest
  @CsvSource({"alterString,STRING,cards"})
  void invalidDisplayOnAnExistingColumnIsRefusedAndLeavesItUnchanged(
      String column, String type, String value) throws IOException {
    execute(
        """
        mutation{change(tables:[{name:"%s",columns:[{name:"%s",columnType:"%s"}]}]){message}}"""
            .formatted(DISPLAY_TABLE, column, type));
    String alter =
        """
        mutation{change(columns:[{table:"%s",name:"%s",oldName:"%s",columnType:"%s",display:"%s"}]){message}}"""
            .formatted(DISPLAY_TABLE, column, column, type, value);

    MolgenisException e = assertThrows(MolgenisException.class, () -> execute(alter));

    assertTrue(e.getMessage().contains(DISPLAY_TABLE), e.getMessage());
    assertTrue(e.getMessage().contains(column), e.getMessage());
    assertEquals(
        "", columnField(tableByName(execute(DISPLAY_QUERY), DISPLAY_TABLE), column, "display"));
  }

  private static String columnField(JsonNode table, String columnName, String field) {
    for (JsonNode column : table.path(GraphqlConstants.COLUMNS)) {
      if (columnName.equals(column.path(GraphqlConstants.NAME).asText())) {
        return column.path(field).asText();
      }
    }
    return fail("column '" + columnName + "' not found in table " + table);
  }

  private static boolean isInherited(JsonNode table, String columnName) {
    for (JsonNode column : table.path(GraphqlConstants.COLUMNS)) {
      if (columnName.equals(column.path(GraphqlConstants.NAME).asText())) {
        return column.path(GraphqlConstants.INHERITED).asBoolean();
      }
    }
    return fail("column '" + columnName + "' not found in table " + table);
  }

  private static JsonNode tableByName(JsonNode data, String tableName) {
    for (JsonNode table : data.at("/_schema/tables")) {
      if (tableName.equals(table.path("name").asText())) {
        return table;
      }
    }
    return fail("table '" + tableName + "' not found in _schema");
  }

  private JsonNode execute(String query) throws IOException {
    return toData(graphql.executeWithoutSession(query));
  }

  private JsonNode executeDiamond(String query) throws IOException {
    return toData(diamondGraphql.executeWithoutSession(query));
  }

  private JsonNode executeDiamond(String query, Map<String, Object> variables) throws IOException {
    return toData(diamondGraphql.executeWithoutSession(query, variables));
  }

  private static JsonNode toData(ExecutionResult executionResult) throws IOException {
    String result = convertExecutionResultToJson(executionResult);
    JsonNode node = new ObjectMapper().readTree(result);
    if (node.get("errors") != null) {
      throw new MolgenisException(node.get("errors").get(0).get("message").asText());
    }
    return node.get("data");
  }
}
