package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.jooq.Record;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Transaction;

class TestRefArrayConcurrentSaveAndDelete {
  private static final String SCHEMA_NAME =
      TestRefArrayConcurrentSaveAndDelete.class.getSimpleName();
  private static final String HOSPITAL = "Hospital";
  private static final String PATIENT = "Patient";
  private static final String HOSPITAL_KEY = "name";
  private static final String HOSPITAL_ROW = "h1";
  private static final String REF_ARRAY_COLUMN = "hospitals";
  private static final long TIMEOUT_SECONDS = 30;

  @Test
  void deleteFirstThenSaveRefusesOneAndLeavesNoDeadKey() throws InterruptedException {
    String schemaName = SCHEMA_NAME + "_delete";
    createSchema(schemaName, REF_ARRAY_COLUMN);
    List<Throwable> outcomes =
        race(deleteHospital(schemaName), savePatient(schemaName, REF_ARRAY_COLUMN));
    assertOneRefusedAndNoDeadKey(schemaName, REF_ARRAY_COLUMN, outcomes);
  }

  @Test
  void saveFirstThenDeleteRefusesOneAndLeavesNoDeadKey() throws InterruptedException {
    String schemaName = SCHEMA_NAME + "_save";
    createSchema(schemaName, REF_ARRAY_COLUMN);
    List<Throwable> outcomes =
        race(savePatient(schemaName, REF_ARRAY_COLUMN), deleteHospital(schemaName));
    assertOneRefusedAndNoDeadKey(schemaName, REF_ARRAY_COLUMN, outcomes);
  }

  @Test
  void aRefArrayColumnAlteredAfterCreationAlsoRefusesOneAndLeavesNoDeadKey()
      throws InterruptedException {
    String schemaName = SCHEMA_NAME + "_alter";
    String renamed = "clinics";
    Schema schema = createSchema(schemaName, REF_ARRAY_COLUMN);
    schema
        .getTable(PATIENT)
        .getMetadata()
        .alterColumn(REF_ARRAY_COLUMN, column(renamed).setType(REF_ARRAY).setRefTable(HOSPITAL));
    List<Throwable> outcomes = race(savePatient(schemaName, renamed), deleteHospital(schemaName));
    assertOneRefusedAndNoDeadKey(schemaName, renamed, outcomes);
  }

  private static Schema createSchema(String schemaName, String refArrayColumn) {
    Schema schema = TestDatabaseFactory.getTestDatabase().dropCreateSchema(schemaName);
    schema.create(table(HOSPITAL).add(column(HOSPITAL_KEY).setPkey()));
    schema.create(
        table(PATIENT)
            .add(column("id").setPkey())
            .add(column(refArrayColumn).setType(REF_ARRAY).setRefTable(HOSPITAL)));
    schema.getTable(HOSPITAL).insert(new Row().setString(HOSPITAL_KEY, HOSPITAL_ROW));
    return schema;
  }

  private static Transaction savePatient(String schemaName, String refArrayColumn) {
    return db ->
        db.getSchema(schemaName)
            .getTable(PATIENT)
            .insert(new Row().setString("id", "p1").setStringArray(refArrayColumn, HOSPITAL_ROW));
  }

  private static Transaction deleteHospital(String schemaName) {
    return db ->
        db.getSchema(schemaName)
            .getTable(HOSPITAL)
            .delete(new Row().setString(HOSPITAL_KEY, HOSPITAL_ROW));
  }

  /**
   * Runs two transactions so that each runs its reference check while the other is still
   * uncommitted. Returns the failure of each, or null where it committed.
   */
  private static List<Throwable> race(Transaction first, Transaction second)
      throws InterruptedException {
    SqlDatabase monitor = (SqlDatabase) TestDatabaseFactory.getTestDatabase();
    CountDownLatch firstChecked = new CountDownLatch(1);
    CountDownLatch secondChecked = new CountDownLatch(1);
    AtomicInteger secondPid = new AtomicInteger();
    Future<?> firstDone =
        start(
            () ->
                TestDatabaseFactory.getTestDatabase()
                    .tx(
                        db -> {
                          first.run(db);
                          checkConstraintsNow(db);
                          firstChecked.countDown();
                          awaitCheckedOrBlocked(monitor, secondChecked, secondPid);
                        }));
    Future<?> secondDone =
        start(
            () -> {
              await(firstChecked);
              try {
                TestDatabaseFactory.getTestDatabase()
                    .tx(
                        db -> {
                          secondPid.set(backendPid(db));
                          second.run(db);
                          checkConstraintsNow(db);
                          secondChecked.countDown();
                        });
              } finally {
                secondChecked.countDown();
              }
            });
    return Arrays.asList(failureOf(firstDone), failureOf(secondDone));
  }

  private static Future<?> start(Runnable work) {
    FutureTask<Void> task = new FutureTask<>(work, null);
    Thread thread = new Thread(task);
    thread.setDaemon(true);
    thread.start();
    return task;
  }

  /** Fires the deferred constraint triggers now, instead of at commit. */
  private static void checkConstraintsNow(Database db) {
    ((SqlDatabase) db).getJooq().execute("SET CONSTRAINTS ALL IMMEDIATE");
  }

  private static int backendPid(Database db) {
    return ((SqlDatabase) db).getJooq().fetchOne("SELECT pg_backend_pid()").get(0, Integer.class);
  }

  /**
   * Holds the first transaction open until the second has run its check, or waits on a lock held by
   * the first. Committing earlier would close the race window.
   */
  private static void awaitCheckedOrBlocked(
      SqlDatabase monitor, CountDownLatch secondChecked, AtomicInteger secondPid) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
    try {
      while (!secondChecked.await(50, TimeUnit.MILLISECONDS)) {
        if (isWaitingOnLock(monitor, secondPid.get())) {
          return;
        }
        if (System.nanoTime() > deadline) {
          throw new MolgenisException("second transaction neither checked nor blocked");
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MolgenisException("interrupted while waiting for the second transaction", e);
    }
  }

  private static boolean isWaitingOnLock(SqlDatabase monitor, int pid) {
    if (pid == 0) {
      return false;
    }
    Record activity =
        monitor
            .getJooq()
            .fetchOne("SELECT wait_event_type FROM pg_stat_activity WHERE pid = ?", pid);
    return activity != null && "Lock".equals(activity.get(0, String.class));
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        throw new MolgenisException("first transaction did not run its check");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MolgenisException("interrupted while waiting for the first transaction", e);
    }
  }

  private static Throwable failureOf(Future<?> done) throws InterruptedException {
    try {
      done.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
      return null;
    } catch (ExecutionException e) {
      return e.getCause();
    } catch (TimeoutException e) {
      return new AssertionError("transaction did not finish", e);
    }
  }

  private static void assertOneRefusedAndNoDeadKey(
      String schemaName, String refArrayColumn, List<Throwable> outcomes) {
    List<Throwable> refusals = outcomes.stream().filter(Objects::nonNull).toList();
    assertEquals(1, refusals.size(), () -> "expected exactly one refusal, got: " + refusals);
    assertTrue(
        refusals.get(0).getMessage().contains("foreign key"),
        () -> "expected a foreign key refusal, got: " + refusals.get(0).getMessage());

    Schema schema = TestDatabaseFactory.getTestDatabase().getSchema(schemaName);
    Set<String> hospitals =
        schema.getTable(HOSPITAL).retrieveRows().stream()
            .map(row -> row.getString(HOSPITAL_KEY))
            .collect(Collectors.toSet());
    for (Row patient : schema.getTable(PATIENT).retrieveRows()) {
      for (String key : patient.getStringArray(refArrayColumn)) {
        assertTrue(
            hospitals.contains(key), () -> "dead key left in " + refArrayColumn + ": " + key);
      }
    }
  }
}
