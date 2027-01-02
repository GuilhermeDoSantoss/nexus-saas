package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** As chaves, o isolamento entre elas e o limite de memória de um limitador (SEC-02). */
class RateLimiterTest {

  private static final RateLimit TWO_PER_MINUTE = new RateLimit(2, 2, Duration.ofMinutes(1));

  private final AtomicLong now = new AtomicLong();

  @Test
  void eachKeyHasItsOwnBudget() {
    RateLimiter limiter = new RateLimiter("test", TWO_PER_MINUTE, 100, now::get);

    assertThat(limiter.acquire("a")).isZero();
    assertThat(limiter.acquire("a")).isZero();
    assertThat(limiter.acquire("a")).isPositive();

    // A chave esgotada não afeta outra.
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
   * O limite de memória: com o mapa cheio de chamadores esgotados, uma chave nova é recusada, em
   * vez de tirar do mapa um que está sendo limitado; quando os baldes esgotados se enchem de novo,
   * a limpeza os descarta, e chaves novas voltam a ser aceitas.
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
    // Uma chave que já existe mantém a própria cota nesse estado.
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
