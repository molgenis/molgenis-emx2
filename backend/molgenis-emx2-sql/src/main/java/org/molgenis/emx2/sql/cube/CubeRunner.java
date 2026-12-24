package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.inline;

import java.sql.SQLException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jooq.Configuration;
import org.jooq.DSLContext;
import org.jooq.conf.SettingsTools;
import org.jooq.exception.DataAccessException;
import org.molgenis.emx2.MolgenisException;

/**
 * Runs the statements of one cube within its time limit. A cube asks for a new context before each
 * statement, so that all its statements together stay within the limit.
 */
class CubeRunner {

  private static final Semaphore PLACES = new Semaphore(CubeSettings.MAX_CONCURRENT, true);
  private final Configuration configuration;
  private final long deadline;

  CubeRunner(DSLContext jooq, int timeoutSeconds) {
    this.configuration = requireNonNull(jooq).configuration();
    this.deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
  }

  /** Waits in line for a place, for at most the time limit of the cube, and then runs it. */
  static <T> T runInTurn(int timeoutSeconds, Supplier<T> cube) {
    try {
      if (!PLACES.tryAcquire(timeoutSeconds, TimeUnit.SECONDS)) {
        throw new MolgenisException(
            "The server ran %d cubes for the whole %d seconds this cube waited. Try again later."
                .formatted(CubeSettings.MAX_CONCURRENT, timeoutSeconds));
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MolgenisException("Cube was interrupted", e);
    }
    try {
      return cube.get();
    } finally {
      PLACES.release();
    }
  }

  // REVIEW 0240: same name, now for one cube in place of a list.
  /** Changes no settings, because these would stay for the rest of the transaction. */
  <T> T runInOpenTransaction(Function<Supplier<DSLContext>, T> cube) {
    return cube.apply(() -> withTimeLeft(configuration).dsl());
  }

  // REVIEW 0240: same name, now for one cube in place of a list, without threads.
  <T> T run(Function<Supplier<DSLContext>, T> cube) {
    return withTimeLeft(configuration)
        .dsl()
        .transactionResult(
            transaction -> {
              applySettings(transaction.dsl());
              return cube.apply(() -> withTimeLeft(transaction).dsl());
            });
  }

  private Configuration withTimeLeft(Configuration configuration) {
    long secondsLeft = TimeUnit.NANOSECONDS.toSeconds(deadline - System.nanoTime() + 999_999_999);
    if (secondsLeft <= 0) {
      throw new DataAccessException(
          "Cube timed out", new SQLException("Cube timed out", SqlCubeQuery.QUERY_CANCELED));
    }
    return configuration.derive(
        SettingsTools.clone(configuration.settings()).withQueryTimeout((int) secondsLeft));
  }

  private static void applySettings(DSLContext jooq) {
    jooq.execute("set transaction read only");
    jooq.execute(
        "set local work_mem = {0}; set local enable_sort = off; set local enable_mergejoin = off;"
            // the lower cost goes with the workers: more workers at the default cost are slower
            + " set local max_parallel_workers_per_gather = 4; set local parallel_tuple_cost = 0.01;"
            + " set local parallel_setup_cost = 10000",
        inline(CubeSettings.workMemoryInMb() + "MB"));
  }
}
