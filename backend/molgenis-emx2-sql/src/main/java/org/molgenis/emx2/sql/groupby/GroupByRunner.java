package org.molgenis.emx2.sql.groupby;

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
import org.molgenis.emx2.ServerBusyException;
import org.molgenis.emx2.sql.SqlMolgenisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Waits for a place, and runs one grouped count within its time limit. One statement counts
 * everything, but there can be small statements before it, to find the keys of a filter or to
 * choose how to count. It asks for a new context before each statement, so that together they stay
 * within the limit.
 */
class GroupByRunner {

  private static final Logger logger = LoggerFactory.getLogger(GroupByRunner.class);
  private static final Semaphore PLACES =
      new Semaphore(GroupBySettings.maxConcurrentGroupedCounts(), true);
  private static final String QUERY_CANCELED = "57014";

  private final Configuration configuration;
  private final boolean isInOpenTransaction;
  private final GroupByTimeoutAdvice advice;

  GroupByRunner(DSLContext jooq, boolean isInOpenTransaction, GroupByTimeoutAdvice advice) {
    this.configuration = requireNonNull(jooq).configuration();
    this.isInOpenTransaction = isInOpenTransaction;
    this.advice = requireNonNull(advice);
  }

  /** Waits for a place, for at most the time limit of the grouped count, and then runs it. */
  <T> T run(Function<Supplier<DSLContext>, T> groupBy) {
    waitForPlace();
    try {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(advice.timeoutSeconds());
      return runInTransaction(groupBy, deadline);
    } catch (DataAccessException e) {
      throw toExplainedException(e);
    } finally {
      PLACES.release();
    }
  }

  private void waitForPlace() {
    try {
      if (!PLACES.tryAcquire(advice.timeoutSeconds(), TimeUnit.SECONDS)) {
        throw new ServerBusyException(
            "The server ran %d grouped counts for the whole %d seconds this one waited. Try again later."
                .formatted(GroupBySettings.maxConcurrentGroupedCounts(), advice.timeoutSeconds()));
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MolgenisException("Grouped count was interrupted", e);
    }
  }

  private <T> T runInTransaction(Function<Supplier<DSLContext>, T> groupBy, long deadline) {
    return withTimeLeft(configuration, deadline)
        .dsl()
        .transactionResult(
            transaction -> {
              // in an open transaction, the settings would stay on after the grouped count
              if (!isInOpenTransaction) {
                applySettings(transaction.dsl());
              }
              return groupBy.apply(() -> withTimeLeft(transaction, deadline).dsl());
            });
  }

  private MolgenisException toExplainedException(DataAccessException e) {
    if (!QUERY_CANCELED.equals(e.sqlState())) {
      return new SqlMolgenisException("Grouped count failed", e);
    }
    logger.warn(advice.logMessage());
    String message = advice.userMessage();
    return new ServerBusyException(
        isInOpenTransaction ? message : "Transaction failed: " + message);
  }

  private static Configuration withTimeLeft(Configuration configuration, long deadline) {
    long secondsLeft = TimeUnit.NANOSECONDS.toSeconds(deadline - System.nanoTime() + 999_999_999);
    if (secondsLeft <= 0) {
      throw new DataAccessException(
          "Grouped count timed out", new SQLException("Grouped count timed out", QUERY_CANCELED));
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
        inline(GroupBySettings.workMemoryInMb() + "MB"));
  }
}
