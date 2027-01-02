package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.*;

/** Sample has modules Blood and Tissue, selected in column 'kind'. */
class TestModuleChanges {
  private static final String SCHEMA_NAME = TestModuleChanges.class.getSimpleName();
  private static final String SAMPLE = "Sample";
  private static final String BLOOD = "Blood";
  private static final String TISSUE = "Tissue";
  private static final String KIND = "kind";
  private static final String API = "api";

  private static Database database;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  private static Schema sampleSchema(ColumnType kindType, String... allowedValues) {
    database.dropSchemaIfExists(SCHEMA_NAME);
    Schema schema = database.createSchema(SCHEMA_NAME);
    SchemaMetadata model = new SchemaMetadata();
    Column kind = column(KIND, kindType);
    if (allowedValues.length > 0) {
      kind.setAllowedValues(allowedValues);
    }
    model.create(
        table(SAMPLE, column("id").setPkey(), column("name"), kind),
        module(BLOOD, column("volume", INT)),
        module(TISSUE, column("organ")));
    schema.migrate(model);
    return schema;
  }

  private static TableMetadata module(String name, Column... columns) {
    TableMetadata result = table(name, columns).setTableType(TableType.MODULE);
    result.setInheritNames(SAMPLE);
    return result;
  }

  private static TableMetadata sample(Schema schema) {
    return schema.getMetadata().getTableMetadata(SAMPLE);
  }

  private static void dropModule(Schema schema, String path) {
    if (API.equals(path)) {
      schema.dropTable(BLOOD);
    } else {
      SchemaMetadata change = new SchemaMetadata();
      TableMetadata dropped = module(BLOOD);
      dropped.drop();
      change.create(dropped);
      schema.migrate(change);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {API, "migrate"})
  void renameOfAModuleIsRefused(String path) {
    Schema schema = sampleSchema(MODULE_ARRAY);

    MolgenisException refused;
    if (API.equals(path)) {
      TableMetadata blood = schema.getMetadata().getTableMetadata(BLOOD);
      refused = assertThrows(MolgenisException.class, () -> blood.alterName("Serum"));
    } else {
      SchemaMetadata change = new SchemaMetadata();
      TableMetadata renamed = module("Serum");
      renamed.setOldName(BLOOD);
      change.create(renamed);
      refused = assertThrows(MolgenisException.class, () -> schema.migrate(change));
    }

    assertTrue(refused.getMessage().contains("rename"), refused.getMessage());
    assertTrue(database.getSchema(SCHEMA_NAME).getTableNames().contains(BLOOD));
  }

  @ParameterizedTest
  @ValueSource(strings = {API, "migrate"})
  void dropOfAModuleNamedInAllowedValuesIsRefused(String path) {
    Schema schema = sampleSchema(MODULE_ARRAY, BLOOD, TISSUE);

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> dropModule(schema, path));

    assertTrue(refused.getMessage().contains("allowedValues"), refused.getMessage());
    assertTrue(database.getSchema(SCHEMA_NAME).getTableNames().contains(BLOOD));
  }

  @ParameterizedTest
  @CsvSource({"api, MODULE", "api, MODULE_ARRAY", "migrate, MODULE"})
  void dropOfAModuleThatARowSelectsIsRefused(String path, ColumnType type) {
    Schema schema = sampleSchema(type);
    schema.getTable(SAMPLE).insert(row("id", "s1", KIND, BLOOD, "volume", 1));

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> dropModule(schema, path));

    assertTrue(refused.getMessage().contains("row"), refused.getMessage());
    assertEquals(1, database.getSchema(SCHEMA_NAME).getTable(BLOOD).retrieveRows().size());
  }

  @ParameterizedTest
  @ValueSource(strings = {API, "migrate"})
  void aModuleThatNothingNamesOrSelectsCanBeDropped(String path) {
    Schema schema = sampleSchema(MODULE_ARRAY, BLOOD, TISSUE);
    schema.getTable(SAMPLE).insert(row("id", "s1", KIND, TISSUE));
    sample(schema).alterColumn(column(KIND, MODULE_ARRAY).setAllowedValues(TISSUE));

    dropModule(database.getSchema(SCHEMA_NAME), path);

    assertFalse(database.getSchema(SCHEMA_NAME).getTableNames().contains(BLOOD));
  }

  @Test
  void narrowingAllowedValuesKeepsTheModuleDataOfSelectingRows() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema.getTable(SAMPLE).insert(row("id", "s1", KIND, BLOOD, "volume", 1));

    sample(schema).alterColumn(column(KIND, MODULE_ARRAY).setAllowedValues(TISSUE));

    Schema reloaded = database.getSchema(SCHEMA_NAME);
    assertEquals(1, reloaded.getTable(BLOOD).retrieveRows().size());
    assertThrows(MolgenisException.class, () -> dropModule(reloaded, API));
  }

  @ParameterizedTest
  @CsvSource({
    "MODULE, STRING",
    "MODULE_ARRAY, STRING_ARRAY",
    "MODULE, MODULE_ARRAY",
    "MODULE_ARRAY, MODULE"
  })
  void aModuleColumnKeepsItsType(ColumnType from, ColumnType to) {
    Schema schema = sampleSchema(from);
    TableMetadata sample = sample(schema);
    Column changed = column(KIND, to);

    assertThrows(MolgenisException.class, () -> sample.alterColumn(changed));
    SchemaMetadata change = new SchemaMetadata();
    change.create(table(SAMPLE, changed));
    assertThrows(MolgenisException.class, () -> schema.migrate(change));

    assertEquals(from, sample(database.getSchema(SCHEMA_NAME)).getColumn(KIND).getColumnType());
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void anotherColumnCannotBecomeAModuleColumn(ColumnType to) {
    Schema schema = sampleSchema(MODULE);
    TableMetadata sample = sample(schema);
    Column changed = column("name", to);

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> sample.alterColumn(changed));

    assertTrue(refused.getMessage().contains("module"), refused.getMessage());
    assertEquals(STRING, sample(database.getSchema(SCHEMA_NAME)).getColumn("name").getColumnType());
  }

  @Test
  void aModuleColumnCanBeRenamed() {
    Schema schema = sampleSchema(MODULE);
    schema.getTable(SAMPLE).insert(row("id", "s1", KIND, BLOOD, "volume", 1));

    sample(schema).alterColumn(KIND, column("parts", MODULE));

    Row stored = database.getSchema(SCHEMA_NAME).getTable(SAMPLE).retrieveRows().get(0);
    assertEquals(BLOOD, stored.getString("parts"));
    assertEquals(1, stored.getInteger("volume"));
  }

  @ParameterizedTest
  @CsvSource({"api, MODULE", "api, MODULE_ARRAY", "migrate, MODULE", "migrate, MODULE_ARRAY"})
  void dropOfAModuleColumnThatARowSelectsInIsRefused(String path, ColumnType type) {
    Schema schema = sampleSchema(type);
    schema.getTable(SAMPLE).insert(row("id", "s1", KIND, BLOOD, "volume", 1));

    MolgenisException refused = assertThrows(MolgenisException.class, () -> dropKind(schema, path));

    assertTrue(refused.getMessage().contains("row"), refused.getMessage());
    assertNotNull(sample(database.getSchema(SCHEMA_NAME)).getColumn(KIND));
  }

  @ParameterizedTest
  @CsvSource({"MODULE", "MODULE_ARRAY"})
  void aModuleColumnWithoutSelectionsCanBeDropped(ColumnType type) {
    Schema schema = sampleSchema(type);
    schema.getTable(SAMPLE).insert(row("id", "s1", KIND, BLOOD), row("id", "s2"));
    schema.getTable(SAMPLE).update(row("id", "s1", KIND, ""));

    dropKind(schema, API);

    assertNull(sample(database.getSchema(SCHEMA_NAME)).getColumn(KIND));
  }

  @Test
  void oneMigrationCanDropARootWithItsModules() {
    Schema schema = sampleSchema(MODULE_ARRAY, BLOOD, TISSUE);
    schema.getTable(SAMPLE).insert(row("id", "s1", KIND, BLOOD, "volume", 1));
    SchemaMetadata change = new SchemaMetadata();
    TableMetadata sample = table(SAMPLE);
    TableMetadata blood = module(BLOOD);
    TableMetadata tissue = module(TISSUE);
    List.of(sample, blood, tissue).forEach(TableMetadata::drop);
    change.create(sample, blood, tissue);

    schema.migrate(change);

    assertEquals(List.of(), List.copyOf(database.getSchema(SCHEMA_NAME).getTableNames()));
  }

  private static void dropKind(Schema schema, String path) {
    if (API.equals(path)) {
      sample(schema).dropColumn(KIND);
    } else {
      SchemaMetadata change = new SchemaMetadata();
      Column dropped = column(KIND);
      dropped.drop();
      change.create(table(SAMPLE, dropped));
      schema.migrate(change);
    }
  }
}
