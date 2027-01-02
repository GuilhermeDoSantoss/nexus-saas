package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** O que a API aceita como dia do calendário, para prazos e para o dia de um resumo. */
class CalendarDayTest {

  @Test
  void anOrdinaryDayIsRead() {
    assertThat(CalendarDay.parse("2028-02-29")).contains(LocalDate.of(2028, 2, 29));
    assertThat(CalendarDay.valueOf("1000-01-01").value()).isEqualTo(LocalDate.of(1000, 1, 1));
    assertThat(CalendarDay.valueOf("9999-12-31").value()).isEqualTo(LocalDate.of(9999, 12, 31));
  }

  /**
   * Dias que não existem, outras formas, instantes e os anos com sinal que {@code LocalDate}
   * sozinho aceitaria. A recusa nunca repete o texto recebido.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "hoje",
        "2027-02-29",
        "2027-13-01",
        "2027-1-1",
        "01/02/2027",
        "0999-12-31",
        "+1000000-01-01",
        "-2027-01-01",
        "2027-01-01T00:00:00Z",
        " 2027-01-01"
      })
  void anythingElseIsRefusedWithoutRepeatingIt(String text) {
    assertThat(CalendarDay.parse(text)).isEmpty();
    assertThatIllegalArgumentException()
        .isThrownBy(() -> CalendarDay.valueOf(text))
        .withMessage("Not a calendar day (YYYY-MM-DD)")
        .withNoCause();
  }
}
