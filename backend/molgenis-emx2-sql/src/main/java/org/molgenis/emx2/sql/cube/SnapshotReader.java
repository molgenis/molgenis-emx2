package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.inline;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import org.jooq.Configuration;
import org.jooq.DSLContext;
import org.jooq.impl.DefaultTransactionProvider;
import org.molgenis.emx2.MolgenisException;

/** Runs queries at the same time on several connections that all see the data of one moment. */
class SnapshotReader {

  private static final int MAX_EXTRA_CONNECTIONS = 3;
  private static final ExecutorService THREADS =
      Executors.newFixedThreadPool(
          MAX_EXTRA_CONNECTIONS, Thread.ofPlatform().daemon().name("cube-subtotals-", 0).factory());

  private SnapshotReader() {}

  static <T> List<T> readAll(DSLContext jooq, List<Function<DSLContext, T>> queries) {
    // PostgreSQL refuses a snapshot after a savepoint, which jOOQ sets unless nesting is off
    Configuration withoutSavepoints =
        jooq.configuration()
            .derive(
                new DefaultTransactionProvider(jooq.configuration().connectionProvider(), false));
    return withoutSavepoints.dsl().transactionResult(tx -> readAll(withoutSavepoints, tx, queries));
  }

  private static <T> List<T> readAll(
      Configuration configuration, Configuration first, List<Function<DSLContext, T>> queries) {
    setReadOnly(first.dsl());
    String snapshot = first.dsl().fetchSingle("select pg_export_snapshot()").into(String.class);
    List<Future<T>> others = new ArrayList<>();
    try {
      for (Function<DSLContext, T> query : queries.subList(1, queries.size())) {
        others.add(THREADS.submit(() -> readOne(configuration, snapshot, query)));
      }
      List<T> result = new ArrayList<>(List.of(queries.getFirst().apply(first.dsl())));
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

  private static <T> T readOne(
      Configuration configuration, String snapshot, Function<DSLContext, T> query) {
    return configuration
        .dsl()
        .transactionResult(
            tx -> {
              setReadOnly(tx.dsl());
              tx.dsl().execute("set transaction snapshot {0}", inline(snapshot));
              return query.apply(tx.dsl());
            });
  }

  private static void setReadOnly(DSLContext jooq) {
    jooq.execute("set transaction isolation level repeatable read, read only");
  }
}
