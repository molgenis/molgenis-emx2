package org.molgenis.emx2.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.io.emx2.Emx2;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class JsonUtilTest {

  private static final String PARENT_SCHEMA = JsonUtilTest.class.getSimpleName() + "Parent";
  private static final String CROSS_SCHEMA = JsonUtilTest.class.getSimpleName() + "Cross";
  private static final String LOCAL_SCHEMA = JsonUtilTest.class.getSimpleName() + "Local";

  private static Schema crossSchemaChild;
  private static Schema localSchemaChild;

  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    database.dropSchemaIfExists(CROSS_SCHEMA);
    database.dropSchemaIfExists(LOCAL_SCHEMA);
    database.dropSchemaIfExists(PARENT_SCHEMA);

    Schema parent = database.createSchema(PARENT_SCHEMA);
    parent.create(table("Shape").add(column("name").setPkey()));

    crossSchemaChild = database.createSchema(CROSS_SCHEMA);
    crossSchemaChild.create(
        table("MyShape")
            .setInheritName("Shape")
            .setImportSchema(PARENT_SCHEMA)
            .add(column("surface")));

    localSchemaChild = database.createSchema(LOCAL_SCHEMA);
    localSchemaChild.create(table("Shape").add(column("name").setPkey()));
    localSchemaChild.create(table("MyShape").setInheritName("Shape").add(column("surface")));
  }

  @Test
  void yamlExportIncludesInheritSchemaName() throws IOException {
    String yaml = JsonUtil.schemaToYaml(crossSchemaChild.getMetadata(), false);

    assertTrue(yaml.contains("inheritSchemaName: \"" + PARENT_SCHEMA + "\""), yaml);

    SchemaMetadata reparsed = JsonUtil.yamlToSchema(yaml);
    assertEquals("Shape", reparsed.getTableMetadata("MyShape").getInheritName());
    assertEquals(PARENT_SCHEMA, reparsed.getTableMetadata("MyShape").getImportSchema());
  }

  @Test
  void jsonToSchemaAcceptsChildListedBeforeItsParent() throws IOException {
    String json =
        """
        {"tables":[{"name":"Cat","inheritName":"Pet","columns":[{"name":"whiskers"}]},
                   {"name":"Pet","columns":[{"name":"id","key":1}]}]}""";

    SchemaMetadata parsed = JsonUtil.jsonToSchema(json);

    assertEquals("Pet", parsed.getTableMetadata("Cat").getInheritName());
    assertEquals("Pet", parsed.getTableMetadata("Cat").getInheritedTable().getTableName());
    assertTrue(parsed.getTableMetadata("Cat").getColumnNames().contains("id"), "inherits pkey");
  }

  @Test
  void yamlExportOmitsInheritSchemaNameForSameSchemaParent() throws IOException {
    String yaml = JsonUtil.schemaToYaml(localSchemaChild.getMetadata(), false);

    assertTrue(yaml.contains("inheritName: \"Shape\""), yaml);
    assertFalse(yaml.contains("inheritSchemaName"), yaml);
  }

  @Test
  void labellessColumnIsNeverWrittenToSheetOrStoredFromYaml() throws IOException {
    SchemaMetadata schema = new SchemaMetadata();
    schema.create(table("Pet").add(column("name").setPkey()).add(column("int type")));

    String yaml = JsonUtil.schemaToYaml(schema, false);
    assertTrue(yaml.contains("\"Int type\""), yaml);

    Row sheetRow =
        Emx2.toRowList(schema).stream()
            .filter(row -> "int type".equals(row.getString("columnName")))
            .findFirst()
            .orElseThrow();
    assertNull(sheetRow.getString("label"));

    SchemaMetadata reparsed = JsonUtil.yamlToSchema(yaml);
    assertTrue(reparsed.getTableMetadata("Pet").getColumn("int type").getLabels().isEmpty());
    assertTrue(reparsed.getTableMetadata("Pet").getLabels().isEmpty());
  }

  @Test
  void writerOmitsEmptyCollections() throws IOException {
    String json = JsonUtil.getWriter().writeValueAsString(new org.molgenis.emx2.json.Schema());

    assertFalse(json.contains("\"tables\""), "empty table list must be omitted: " + json);
    assertFalse(json.contains("\"settings\""), "empty settings list must be omitted: " + json);
  }

  @Test
  void writerIncludesFalseBooleanValues() throws IOException {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("active", false);
    String json = JsonUtil.getWriter().writeValueAsString(map);
    assertTrue(json.contains("\"active\" : false"), "false boolean must be serialized: " + json);
  }
}
