package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.inline;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jooq.Configuration;
import org.jooq.DSLContext;
import org.jooq.conf.SettingsTools;
import org.molgenis.emx2.MolgenisException;

/**
 * Runs the statements of one cube within its time limit. Groups and subtotals run at the same time,
 * each on its own connection. A query asks for a new context before each statement, so that all its
 * statements together stay within the limit.
 */
class CubeRunner {

  private static final Semaphore PLACES = new Semaphore(CubeSettings.MAX_CONCURRENT, true);
  private static final ExecutorService THREADS =
      Executors.newFixedThreadPool(
          CubeSettings.MAX_EXTRA_CONNECTIONS,
          Thread.ofPlatform().daemon().name("cube-subtotals-", 0).factory());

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

  /** Other connections do not see the changes of an open transaction, so this uses only its own. */
  <T> List<T> runInOpenTransaction(List<Function<Supplier<DSLContext>, T>> queries) {
    List<T> result = new ArrayList<>();
    queries.forEach(query -> result.add(query.apply(() -> withTimeLeft(configuration).dsl())));
    return result;
  }

  <T> List<T> run(List<Function<Supplier<DSLContext>, T>> queries) {
    int workers = queries.size() == 1 ? 4 : 2;
    List<Future<T>> others = new ArrayList<>();
    try {
      for (Function<Supplier<DSLContext>, T> query : queries.subList(1, queries.size())) {
        others.add(THREADS.submit(() -> runInOwnTransaction(query, workers)));
      }
      List<T> result = new ArrayList<>();
      result.add(runInOwnTransaction(queries.getFirst(), workers));
      for (Future<T> other : others) {
        result.add(other.get());
      }
      return result;
    } catch (ExecutionException e) {
      throw e.getCause() instanceof RuntimeException cause
          ? cause
          : new MolgenisException("Cube failed", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MolgenisException("Cube was interrupted", e);
    } finally {
      others.forEach(other -> other.cancel(false));
    }
  }

  private <T> T runInOwnTransaction(Function<Supplier<DSLContext>, T> query, int workers) {
    return withTimeLeft(configuration)
        .dsl()
        .transactionResult(
            transaction -> {
              applySettings(transaction.dsl(), workers);
              return query.apply(() -> withTimeLeft(transaction).dsl());
            });
  }

  private Configuration withTimeLeft(Configuration configuration) {
    long secondsLeft = TimeUnit.NANOSECONDS.toSeconds(deadline - System.nanoTime() + 999_999_999);
    // 0 means no limit
    int timeout = (int) Math.max(1, secondsLeft);
    return configuration.derive(
        SettingsTools.clone(configuration.settings()).withQueryTimeout(timeout));
  }

  private static void applySettings(DSLContext jooq, int workers) {
    jooq.execute("set transaction read only");
    jooq.execute(
        "set local work_mem = {0}; set local enable_sort = off; set local enable_mergejoin = off;"
            // the lower cost goes with the workers: more workers at the default cost are slower
            + " set local max_parallel_workers_per_gather = {1}; set local parallel_tuple_cost = 0.01;"
            + " set local parallel_setup_cost = 10000",
        inline(CubeSettings.workMemoryInMb() + "MB"), inline(workers));
  }
}
