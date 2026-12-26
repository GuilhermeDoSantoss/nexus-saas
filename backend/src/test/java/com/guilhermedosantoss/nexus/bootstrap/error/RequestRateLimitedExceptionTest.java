package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * {@code Retry-After} carries whole seconds. Rounding down would tell a client to come back before
 * a token exists, so it would be refused again; the value is rounded up and never below one.
 */
class RequestRateLimitedExceptionTest {

  @Test
  void retryAfterIsRoundedUpToWholeSecondsAndNeverBelowOne() {
    assertThat(new RequestRateLimitedException(Duration.ofNanos(1)).retryAfterSeconds())
        .isEqualTo(1);
    assertThat(new RequestRateLimitedException(Duration.ofMillis(999)).retryAfterSeconds())
        .isEqualTo(1);
    assertThat(new RequestRateLimitedException(Duration.ofSeconds(1)).retryAfterSeconds())
        .isEqualTo(1);
    assertThat(new RequestRateLimitedException(Duration.ofMillis(1001)).retryAfterSeconds())
        .isEqualTo(2);
    assertThat(new RequestRateLimitedException(Duration.ofMinutes(6)).retryAfterSeconds())
        .isEqualTo(360);
  }
}
