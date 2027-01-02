package com.guilhermedosantoss.nexus.organizations.domain.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** A limpeza do nome de exibição tomado do provedor de identidade ({@code GOV-27}). */
class DisplayNameTest {

  @ParameterizedTest(name = "[{index}] {2}")
  @CsvSource(
      delimiter = '|',
      value = {
        "Ana Maria|Ana Maria|plain",
        "'  Ana   Maria  '|Ana Maria|whitespace runs and ends",
        "'Ana\tMaria\n'|Ana Maria|tabs and line breaks are whitespace",
        "'Ana\u00a0Maria'|Ana Maria|no-break space is whitespace",
        "'Jose\u0301'|José|NFC composes the accent",
        "'Ana\u202eairaM'|AnaairaM|right-to-left override removed",
        "'Ana\u2066 Maria\u2069'|Ana Maria|isolates removed",
        "'Ana\u0007Maria'|AnaMaria|control removed, not replaced",
        "'李 小龍'|李 小龍|other scripts kept",
        "'Zoë 😀'|Zoë 😀|emoji kept",
        "'<script>alert(1)</script>'|<script>alert(1)</script>|markup kept as text: escaping is the client's job"
      })
  void cleansAClaimIntoTheNameColleaguesSee(String claim, String expected, String why) {
    assertThat(DisplayName.fromClaim(claim)).as(why).contains(new DisplayName(expected));
  }

  @Test
  void anAbsentBlankOrInvisibleClaimGivesNoName() {
    assertThat(DisplayName.fromClaim(null)).isEmpty();
    assertThat(DisplayName.fromClaim("")).isEmpty();
    assertThat(DisplayName.fromClaim(" \t\u00a0 ")).isEmpty();
    assertThat(DisplayName.fromClaim("\u202e\u2066\u0007")).isEmpty();
  }

  /**
   * Contado em pontos de código; um nome acima do limite é descartado, nunca cortado em outro nome.
   */
  @Test
  void theLimitIs150CodePointsAndLongerNamesAreDroppedNotCut() {
    String limit = "😀".repeat(150);
    assertThat(DisplayName.fromClaim(limit)).map(DisplayName::value).contains(limit);
    assertThat(DisplayName.fromClaim(limit + "a")).isEmpty();
  }

  @Test
  void equalNamesAreEqualValuesAndNothingMakesThemUnique() {
    assertThat(DisplayName.fromClaim("Ana")).isEqualTo(Optional.of(new DisplayName("Ana")));
  }

  @Test
  void theConstructorAcceptsOnlyAlreadyCleanValues() {
    assertThatThrownBy(() -> new DisplayName(" Ana")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DisplayName("")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DisplayName("A\u202eB"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
