package com.guilhermedosantoss.nexus.testsupport;

import java.sql.Connection;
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
import javax.sql.DataSource;

/**
 * As threads dos testes de concorrência: começam juntas, são esperadas dentro de um limite e são
 * observadas no banco quando o que importa é que uma delas esteja esperando. Nenhuma pausa decide
 * um resultado aqui.
 */
public final class Concurrently {

  /** Mais que qualquer espera limitada da aplicação: chegar até ele é sempre uma falha. */
  private static final Duration LIMIT = Duration.ofSeconds(20);

  private Concurrently() {}

  /** Algo que uma das threads faz. */
  @FunctionalInterface
  public interface Work<T> {
    T run(int index) throws Exception;
  }

  /** Executa {@code work} em {@code times} threads liberadas juntas; os resultados vêm em ordem. */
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

  /** Sem exceção verificada, para poder ser usada onde um dublê responde. */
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
   * Deixa {@code count} conexões abertas em {@code pool} antes de uma corrida em que todas precisam
   * esperar ao mesmo tempo pelo mesmo lock. A espera de cada uma é limitada (cinco segundos, na
   * aplicação), e o pool abre as conexões uma de cada vez: numa máquina ocupada, a primeira desiste
   * antes de a última chegar, e a corrida não é a que o teste descreve.
   */
  public static void openConnections(DataSource pool, int count) throws SQLException {
    List<Connection> opened = new ArrayList<>();
    try {
      while (opened.size() < count) {
        opened.add(pool.getConnection());
      }
    } finally {
      for (Connection connection : opened) {
        connection.close();
      }
    }
  }

  /**
   * Volta quando o próprio PostgreSQL diz que uma instrução como {@code statement} (um padrão de
   * {@code LIKE}) está esperando por um lock.
   */
  public static void awaitLockWaiter(String statement) throws Exception {
    awaitLockWaiters(1, statement, List.of());
  }

  /**
   * Volta quando {@code expected} instruções como {@code statement} esperam por um lock. Um dos
   * {@code contenders} que termina antes disso já desmente o teste: a falha é imediata e diz como
   * ele terminou.
   */
  public static void awaitLockWaiters(
      int expected, String statement, List<? extends Future<?>> contenders) throws Exception {
    long deadline = System.nanoTime() + LIMIT.toNanos();
    int waiting;
    while ((waiting =
            PaymentFixture.texts(
                    "select 'waiting' from pg_stat_activity"
                        + " where wait_event_type = 'Lock' and query like ?",
                    statement)
                .size())
        < expected) {
      String progress = "%d of %d waited for a lock: %s".formatted(waiting, expected, statement);
      for (Future<?> contender : contenders) {
        if (contender.isDone()) {
          throw new AssertionError(
              "One ended (%s) when only %s".formatted(contender.get(), progress));
        }
      }
      if (System.nanoTime() > deadline) {
        throw new AssertionError("Only " + progress);
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }
}
