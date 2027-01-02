package org.molgenis.emx2.rdf.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableType;

class ModuleTableTest extends RdfServiceTestRunner {
  private static final String SCHEMA_NAME = ModuleTableTest.class.getSimpleName();

  @Test
  void schemaWithAModuleCanBeExported() {
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(table("Root", column("id").setPkey()));
    schema.create(table("Mod").setTableType(TableType.MODULE).setInheritNames("Root"));
    schema
        .getTable("Root")
        .getMetadata()
        .add(column("kind", ColumnType.MODULE).setAllowedValues("Mod"));

    assertDoesNotThrow(() -> parseSchemaRdf(schema));
  }
}
