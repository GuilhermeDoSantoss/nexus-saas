package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.convert.ConversionService;

/**
 * The two session limits at their exact boundaries ({@code IAM-06}), and the guarantee that no
 * configured value can switch them off silently ({@code GOV-31}).
 */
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

  /**
   * The limits reach the filter as property text ({@code NEXUS_SESSION_IDLE_TIMEOUT}, {@code
   * NEXUS_SESSION_ABSOLUTE_TIMEOUT}) converted by the conversion service Spring Boot uses for
   * {@code @Value}. An empty, unparsable, zero or negative value must stop the application at
   * startup, never produce a session that does not expire.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "''      | 8h",
        "30m     | ''",
        "abc     | 8h",
        "30m     | forever",
        "0s      | 8h",
        "-30m    | 8h",
        "30m     | -8h",
        "30m     | 0s",
        "30m     | 29m"
      })
  void noConfiguredValueSwitchesTheLimitsOff(String idle, String absolute) {
    ConversionService conversion = ApplicationConversionService.getSharedInstance();

    assertThatThrownBy(() ->
            new BrowserSessionLifetime(
                conversion.convert(idle, Duration.class),
                conversion.convert(absolute, Duration.class)))
        .isInstanceOfAny(
            NullPointerException.class,
            IllegalArgumentException.class,
            org.springframework.core.convert.ConversionFailedException.class);
  }

  /**
   * The container must hold a session at least until the absolute limit: a container that dropped
   * it first would turn every idle expiry into {@code auth.authentication_required}, without the
   * expiry answer and without clearing the cookie. Startup refuses such a configuration.
   */
  @Test
  void aContainerTimeoutShorterThanTheAbsoluteLimitIsRefused() {
    BrowserSessionLifetime lifetime =
        new BrowserSessionLifetime(Duration.ofMinutes(30), Duration.ofHours(8));

    assertThatThrownBy(() -> lifetime.requireContainerTimeoutCovers(Duration.ofMinutes(30)))
        .isInstanceOf(IllegalStateException.class);
    lifetime.requireContainerTimeoutCovers(Duration.ofHours(8));
    lifetime.requireContainerTimeoutCovers(Duration.ofHours(9));
  }

  /**
   * The approved values ({@code GOV-31}: 30 minutes idle, 8 hours absolute) are the defaults the
   * shipped configuration resolves to when no environment variable overrides them.
   */
  @Test
  void theShippedDefaultsAreTheApprovedThirtyMinutesAndEightHours() throws Exception {
    String configuration;
    try (var stream = getClass().getResourceAsStream("/application.yaml")) {
      configuration = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }

    assertThat(configuration)
        .contains("idle-timeout: ${NEXUS_SESSION_IDLE_TIMEOUT:30m}")
        .contains("absolute-timeout: ${NEXUS_SESSION_ABSOLUTE_TIMEOUT:8h}")
        // The container keeps a session at least as long as the absolute limit (memory backstop).
        .contains("      timeout: ${NEXUS_SESSION_ABSOLUTE_TIMEOUT:8h}");
    ConversionService conversion = ApplicationConversionService.getSharedInstance();
    BrowserSessionLifetime shipped =
        new BrowserSessionLifetime(
            conversion.convert("30m", Duration.class), conversion.convert("8h", Duration.class));
    assertThat(shipped.idle()).isEqualTo(Duration.ofMinutes(30));
    assertThat(shipped.absolute()).isEqualTo(Duration.ofHours(8));
  }
}
