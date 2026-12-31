package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A hora que vem de quem chama ({@code API-02}): nas duas formas, ISO-8601 e microssegundos, só é
 * aceita do ano 1 ao 9999. Fora disso não há hora nenhuma, e quem usa responde {@code 400}.
 */
class ClientInstantTest {

  private static final Instant FIRST = Instant.parse("0001-01-01T00:00:00Z");
  private static final Instant LAST = Instant.parse("9999-12-31T23:59:59.999999Z");

  /** O cursor não perde o microssegundo, que é a precisão do banco, nem nas pontas da faixa. */
  @Test
  void microsecondsRoundTrip() {
    for (Instant instant :
        new Instant[] {Instant.parse("2026-12-31T12:00:00.123456Z"), FIRST, LAST}) {
      assertThat(ClientInstant.ofMicros(ClientInstant.toMicros(instant))).contains(instant);
    }
    assertThat(ClientInstant.toMicros(Instant.parse("2026-12-23T10:15:30.123456Z")))
        .isEqualTo("1798020930123456");
  }

  @Test
  void anIsoInstantIsReadUpToTheEndsOfTheRange() {
    for (Instant instant : new Instant[] {Instant.parse("2026-12-31T12:00:00Z"), FIRST, LAST}) {
      assertThat(ClientInstant.parse(instant.toString())).contains(instant);
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "ontem",
        "1.5",
        "99999999999999999999",
        "-9000000000000000000",
        "9000000000000000000",
        "-62135596800000001",
        "253402300800000000"
      })
  void microsecondsOutsideTheRangeAreNoInstant(String text) {
    assertThat(ClientInstant.ofMicros(text)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "ontem",
        "2026-12-31",
        "-9999-01-01T00:00:00Z",
        "0000-12-31T23:59:59.999999Z",
        "+10000-01-01T00:00:00Z",
        "+1000000000-12-31T23:59:59Z"
      })
  void isoTextOutsideTheRangeIsNoInstant(String text) {
    assertThat(ClientInstant.parse(text)).isEmpty();
  }
}
