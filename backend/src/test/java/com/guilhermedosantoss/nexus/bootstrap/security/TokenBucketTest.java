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
 * Arithmetic and concurrency of one bucket (SEC-02). Time is passed in explicitly, so every
 * expectation is exact.
 */
class TokenBucketTest {

  private static final long SECOND = Duration.ofSeconds(1).toNanos();

  // 3 at once, then 1 per second.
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

  /** Recovery: once the advertised wait has passed, the caller is admitted again. */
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
   * A time earlier than the last one seen (clock moved backwards, or a thread that read the clock
   * late) mints no token, and the bucket does not count the same interval twice afterwards.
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
   * Concurrency: 64 threads released together against a burst of 10 at one instant. Exactly 10 are
   * admitted, never more: the compare-and-set never lets two requests spend the same token.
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
