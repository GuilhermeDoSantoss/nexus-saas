package com.guilhermedosantoss.nexus.testsupport;

import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * Threads of the concurrency tests of payments: started together, waited for within a limit, and
 * observed at the database when what matters is that one of them is waiting. No sleep decides a
 * result here.
 */
public final class Concurrently {

  /** Longer than any bounded wait of the application, so that reaching it is always a failure. */
  private static final Duration LIMIT = Duration.ofSeconds(20);

  private Concurrently() {}

  /** Something that one of the threads does. */
  @FunctionalInterface
  public interface Work<T> {
    T run(int index) throws Exception;
  }

  /** Runs {@code work} on {@code times} threads released at once; the results are in order. */
  public static <T> List<T> simultaneously(int times, Work<T> work) throws Exception {
    ExecutorService threads = Executors.newFixedThreadPool(times);
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<T>> pending = new ArrayList<>();
      for (int i = 0; i < times; i++) {
        int index = i;
        pending.add(
            threads.submit(() -> {
              await(start);
              return work.run(index);
            }));
      }
      start.countDown();
      List<T> results = new ArrayList<>();
      for (Future<T> one : pending) {
        results.add(result(one));
      }
      return results;
    } finally {
      threads.shutdownNow();
    }
  }

  public static <T> T result(Future<T> future) throws Exception {
    return future.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
  }

  /** Unchecked, so that it can be used where a stand-in answers. */
  public static void await(CountDownLatch latch) {
    try {
      if (!latch.await(LIMIT.toSeconds(), TimeUnit.SECONDS)) {
        throw new AssertionError("Nothing happened within the limit");
      }
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrupted);
    }
  }

  /**
   * Returns when PostgreSQL itself says that a statement like {@code statement} (a {@code LIKE}
   * pattern) is waiting for a lock.
   */
  public static void awaitLockWaiter(String statement) throws SQLException {
    long deadline = System.nanoTime() + LIMIT.toNanos();
    while (PaymentFixture.texts(
            "select 'waiting' from pg_stat_activity"
                + " where wait_event_type = 'Lock' and query like ?",
            statement)
        .isEmpty()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("Nothing ever waited for a lock: " + statement);
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }
}
