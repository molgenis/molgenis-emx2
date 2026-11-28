package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvInMemory;
import org.molgenis.emx2.io.tablestore.TableStoreForXlsxFile;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestCaseInsensitiveImport {

  private static final String SCHEMA_NAME = TestCaseInsensitiveImport.class.getSimpleName();
  private static final String PARENT = "parent";
  private static final String CHILD = "child";
  private static final String NOTE = "note";
  private static Schema schema;

  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        TableMetadata.table(PARENT, Column.column("id", ColumnType.STRING).setPkey()),
        TableMetadata.table(
            CHILD,
            Column.column("id", ColumnType.STRING).setPkey(),
            Column.column(PARENT, ColumnType.REF).setRefTable(PARENT),
            Column.column(NOTE, ColumnType.STRING)));
    schema.getTable(PARENT).save(List.of(Row.row("id", "p1")));
  }

  @Test
  void csvWithUppercaseHeaders_landsEveryValueInItsColumn() {
    TableStoreForCsvInMemory store = new TableStoreForCsvInMemory();
    store.setCsvString(CHILD, "ID,PARENT,NOTE\nc1,p1,first\nc2,p1,second\n");

    new ImportTableTask(store, schema.getTable(CHILD), false).run();

    Map<String, Row> rows = rowsById();
    assertEquals("p1", rows.get("c1").getString(PARENT));
    assertEquals("first", rows.get("c1").getString(NOTE));
    assertEquals("p1", rows.get("c2").getString(PARENT));
    assertEquals("second", rows.get("c2").getString(NOTE));
  }

  @Test
  void xlsxWithUppercaseHeadersAndEmptyFirstCell_landsEveryValueInItsColumn() throws IOException {
    Path xlsx = Files.createTempDirectory(SCHEMA_NAME).resolve("upper.xlsx");
    TableStoreForXlsxFile store = new TableStoreForXlsxFile(xlsx);
    store.writeTable(
        CHILD,
        List.of("ID", "PARENT", "NOTE"),
        List.of(
            Row.row("ID", "x1", "PARENT", "p1"),
            Row.row("ID", "x2", "PARENT", "p1", "NOTE", "second")));

    new ImportTableTask(new TableStoreForXlsxFile(xlsx), schema.getTable(CHILD), false).run();

    Map<String, Row> rows = rowsById();
    assertEquals("p1", rows.get("x1").getString(PARENT));
    assertNull(rows.get("x1").getString(NOTE));
    assertEquals("p1", rows.get("x2").getString(PARENT));
    assertEquals("second", rows.get("x2").getString(NOTE));
  }

  private static Map<String, Row> rowsById() {
    return schema.getTable(CHILD).retrieveRows().stream()
        .collect(Collectors.toMap(r -> r.getString("id"), r -> r));
  }
}
