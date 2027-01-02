package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.*;

class TestModuleMetadata {
  private static final String SCHEMA_NAME = TestModuleMetadata.class.getSimpleName();

  private static Database database;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  private static Schema freshSchema() {
    database.dropSchemaIfExists(SCHEMA_NAME);
    return database.createSchema(SCHEMA_NAME);
  }

  private static TableMetadata module(String name, String parent, Column... columns) {
    TableMetadata result = table(name, columns).setTableType(TableType.MODULE);
    result.setInheritNames(parent);
    return result;
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void wholeSchemaWithModulesIsCreatedInOneMigrationAndReadBack(ColumnType type) {
    Schema schema = freshSchema();
    SchemaMetadata model = new SchemaMetadata();
    model.create(
        table(
            "Root", column("id").setPkey(), column("kind", type).setAllowedValues("Zeta", "Alpha")),
        module("Zeta", "Root", column("zetaValue")),
        module("Alpha", "Zeta", column("alphaValue")));

    schema.migrate(model);

    database.clearCache();
    Schema reloaded = database.getSchema(SCHEMA_NAME);
    TableMetadata root = reloaded.getTable("Root").getMetadata();
    assertEquals(type, root.getColumn("kind").getColumnType());
    assertArrayEquals(new String[] {"Zeta", "Alpha"}, root.getColumn("kind").getAllowedValues());
    assertEquals(TableType.MODULE, reloaded.getTable("Alpha").getMetadata().getTableType());
    assertNull(root.getColumn(MG_TABLECLASS));
    assertTrue(root.getSubclassTables().isEmpty());
    assertEquals(
        List.of("Zeta", "Alpha"),
        root.getModuleTables().stream().map(TableMetadata::getTableName).toList());
  }

  @Test
  void moduleDoesNotBecomeASubclassBesideRealSubclasses() {
    Schema schema = freshSchema();
    schema.create(table("Root", column("id").setPkey()));
    schema.create(table("Sub").setInheritNames("Root"));
    schema.create(module("Mod", "Root", column("modValue")));

    assertNull(schema.getTable("Mod").getMetadata().getLocalColumn(MG_TABLECLASS));
    assertEquals(
        List.of("Sub"),
        schema.getTable("Root").getMetadata().getSubclassTables().stream()
            .map(TableMetadata::getTableName)
            .toList());
  }

  @ParameterizedTest
  @ValueSource(strings = {"noParent", "twoParents", "subclassParent", "tableExtendsModule"})
  void invalidModuleInheritanceIsRefused(String shape) {
    Schema schema = freshSchema();
    schema.create(table("Root", column("id").setPkey()));
    schema.create(table("Sub").setInheritNames("Root"));
    schema.create(module("Mod", "Root"));

    TableMetadata invalid =
        switch (shape) {
          case "noParent" -> table("Other", column("id").setPkey()).setTableType(TableType.MODULE);
          case "twoParents" -> module("Other", "Root").setInheritNames("Root", "Mod");
          case "subclassParent" -> module("Other", "Sub");
          default -> table("Other").setInheritNames("Mod");
        };

    MolgenisException error = assertThrows(MolgenisException.class, () -> schema.create(invalid));
    assertTrue(error.getMessage().contains("module"), error.getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {"Missing", "Sub", "OtherMod", "TestModuleMetadata.Mod"})
  void moduleColumnOnlyListsModulesOfItsRoot(String value) {
    Schema schema = freshSchema();
    schema.create(table("Root", column("id").setPkey()));
    schema.create(table("Sub").setInheritNames("Root"));
    schema.create(module("Mod", "Root"));
    schema.create(table("Other", column("id").setPkey()));
    schema.create(module("OtherMod", "Other"));
    TableMetadata root = schema.getTable("Root").getMetadata();

    Column column = column("kind", MODULE_ARRAY).setAllowedValues("Mod", value);

    MolgenisException error = assertThrows(MolgenisException.class, () -> root.add(column));
    assertTrue(error.getMessage().contains("is not a module of"), error.getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {"Sub", "Mod"})
  void moduleColumnIsOnlyDeclaredOnTheRoot(String tableName) {
    Schema schema = freshSchema();
    schema.create(table("Root", column("id").setPkey()));
    schema.create(table("Sub").setInheritNames("Root"));
    schema.create(module("Mod", "Root"));
    TableMetadata target = schema.getTable(tableName).getMetadata();
    Column column = column("kind", MODULE);

    MolgenisException error = assertThrows(MolgenisException.class, () -> target.add(column));
    assertTrue(error.getMessage().contains("root table"), error.getMessage());
  }

  @Test
  void columnIdentifiersAreUniqueWhereverAModuleIsInvolved() {
    Schema schema = freshSchema();
    schema.create(table("Root", column("id").setPkey(), column("root value")));
    schema.create(table("Sub", column("sub value")).setInheritNames("Root"));
    schema.create(module("Mod", "Root", column("body weight")));
    schema.create(module("Other", "Root", column("otherValue")));

    List<Consumer<Schema>> duplicates =
        List.of(
            s -> s.getTable("Root").getMetadata().add(column("bodyWeight")),
            s -> s.getTable("Sub").getMetadata().add(column("bodyWeight")),
            s -> s.getTable("Mod").getMetadata().add(column("rootValue")),
            s -> s.getTable("Mod").getMetadata().add(column("subValue")),
            s -> s.getTable("Other").getMetadata().add(column("bodyWeight")),
            s -> s.create(module("Third", "Root", column("subValue"))),
            s -> s.create(table("Sub2", column("bodyWeight")).setInheritNames("Root")),
            s -> s.getTable("Other").getMetadata().alterColumn("otherValue", column("bodyWeight")),
            s -> s.getTable("Root").getMetadata().alterColumn("root value", column("other value")));

    for (int i = 0; i < duplicates.size(); i++) {
      Consumer<Schema> duplicate = duplicates.get(i);
      assertThrows(MolgenisException.class, () -> duplicate.accept(schema), "case " + i);
      database.clearCache();
    }

    Schema reloaded = database.getSchema(SCHEMA_NAME);
    reloaded.create(table("Sibling", column("subValue")).setInheritNames("Root"));
    reloaded.getTable("Mod").getMetadata().alterColumn("body weight", column("body mass"));
    assertNotNull(reloaded.getTable("Mod").getMetadata().getColumn("body mass"));
  }

  @Test
  void columnNamesAreUniqueAcrossRootSubclassesAndModules() {
    Schema schema = freshSchema();
    schema.create(table("Root", column("id").setPkey(), column("rootValue")));
    schema.create(table("Sub", column("subValue")).setInheritNames("Root"));
    schema.create(module("Mod", "Root", column("modValue")));
    schema.create(module("Other", "Root", column("otherValue")));

    List<Consumer<Schema>> duplicates =
        List.of(
            s -> s.getTable("Root").getMetadata().add(column("modValue")),
            s -> s.getTable("Sub").getMetadata().add(column("modValue")),
            s -> s.getTable("Mod").getMetadata().add(column("rootValue")),
            s -> s.getTable("Mod").getMetadata().add(column("subValue")),
            s -> s.getTable("Mod").getMetadata().add(column("otherValue")),
            s -> s.create(module("Third", "Root", column("subValue"))),
            s -> s.create(table("Sub2", column("modValue")).setInheritNames("Root")),
            s -> s.getTable("Mod").getMetadata().alterColumn("modValue", column("subValue")));

    for (int i = 0; i < duplicates.size(); i++) {
      Consumer<Schema> duplicate = duplicates.get(i);
      assertThrows(MolgenisException.class, () -> duplicate.accept(schema), "case " + i);
      database.clearCache();
    }
  }

  @Test
  void migrationNeverTurnsAModuleIntoATableOrBack() {
    Schema schema = freshSchema();
    schema.create(table("Root", column("id").setPkey()));
    schema.create(module("Mod", "Root"));
    schema.create(table("Plain", column("id").setPkey()));

    SchemaMetadata withoutTableType = new SchemaMetadata();
    withoutTableType.create(
        table("Root", column("id").setPkey()), table("Mod").setInheritNames("Root"));
    schema.migrate(withoutTableType);
    assertEquals(TableType.MODULE, schema.getTable("Mod").getMetadata().getTableType());

    SchemaMetadata plainAsModule = new SchemaMetadata();
    plainAsModule.create(table("Plain", column("id").setPkey()).setTableType(TableType.MODULE));
    assertThrows(MolgenisException.class, () -> schema.migrate(plainAsModule));
  }
}
