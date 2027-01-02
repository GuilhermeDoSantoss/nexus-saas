package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/**
 * O início recusa limites que não valeriam. Cada combinação recusada é uma configuração em que o
 * limite de {@code SEC-06} some em silêncio.
 */
class IdentityProviderKeySettingsTest {

  @Test
  void theShippedDefaultsAreConsistent() {
    assertThatNoException().isThrownBy(() -> settings(2, 3, 300, 30, 3_600));
  }

  /**
   * Uma tentativa mais longa que o intervalo deixaria as tentativas se sobreporem ao próprio
   * intervalo.
   */
  @Test
  void anAttemptThatDoesNotFitInTheRefreshIntervalIsRejected() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings(10, 25, 300, 30, 3_600))
        .withMessageContaining("minimum-refresh-interval");
  }

  /**
   * As chaves seriam jogadas fora enquanto ainda podem ser usadas durante uma indisponibilidade, ou
   * o contrário.
   */
  @Test
  void aTimeToLiveAboveTheMaximumStalenessIsRejected() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings(2, 3, 7_200, 30, 3_600))
        .withMessageContaining("maximum-staleness");
  }

  /** Zero significaria "sem limite de tempo" para o cliente HTTP: uma espera sem fim. */
  @Test
  void aZeroTimeoutIsRejected() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings(0, 3, 300, 30, 3_600))
        .withMessageContaining("connect-timeout");
  }

  private static IdentityProviderKeySettings settings(
      long connect, long read, long timeToLive, long interval, long staleness) {
    return new IdentityProviderKeySettings(
        Duration.ofSeconds(connect),
        Duration.ofSeconds(read),
        DataSize.ofKilobytes(50),
        Duration.ofSeconds(timeToLive),
        Duration.ofSeconds(interval),
        Duration.ofSeconds(staleness));
  }
}
