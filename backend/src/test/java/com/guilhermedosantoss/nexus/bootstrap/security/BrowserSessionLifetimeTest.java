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
 * Os dois limites de sessão nas fronteiras exatas deles ({@code IAM-06}), e a garantia de que
 * nenhum valor configurado pode desligá-los em silêncio ({@code GOV-31}).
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

  /** A atividade renova o limite de inatividade, mas nunca o absoluto. */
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
   * Os limites chegam ao filtro como texto de propriedade ({@code NEXUS_SESSION_IDLE_TIMEOUT},
   * {@code NEXUS_SESSION_ABSOLUTE_TIMEOUT}), convertido pelo serviço de conversão que o Spring Boot
   * usa em {@code @Value}. Um valor vazio, ilegível, zero ou negativo tem de impedir o início da
   * aplicação, nunca produzir uma sessão que não vence.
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
   * O contêiner tem de segurar uma sessão pelo menos até o limite absoluto: um que a descartasse
   * antes transformaria todo vencimento por inatividade em {@code auth.authentication_required},
   * sem a resposta de vencimento e sem limpar o cookie. O início recusa uma configuração dessas.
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
   * Os valores aprovados ({@code GOV-31}: 30 minutos de inatividade, 8 horas no total) são os
   * padrões a que a configuração entregue chega quando nenhuma variável de ambiente os substitui.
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
        // O contêiner segura uma sessão pelo menos tanto quanto o limite absoluto (proteção da
        // memória).
        .contains("      timeout: ${NEXUS_SESSION_ABSOLUTE_TIMEOUT:8h}");
    ConversionService conversion = ApplicationConversionService.getSharedInstance();
    BrowserSessionLifetime shipped =
        new BrowserSessionLifetime(
            conversion.convert("30m", Duration.class), conversion.convert("8h", Duration.class));
    assertThat(shipped.idle()).isEqualTo(Duration.ofMinutes(30));
    assertThat(shipped.absolute()).isEqualTo(Duration.ofHours(8));
  }
}
