package org.molgenis.emx2.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.io.IOException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.ColumnDisplay;
import org.molgenis.emx2.ColumnRole;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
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
  private static final String ROLE_TABLE = "Described";
  private static final String ROLE_TITLE_COLUMN = "headline";
  private static final String ROLE_REF_COLUMN = "target";
  private static final String ROLE_DISPLAY_QUERY =
      "{_schema{tables{name,columns{name,role,display}}}}";
  private static final String TABLES_QUERY =
      "{_schema{tables{name,inheritName,inheritSchemaName,inheritId,rowLabelTemplate,columns{name,inherited}}}}";

  private static GraphqlExecutor graphql;

  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(CHILD_SCHEMA);
    database.dropSchemaIfExists(PARENT_SCHEMA);
    Schema parent = database.createSchema(PARENT_SCHEMA);
    parent.create(
        table(PARENT_TABLE).add(column(PARENT_COLUMN).setPkey().setRole(ColumnRole.TITLE)));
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
        table(ROLE_TABLE)
            .add(column("id").setPkey())
            .add(column(ROLE_TITLE_COLUMN).setRole(ColumnRole.SUBTITLE))
            .add(
                column(ROLE_REF_COLUMN)
                    .setType(REF_ARRAY)
                    .setRefTable(NON_INHERITING_TABLE)
                    .setDisplay(ColumnDisplay.CARDS)));
    graphql = new GraphqlExecutor(child);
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
  void schemaExposesRoleAndDisplayAndKeepsThemThroughChange() throws IOException {
    JsonNode described = tableByName(execute(ROLE_DISPLAY_QUERY), ROLE_TABLE);
    assertEquals("SUBTITLE", columnField(described, ROLE_TITLE_COLUMN, "role"));
    assertEquals("CARDS", columnField(described, ROLE_REF_COLUMN, "display"));
    assertEquals("", columnField(described, "id", "role"));
    assertEquals("", columnField(described, ROLE_TITLE_COLUMN, "display"));
    assertEquals(
        "TITLE",
        columnField(tableByName(execute(ROLE_DISPLAY_QUERY), CHILD_TABLE), PARENT_COLUMN, "role"));

    execute(
        """
        mutation{change(tables:[{name:"%s",columns:[
          {name:"id",key:1},
          {name:"%s",role:"title"},
          {name:"%s",columnType:"REF_ARRAY",refTableName:"%s",display:"links"}
        ]}]){message}}"""
            .formatted(ROLE_TABLE, ROLE_TITLE_COLUMN, ROLE_REF_COLUMN, NON_INHERITING_TABLE));

    described = tableByName(execute(ROLE_DISPLAY_QUERY), ROLE_TABLE);
    assertEquals("TITLE", columnField(described, ROLE_TITLE_COLUMN, "role"));
    assertEquals("LINKS", columnField(described, ROLE_REF_COLUMN, "display"));

    execute(
        """
        mutation{change(tables:[{name:"%s",columns:[
          {name:"id",key:1},
          {name:"%s",role:""},
          {name:"%s",columnType:"REF_ARRAY",refTableName:"%s",display:" "}
        ]}]){message}}"""
            .formatted(ROLE_TABLE, ROLE_TITLE_COLUMN, ROLE_REF_COLUMN, NON_INHERITING_TABLE));

    described = tableByName(execute(ROLE_DISPLAY_QUERY), ROLE_TABLE);
    assertEquals("", columnField(described, ROLE_TITLE_COLUMN, "role"));
    assertEquals("", columnField(described, ROLE_REF_COLUMN, "display"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "STRING|role:\"headline\"|Unknown role 'headline'",
        "STRING|display:\"grid\"|Unknown display 'grid'",
        "STRING|display:\"cards\"|display",
        "ONTOLOGY|refTableName:\"Note\",display:\"cards\"|display",
        "SELECT|refTableName:\"Note\",display:\"cards\"|display",
        "HEADING|role:\"title\"|role",
        "SECTION|role:\"title\"|role"
      })
  void invalidRoleOrDisplayIsRefusedNamingTableAndColumnThroughChangeTables(
      String type, String field, String reason) throws IOException {
    String column = "bad" + type;
    String mutation =
        """
        mutation{change(tables:[{name:"%s",columns:[
          {name:"%s",columnType:"%s",%s}
        ]}]){message}}"""
            .formatted(ROLE_TABLE, column, type, field);

    MolgenisException e = assertThrows(MolgenisException.class, () -> execute(mutation));

    assertTrue(e.getMessage().contains(reason), e.getMessage());
    assertTrue(e.getMessage().contains(ROLE_TABLE), e.getMessage());
    assertTrue(e.getMessage().contains(column), e.getMessage());
    assertFalse(execute(ROLE_DISPLAY_QUERY).toString().contains(column));
  }

  @ParameterizedTest
  @CsvSource({"display,cards", "role,headline"})
  void invalidRoleOrDisplayIsRefusedNamingTableAndColumnThroughChangeColumns(
      String field, String value) throws IOException {
    String mutation =
        """
        mutation{change(columns:[{table:"%s",name:"badColumns",columnType:"STRING",%s:"%s"}]){message}}"""
            .formatted(ROLE_TABLE, field, value);

    MolgenisException e = assertThrows(MolgenisException.class, () -> execute(mutation));

    assertTrue(e.getMessage().contains(ROLE_TABLE), e.getMessage());
    assertTrue(e.getMessage().contains("badColumns"), e.getMessage());
    assertFalse(execute(ROLE_DISPLAY_QUERY).toString().contains("badColumns"));
  }

  @ParameterizedTest
  @CsvSource({"alterString,STRING,display", "alterHeading,HEADING,role"})
  void invalidRoleOrDisplayOnAnExistingColumnIsRefusedAndLeavesItUnchanged(
      String column, String type, String field) throws IOException {
    execute(
        """
        mutation{change(tables:[{name:"%s",columns:[{name:"%s",columnType:"%s"}]}]){message}}"""
            .formatted(ROLE_TABLE, column, type));
    String value = "display".equals(field) ? "cards" : "title";
    String alter =
        """
        mutation{change(columns:[{table:"%s",name:"%s",oldName:"%s",columnType:"%s",%s:"%s"}]){message}}"""
            .formatted(ROLE_TABLE, column, column, type, field, value);

    MolgenisException e = assertThrows(MolgenisException.class, () -> execute(alter));

    assertTrue(e.getMessage().contains(ROLE_TABLE), e.getMessage());
    assertTrue(e.getMessage().contains(column), e.getMessage());
    assertEquals(
        "", columnField(tableByName(execute(ROLE_DISPLAY_QUERY), ROLE_TABLE), column, field));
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
    String result = convertExecutionResultToJson(graphql.executeWithoutSession(query));
    JsonNode node = new ObjectMapper().readTree(result);
    if (node.get("errors") != null) {
      throw new MolgenisException(node.get("errors").get(0).get("message").asText());
    }
    return node.get("data");
  }
}
