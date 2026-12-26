package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** Keys, isolation between keys and the memory bound of one limiter (SEC-02). */
class RateLimiterTest {

  private static final RateLimit TWO_PER_MINUTE = new RateLimit(2, 2, Duration.ofMinutes(1));

  private final AtomicLong now = new AtomicLong();

  @Test
  void eachKeyHasItsOwnBudget() {
    RateLimiter limiter = new RateLimiter("test", TWO_PER_MINUTE, 100, now::get);

    assertThat(limiter.acquire("a")).isZero();
    assertThat(limiter.acquire("a")).isZero();
    assertThat(limiter.acquire("a")).isPositive();

    // The exhausted key does not affect another one.
    assertThat(limiter.acquire("b")).isZero();
    assertThat(limiter.acquire("b")).isZero();
  }

  @Test
  void aLimitedKeyRecoversAfterTheAdvertisedWait() {
    RateLimiter limiter = new RateLimiter("test", TWO_PER_MINUTE, 100, now::get);
    limiter.acquire("a");
    limiter.acquire("a");
    Duration wait = limiter.acquire("a");

    assertThat(wait).isEqualTo(Duration.ofSeconds(30));
    now.addAndGet(wait.toNanos());
    assertThat(limiter.acquire("a")).isZero();
  }

  /**
   * Memory bound: with the map full of drained callers, a new key is refused rather than evicting a
   * caller that is being limited; once the drained buckets have refilled, the sweep drops them and
   * new keys are admitted again.
   */
  @Test
  void theMemoryBoundRefusesNewKeysUntilFullBucketsCanBeDropped() {
    RateLimiter limiter = new RateLimiter("test", TWO_PER_MINUTE, 3, now::get);
    for (String key : new String[] {"a", "b", "c"}) {
      limiter.acquire(key);
      limiter.acquire(key);
    }

    assertThat(limiter.acquire("d")).isPositive();
    assertThat(limiter.trackedKeys()).isEqualTo(3);
    // An existing key keeps its own budget in that state.
    assertThat(limiter.acquire("a")).isPositive();

    now.addAndGet(Duration.ofMinutes(1).toNanos());
    assertThat(limiter.acquire("d")).isZero();
    assertThat(limiter.trackedKeys()).isEqualTo(1);
  }

  @Test
  void refusesAnInvalidConfiguration() {
    assertThatThrownBy(() -> new RateLimit(0, 1, Duration.ofSeconds(1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RateLimit(1, 0, Duration.ofSeconds(1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RateLimit(1, 1, Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RateLimiter("test", TWO_PER_MINUTE, 0, now::get))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
