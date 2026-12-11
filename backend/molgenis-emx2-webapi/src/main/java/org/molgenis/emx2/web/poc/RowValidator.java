package org.molgenis.emx2.web.poc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jooq.DSLContext;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlDatabase;

/**
 * PoC: writes rows inside a transaction that is always rolled back, and collects every error with
 * the index of the row and, where it can be found, the column.
 */
public final class RowValidator {

  public enum Mode {
    INSERT,
    UPDATE,
    SAVE
  }

  public enum Strategy {
    SAVEPOINT,
    TX_PER_ROW
  }

  public record RowError(int row, String column, String message) {}

  public record Result(String strategy, int rows, long millis, List<RowError> errors) {}

  private static final Pattern QUOTED_COLUMN = Pattern.compile("column '([^']+)'");
  private static final Pattern POSTGRES_KEY = Pattern.compile("Key \\(([^)]+)\\)");

  private RowValidator() {}

  public static Result validate(
      Database database,
      String schemaName,
      String tableName,
      List<Row> rows,
      Mode mode,
      Strategy strategy) {
    long start = System.currentTimeMillis();
    List<RowError> errors =
        strategy == Strategy.SAVEPOINT
            ? withSavepoints(database, schemaName, tableName, rows, mode)
            : withTransactionPerRow(database, schemaName, tableName, rows, mode);
    return new Result(strategy.name(), rows.size(), System.currentTimeMillis() - start, errors);
  }

  /**
   * One transaction for the whole batch, with a savepoint per row. A row may refer to a row earlier
   * in the batch, but not to a later one.
   */
  private static List<RowError> withSavepoints(
      Database database, String schemaName, String tableName, List<Row> rows, Mode mode) {
    List<RowError> errors = new ArrayList<>();
    runAndRollBack(
        database,
        db -> {
          DSLContext jooq = ((SqlDatabase) db).getJooq();
          Table table = db.getSchema(schemaName).getTable(tableName);
          for (int i = 0; i < rows.size(); i++) {
            jooq.execute("SAVEPOINT poc_validate_row");
            try {
              write(table, rows.get(i), mode);
              checkDeferredConstraints(jooq);
              jooq.execute("RELEASE SAVEPOINT poc_validate_row");
            } catch (Exception e) {
              jooq.execute("ROLLBACK TO SAVEPOINT poc_validate_row");
              errors.add(toError(i, table.getMetadata(), e));
            }
          }
        });
    return errors;
  }

  /** A transaction per row. Rows cannot refer to other rows in the same batch. */
  private static List<RowError> withTransactionPerRow(
      Database database, String schemaName, String tableName, List<Row> rows, Mode mode) {
    List<RowError> errors = new ArrayList<>();
    for (int i = 0; i < rows.size(); i++) {
      Row row = rows.get(i);
      try {
        runAndRollBack(
            database,
            db -> {
              write(db.getSchema(schemaName).getTable(tableName), row, mode);
              checkDeferredConstraints(((SqlDatabase) db).getJooq());
            });
      } catch (Exception e) {
        errors.add(toError(i, database.getSchema(schemaName).getTable(tableName).getMetadata(), e));
      }
    }
    return errors;
  }

  private static void checkDeferredConstraints(DSLContext jooq) {
    jooq.execute("SET CONSTRAINTS ALL IMMEDIATE");
    jooq.execute("SET CONSTRAINTS ALL DEFERRED");
  }

  private static void write(Table table, Row row, Mode mode) {
    switch (mode) {
      case INSERT -> table.insert(row);
      case UPDATE -> table.update(row);
      case SAVE -> table.save(row);
    }
  }

  /**
   * The transaction wrapper does not keep the cause of an exception, so a flag tells the planned
   * roll back apart from a real error.
   */
  private static void runAndRollBack(Database database, Consumer<Database> work) {
    AtomicBoolean done = new AtomicBoolean(false);
    try {
      database.tx(
          db -> {
            work.accept(db);
            done.set(true);
            throw new RollBack();
          });
    } catch (MolgenisException e) {
      if (!done.get()) {
        throw e;
      }
    }
  }

  private static RowError toError(int row, TableMetadata table, Exception e) {
    String message = e.getMessage();
    return new RowError(row, guessColumn(table, message), message);
  }

  /** PoC shortcut: finds the column in the text of the message. */
  static String guessColumn(TableMetadata table, String message) {
    if (message == null) {
      return null;
    }
    for (Pattern pattern : List.of(QUOTED_COLUMN, POSTGRES_KEY)) {
      Matcher matcher = pattern.matcher(message);
      if (matcher.find()) {
        String found = matcher.group(1).split(",")[0].trim();
        for (Column column : table.getColumns()) {
          if (column.getName().equals(found) || column.getIdentifier().equals(found)) {
            return column.getIdentifier();
          }
        }
      }
    }
    return null;
  }

  private static final class RollBack extends RuntimeException {
    RollBack() {
      super("validation only, rolled back", null, false, false);
    }
  }
}
