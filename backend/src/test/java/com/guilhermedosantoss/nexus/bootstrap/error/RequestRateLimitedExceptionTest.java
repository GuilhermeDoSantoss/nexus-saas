package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * {@code Retry-After} leva segundos inteiros. Arredondar para baixo diria a um cliente para voltar
 * antes de haver uma ficha, e ele seria recusado de novo; o valor é arredondado para cima e nunca
 * fica abaixo de um.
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
