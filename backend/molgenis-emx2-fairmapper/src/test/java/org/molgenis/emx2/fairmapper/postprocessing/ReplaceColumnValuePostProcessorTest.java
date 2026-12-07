package org.molgenis.emx2.fairmapper.postprocessing;

import static org.molgenis.emx2.datamodels.util.CompareTools.assertEquals;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.io.tablestore.InMemoryTableStore;

class ReplaceColumnValuePostProcessorTest {

  private final ReplaceColumnValuePostProcessor processor =
      new ReplaceColumnValuePostProcessor("Variables", "format", "dateTime", "datetime");

  private InMemoryTableStore tableStore;

  @BeforeEach
  void setup() {
    tableStore = new InMemoryTableStore();
  }

  @Test
  void shouldReplaceMatchingValue() {
    store("Variables", new Row("name", "birthDate", "format", "dateTime"));

    processor.process(tableStore);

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

    processor.process(tableStore);

    assertEquals(
        List.of(
            new Row("name", "birthDate", "format", "datetime"),
            new Row("name", "age", "format", "int"),
            new Row("name", "visit", "format", "DateTime"),
            new Row("name", "comment", "format", null)),
        rows("Variables"));
  }

  @Test
  void shouldLeaveOtherColumnsUntouched() {
    store("Variables", new Row("name", "dateTime", "format", "string"));

    processor.process(tableStore);

    assertEquals(List.of(new Row("name", "dateTime", "format", "string")), rows("Variables"));
  }

  @Test
  void shouldLeaveOtherTablesUntouched() {
    store("Collections", new Row("id", "col-1", "format", "dateTime"));

    processor.process(tableStore);

    assertEquals(List.of(new Row("id", "col-1", "format", "dateTime")), rows("Collections"));
  }

  @Test
  void shouldReplaceWithValueOfOtherType() {
    store("Variables", new Row("name", "age", "decimals", "two"));

    new ReplaceColumnValuePostProcessor("Variables", "decimals", "two", 2).process(tableStore);

    assertEquals(List.of(new Row("name", "age", "decimals", 2)), rows("Variables"));
  }

  @Test
  void shouldNotMatchValueOfOtherType() {
    store("Variables", new Row("name", "age", "decimals", "2"));

    new ReplaceColumnValuePostProcessor("Variables", "decimals", 2, 1).process(tableStore);

    assertEquals(List.of(new Row("name", "age", "decimals", "2")), rows("Variables"));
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
