package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What the API accepts as a calendar day, for due dates and for the day of a summary. */
class CalendarDayTest {

  @Test
  void anOrdinaryDayIsRead() {
    assertThat(CalendarDay.parse("2028-02-29")).contains(LocalDate.of(2028, 2, 29));
    assertThat(CalendarDay.valueOf("1000-01-01").value()).isEqualTo(LocalDate.of(1000, 1, 1));
    assertThat(CalendarDay.valueOf("9999-12-31").value()).isEqualTo(LocalDate.of(9999, 12, 31));
  }

  /**
   * Days that do not exist, other forms, instants, and the signed years {@code LocalDate} alone
   * would accept. The refusal never repeats the text received.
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
