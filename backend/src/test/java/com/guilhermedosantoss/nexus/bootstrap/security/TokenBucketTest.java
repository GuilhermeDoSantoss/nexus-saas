package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/**
 * A aritmética e a concorrência de um balde (SEC-02). O instante é passado explicitamente, então
 * toda expectativa é exata.
 */
class TokenBucketTest {

  private static final long SECOND = Duration.ofSeconds(1).toNanos();

  // 3 de uma vez e depois 1 por segundo.
  private static final RateLimit LIMIT = new RateLimit(3, 1, Duration.ofSeconds(1));

  @Test
  void admitsTheBurstThenRefusesWithTheTimeUntilTheNextToken() {
    TokenBucket bucket = new TokenBucket(LIMIT, 0);

    assertThat(bucket.tryConsume(0)).isZero();
    assertThat(bucket.tryConsume(0)).isZero();
    assertThat(bucket.tryConsume(0)).isZero();
    assertThat(bucket.tryConsume(0)).isEqualTo(SECOND);
    assertThat(bucket.tryConsume(SECOND / 4)).isEqualTo(3 * SECOND / 4);
  }

  /** A recuperação: passada a espera anunciada, quem chama é aceito de novo. */
  @Test
  void aRefusedCallerIsAdmittedAfterTheAdvertisedWait() {
    TokenBucket bucket = new TokenBucket(LIMIT, 0);
    for (int i = 0; i < 3; i++) {
      bucket.tryConsume(0);
    }
    long wait = bucket.tryConsume(0);

    assertThat(bucket.tryConsume(wait - 1)).isPositive();
    assertThat(bucket.tryConsume(wait)).isZero();
  }

  @Test
  void refillsNeverExceedTheBurst() {
    TokenBucket bucket = new TokenBucket(LIMIT, 0);
    bucket.tryConsume(0);

    long muchLater = 3_600 * SECOND;
    assertThat(bucket.isFull(muchLater)).isTrue();
    for (int i = 0; i < 3; i++) {
      assertThat(bucket.tryConsume(muchLater)).isZero();
    }
    assertThat(bucket.tryConsume(muchLater)).isPositive();
  }

  /**
   * Um instante anterior ao último visto (o relógio andou para trás, ou uma thread o leu tarde) não
   * cria ficha, e o balde não conta duas vezes o mesmo intervalo depois.
   */
  @Test
  void aTimeEarlierThanTheLastOneSeenMintsNothing() {
    TokenBucket bucket = new TokenBucket(LIMIT, 10 * SECOND);
    for (int i = 0; i < 3; i++) {
      bucket.tryConsume(10 * SECOND);
    }

    assertThat(bucket.tryConsume(5 * SECOND)).isEqualTo(SECOND);
    assertThat(bucket.tryConsume(11 * SECOND)).isZero();
    assertThat(bucket.tryConsume(11 * SECOND)).isPositive();
  }

  /**
   * Concorrência: 64 threads liberadas juntas contra uma rajada de 10 num mesmo instante.
   * Exatamente 10 são aceitas, nunca mais: a comparação com troca nunca deixa duas requisições
   * gastarem a mesma ficha.
   */
  @Test
  void concurrentRequestsNeverSpendTheSameToken() throws Exception {
    TokenBucket bucket = new TokenBucket(new RateLimit(10, 1, Duration.ofHours(1)), 0);
    int threads = 64;
    CountDownLatch start = new CountDownLatch(1);
    List<Callable<Boolean>> requests = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      requests.add(() -> {
        start.await();
        return bucket.tryConsume(0) == 0;
      });
    }
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Boolean>> outcomes = new ArrayList<>();
      for (Callable<Boolean> request : requests) {
        outcomes.add(pool.submit(request));
      }
      start.countDown();
      int admitted = 0;
      for (Future<Boolean> outcome : outcomes) {
        admitted += outcome.get() ? 1 : 0;
      }
      assertThat(admitted).isEqualTo(10);
    } finally {
      pool.shutdownNow();
    }
  }
}
