package org.molgenis.emx2.fairmapper.postprocessing;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.molgenis.emx2.datamodels.util.CompareTools.assertEquals;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.io.tablestore.InMemoryTableStore;

class ReplaceColumnValuePostProcessorTest {

  private static final SchemaMetadata SCHEMA =
      new SchemaMetadata(ReplaceColumnValuePostProcessorTest.class.getSimpleName())
          .create(
              new TableMetadata("Formats")
                  .add(Column.column("name").setType(ColumnType.STRING).setPkey()),
              new TableMetadata("Variables")
                  .add(
                      Column.column("name").setType(ColumnType.STRING).setPkey(),
                      Column.column("format").setType(ColumnType.ONTOLOGY).setRefTable("Formats"),
                      Column.column("decimals").setType(ColumnType.INT)),
              new TableMetadata("Collections")
                  .add(
                      Column.column("id").setType(ColumnType.STRING).setPkey(),
                      Column.column("format").setType(ColumnType.STRING)));

  private static final TableMetadata VARIABLES = SCHEMA.getTableMetadata("Variables");

  private InMemoryTableStore tableStore;

  @BeforeEach
  void setup() {
    tableStore = new InMemoryTableStore();
  }

  @Test
  void shouldReplaceMatchingValue() {
    store("Variables", new Row("name", "birthDate", "format", "dateTime"));

    formatProcessor().process(tableStore);

    assertEquals(List.of(new Row("name", "birthDate", "format", "datetime")), rows("Variables"));
  }

  @Test
  void shouldLeaveOtherValuesUntouched() {
    store(
        "Variables",
        new Row("name", "birthDate", "format", "dateTime"),
        new Row("name", "age", "format", "int"),
        new Row("name", "visit", "format", "DateTime"),
        new Row("name", "comment", "format", null));

    formatProcessor().process(tableStore);

    assertEquals(
        List.of(
            new Row("name", "birthDate", "format", "datetime"),
            new Row("name", "age", "format", "int"),
            new Row("name", "visit", "format", "DateTime"),
            new Row("name", "comment", "format", null)),
        rows("Variables"));
  }

  @Test
  void shouldLeaveOtherTablesUntouched() {
    store("Variables");
    store("Collections", new Row("id", "col-1", "format", "dateTime"));

    formatProcessor().process(tableStore);

    assertEquals(List.of(new Row("id", "col-1", "format", "dateTime")), rows("Collections"));
  }

  @Test
  void shouldMatchValueAsColumnType() {
    store("Variables", new Row("name", "age", "decimals", "2"));

    new ReplaceColumnValuePostProcessor(VARIABLES, VARIABLES.getColumn("decimals"), 2, 1)
        .process(tableStore);

    assertEquals(List.of(new Row("name", "age", "decimals", 1)), rows("Variables"));
  }

  @Test
  void shouldNotMatchValueOfOtherType() {
    store("Variables", new Row("name", "age", "decimals", "2"));

    new ReplaceColumnValuePostProcessor(VARIABLES, VARIABLES.getColumn("decimals"), "2", 1)
        .process(tableStore);

    assertEquals(List.of(new Row("name", "age", "decimals", "2")), rows("Variables"));
  }

  @Test
  void shouldFailOnColumnOfOtherTable() {
    Column collectionsFormat = SCHEMA.getTableMetadata("Collections").getColumn("format");
    assertThrows(
        MolgenisException.class,
        () -> new ReplaceColumnValuePostProcessor(VARIABLES, collectionsFormat, "a", "b"));
  }

  private ReplaceColumnValuePostProcessor formatProcessor() {
    return new ReplaceColumnValuePostProcessor(
        VARIABLES, VARIABLES.getColumn("format"), "dateTime", "datetime");
  }

  private void store(String tableName, Row... rows) {
    Set<String> columnNames = new LinkedHashSet<>();
    for (Row row : rows) {
      columnNames.addAll(row.getColumnNames());
    }
    tableStore.writeTable(tableName, List.copyOf(columnNames), List.of(rows));
  }

  private List<Row> rows(String tableName) {
    return StreamSupport.stream(tableStore.readTable(tableName).spliterator(), false).toList();
  }
}
