package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** The two session limits at their exact boundaries ({@code IAM-06}). */
class BrowserSessionLifetimeTest {

  private static final Instant SIGNED_IN = Instant.parse("2026-12-23T08:00:00Z");
  private static final BrowserSessionLifetime LIFETIME =
      new BrowserSessionLifetime(Duration.ofMinutes(30), Duration.ofHours(8));

  @Test
  void theIdleLimitIsReachedAtItsExactInstant() {
    Instant lastUsed = SIGNED_IN.plus(Duration.ofHours(1));

    assertThat(
            LIFETIME.isOver(
                SIGNED_IN, lastUsed, lastUsed.plus(Duration.ofMinutes(30)).minusNanos(1)))
        .isFalse();
    assertThat(LIFETIME.isOver(SIGNED_IN, lastUsed, lastUsed.plus(Duration.ofMinutes(30))))
        .isTrue();
    assertThat(LIFETIME.isOver(SIGNED_IN, lastUsed, lastUsed.plus(Duration.ofMinutes(31))))
        .isTrue();
  }

  /** Activity renews the idle limit but never the absolute one. */
  @Test
  void theAbsoluteLimitIsReachedAtItsExactInstantHoweverRecentTheLastRequest() {
    Instant end = SIGNED_IN.plus(Duration.ofHours(8));

    assertThat(LIFETIME.isOver(SIGNED_IN, end.minusSeconds(1), end.minusNanos(1))).isFalse();
    assertThat(LIFETIME.isOver(SIGNED_IN, end.minusSeconds(1), end)).isTrue();
    assertThat(LIFETIME.isOver(SIGNED_IN, end.minusSeconds(1), end.plusSeconds(1))).isTrue();
  }

  @Test
  void limitsMustBePositiveAndTheAbsoluteOneNotShorterThanTheIdleOne() {
    assertThatThrownBy(() -> new BrowserSessionLifetime(Duration.ZERO, Duration.ofHours(1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new BrowserSessionLifetime(Duration.ofMinutes(30), Duration.ofMinutes(29)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(
            new BrowserSessionLifetime(Duration.ofMinutes(30), Duration.ofMinutes(30)).absolute())
        .isEqualTo(Duration.ofMinutes(30));
  }
}
