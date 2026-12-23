package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.inline;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.jooq.Configuration;
import org.jooq.DSLContext;
import org.jooq.conf.SettingsTools;
import org.jooq.impl.DefaultTransactionProvider;
import org.molgenis.emx2.MolgenisException;

/**
 * Runs the queries of one cube within its time limit. Several queries run at the same time, on
 * connections that all see the data of one moment.
 */
class SnapshotReader {

  static final int MAX_EXTRA_CONNECTIONS = 3;

  private static final ExecutorService THREADS =
      Executors.newFixedThreadPool(
          MAX_EXTRA_CONNECTIONS, Thread.ofPlatform().daemon().name("cube-subtotals-", 0).factory());

  private final Configuration configuration;
  private final long deadline;

  SnapshotReader(DSLContext jooq, int timeoutSeconds) {
    this.configuration = requireNonNull(jooq).configuration();
    this.deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
  }

  /** Other connections do not see the changes of an open transaction, so this uses only its own. */
  <T> List<T> readInOpenTransaction(List<Function<DSLContext, T>> queries) {
    List<T> result = new ArrayList<>();
    queries.forEach(query -> result.add(query.apply(withTimeLeft(configuration).dsl())));
    return result;
  }

  <T> List<T> read(List<Function<DSLContext, T>> queries) {
    int workers = queries.size() == 1 ? 4 : 2;
    return withoutSavepoints()
        .dsl()
        .transactionResult(
            tx -> {
              setReadOnly(tx.dsl(), workers);
              if (queries.size() == 1) {
                return List.of(queries.getFirst().apply(tx.dsl()));
              }
              return readTogether(tx.dsl(), queries, workers);
            });
  }

  private <T> List<T> readTogether(
      DSLContext first, List<Function<DSLContext, T>> queries, int workers) {
    String snapshot = first.fetchSingle("select pg_export_snapshot()").into(String.class);
    List<Future<T>> others = new ArrayList<>();
    try {
      for (Function<DSLContext, T> query : queries.subList(1, queries.size())) {
        others.add(THREADS.submit(() -> readOnSnapshot(snapshot, query, workers)));
      }
      List<T> result = new ArrayList<>(List.of(queries.getFirst().apply(first)));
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

  private <T> T readOnSnapshot(String snapshot, Function<DSLContext, T> query, int workers) {
    return withoutSavepoints()
        .dsl()
        .transactionResult(
            tx -> {
              setReadOnly(tx.dsl(), workers);
              tx.dsl().execute("set transaction snapshot {0}", inline(snapshot));
              return query.apply(tx.dsl());
            });
  }

  private Configuration withoutSavepoints() {
    // PostgreSQL refuses a snapshot after a savepoint, which jOOQ sets unless nesting is off
    return withTimeLeft(configuration)
        .derive(new DefaultTransactionProvider(configuration.connectionProvider(), false));
  }

  private Configuration withTimeLeft(Configuration configuration) {
    long secondsLeft = TimeUnit.NANOSECONDS.toSeconds(deadline - System.nanoTime() + 999_999_999);
    // 0 means no limit
    int timeout = (int) Math.max(1, secondsLeft);
    return configuration.derive(
        SettingsTools.clone(configuration.settings()).withQueryTimeout(timeout));
  }

  private static void setReadOnly(DSLContext jooq, int workers) {
    jooq.execute("set transaction isolation level repeatable read, read only");
    jooq.execute(
        "set local work_mem = {0}; set local enable_sort = off;"
            // the lower cost goes with the workers: more workers at the default cost are slower
            + " set local max_parallel_workers_per_gather = {1}; set local parallel_tuple_cost = 0.01",
        inline(CubeLimits.workMemoryInMb() + "MB"), inline(workers));
  }
}
