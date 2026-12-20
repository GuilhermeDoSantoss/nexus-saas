package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/**
 * Startup refuses limits that would not hold. Each rejected combination is a configuration under
 * which the bound of {@code SEC-06} silently disappears.
 */
class IdentityProviderKeySettingsTest {

  @Test
  void theShippedDefaultsAreConsistent() {
    assertThatNoException().isThrownBy(() -> settings(2, 3, 300, 30, 3_600));
  }

  /** An attempt longer than the interval would let attempts overlap the interval itself. */
  @Test
  void anAttemptThatDoesNotFitInTheRefreshIntervalIsRejected() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings(10, 25, 300, 30, 3_600))
        .withMessageContaining("minimum-refresh-interval");
  }

  /** Keys would be thrown away while still allowed to be used during an outage, or the reverse. */
  @Test
  void aTimeToLiveAboveTheMaximumStalenessIsRejected() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings(2, 3, 7_200, 30, 3_600))
        .withMessageContaining("maximum-staleness");
  }

  /** Zero would mean "no timeout" to the HTTP client: an unbounded wait. */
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
