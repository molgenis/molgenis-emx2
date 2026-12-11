package org.molgenis.emx2.web.poc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import org.molgenis.emx2.web.poc.RowValidator.Mode;
import org.molgenis.emx2.web.poc.RowValidator.Result;
import org.molgenis.emx2.web.poc.RowValidator.RowError;
import org.molgenis.emx2.web.poc.RowValidator.Strategy;

class RowValidatorTest {

  private static final String SCHEMA_NAME = RowValidatorTest.class.getSimpleName();
  private static final String PATIENT = "Patient";
  private static final String SAMPLE = "Sample";
  private static Database database;
  private static Schema schema;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(PATIENT, column("id").setPkey(), column("parent").setType(REF).setRefTable(PATIENT)),
        table(
            SAMPLE,
            column("id").setPkey(),
            column("patient").setType(REF).setRefTable(PATIENT).setRequired(true),
            column("volume")
                .setType(INT)
                .setValidation("volume == null || volume > 0 || 'Volume must be more than 0'")));
  }

  @BeforeEach
  void beforeEach() {
    schema.getTable(SAMPLE).truncate();
    schema.getTable(PATIENT).truncate();
    schema.getTable(PATIENT).insert(row("id", "P1"));
  }

  @Test
  void returnsEveryErrorWithRowAndColumnAndSavesNothing() {
    List<Row> rows =
        List.of(
            row("id", "S1", "patient", "P1", "volume", 5),
            row("id", "S2", "volume", 5),
            row("id", "S3", "patient", "P1", "volume", -1),
            row("id", "S4", "patient", "missing", "volume", 5),
            row("id", "S5", "patient", "P1"));

    for (Strategy strategy : Strategy.values()) {
      Result result =
          RowValidator.validate(database, SCHEMA_NAME, SAMPLE, rows, Mode.SAVE, strategy);

      assertEquals(
          List.of(1, 2, 3), result.errors().stream().map(RowError::row).toList(), strategy.name());
      assertEquals(
          List.of("patient", "volume", "patient"),
          result.errors().stream().map(RowError::column).toList(),
          strategy.name());
      assertEquals(0, schema.getTable(SAMPLE).retrieveRows().size(), strategy.name());
    }
  }

  @Test
  void savepointsAcceptAReferenceToAnEarlierRowInTheBatch() {
    List<Row> rows = List.of(row("id", "P2"), row("id", "P3", "parent", "P2"));

    assertTrue(
        RowValidator.validate(database, SCHEMA_NAME, PATIENT, rows, Mode.SAVE, Strategy.SAVEPOINT)
            .errors()
            .isEmpty());
    assertEquals(
        List.of(1),
        RowValidator.validate(database, SCHEMA_NAME, PATIENT, rows, Mode.SAVE, Strategy.TX_PER_ROW)
            .errors()
            .stream()
            .map(RowError::row)
            .toList());
  }

  @Test
  void savepointsRejectAReferenceToALaterRowInTheBatch() {
    List<Row> rows = List.of(row("id", "P3", "parent", "P2"), row("id", "P2"));

    assertEquals(
        List.of(0),
        RowValidator.validate(database, SCHEMA_NAME, PATIENT, rows, Mode.SAVE, Strategy.SAVEPOINT)
            .errors()
            .stream()
            .map(RowError::row)
            .toList());
  }

  @Test
  void measureDuration() {
    List<Row> rows = new ArrayList<>();
    for (int i = 0; i < 1000; i++) {
      rows.add(row("id", "S" + i, "patient", i % 10 == 0 ? "missing" : "P1", "volume", i));
    }
    for (Strategy strategy : Strategy.values()) {
      Result result =
          RowValidator.validate(database, SCHEMA_NAME, SAMPLE, rows, Mode.SAVE, strategy);
      System.out.printf(
          "PoC measurement: %s, %d rows, %d errors, %d ms%n",
          strategy, result.rows(), result.errors().size(), result.millis());
      assertEquals(100, result.errors().size(), strategy.name());
    }
    List<Row> validRows =
        rows.stream().filter(r -> !"missing".equals(r.getString("patient"))).toList();
    long start = System.currentTimeMillis();
    database.tx(db -> db.getSchema(SCHEMA_NAME).getTable(SAMPLE).save(validRows));
    System.out.printf(
        "PoC measurement: one batch save (baseline), %d rows, %d ms%n",
        validRows.size(), System.currentTimeMillis() - start);
  }
}
