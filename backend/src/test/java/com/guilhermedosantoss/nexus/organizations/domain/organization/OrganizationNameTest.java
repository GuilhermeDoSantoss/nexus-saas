package com.guilhermedosantoss.nexus.organizations.domain.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A normalização e a validação de nomes de organização ({@code ORG-01}). */
class OrganizationNameTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Agência Lume Digital Ltda.",
        "Café & Cia",
        "3M do Brasil",
        "São João Comércio de Peças",
        "Ação Social Ñandú",
        "株式会社ネクサス",
        "X"
      })
  void realCompanyNamesAreKeptAsTyped(String typed) {
    assertThat(OrganizationName.of(typed).value()).isEqualTo(typed);
  }

  @Test
  void surroundingAndRepeatedWhitespaceOfAnyKindBecomesSingleSpaces() {
    assertThat(OrganizationName.of("  Agência \t Lume\n\nDigital  ").value())
        .isEqualTo("Agência Lume Digital");
    assertThat(OrganizationName.of("\u00a0Agência\u2003\u3000Lume\u2028").value())
        .isEqualTo("Agência Lume");
  }

  /**
   * "é" digitado como um ponto de código só ou como "e" mais um acento combinante é o mesmo nome.
   */
  @Test
  void decomposedAccentsAreComposed() {
    OrganizationName decomposed = OrganizationName.of("Cafe\u0301");
    assertThat(decomposed.value()).isEqualTo("Café");
    assertThat(decomposed).isEqualTo(OrganizationName.of("Café"));
  }

  @Test
  void theLengthIsCountedInCharactersNotInJavaCodeUnits() {
    String emoji = "\uD83D\uDE00";
    assertThat(OrganizationName.of(emoji.repeat(150)).value()).hasSize(300);
    assertThatThrownBy(() -> OrganizationName.of(emoji.repeat(151)))
        .isInstanceOf(InvalidOrganizationNameException.class);
    assertThat(OrganizationName.of("á".repeat(150)).value()).hasSize(150);
    assertThatThrownBy(() -> OrganizationName.of("á".repeat(151)))
        .isInstanceOf(InvalidOrganizationNameException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "\t\n", "\u00a0\u3000"})
  void aNameThatIsOnlyWhitespaceIsRejected(String blank) {
    assertThatThrownBy(() -> OrganizationName.of(blank))
        .isInstanceOf(InvalidOrganizationNameException.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Acme\u0000Corp",
        "Acme\u0007Corp",
        "Acme\u001bCorp",
        "Acme\u007fCorp",
        "Acme\u009fCorp",
        "Acme\u202eproC",
        "Acme\u2066Corp\u2069"
      })
  void controlAndTextDirectionCharactersAreRejected(String text) {
    assertThatThrownBy(() -> OrganizationName.of(text))
        .isInstanceOf(InvalidOrganizationNameException.class);
  }

  @Test
  void nullIsRejectedAsInvalidInput() {
    assertThatThrownBy(() -> OrganizationName.of(null))
        .isInstanceOf(InvalidOrganizationNameException.class);
  }

  /** É o construtor canônico que lê valores gravados: ele não conserta nada. */
  @ParameterizedTest
  @ValueSource(strings = {" Acme", "Acme ", "Acme  Corp", "Acme\tCorp", "Cafe\u0301"})
  void theConstructorAcceptsOnlyTheNormalizedForm(String unnormalized) {
    assertThatThrownBy(() -> new OrganizationName(unnormalized))
        .isInstanceOf(InvalidOrganizationNameException.class);
  }

  @Test
  void theFailureIsPublishedWithAConstantDetailThatNeverEchoesTheInput() {
    assertThatThrownBy(() -> OrganizationName.of("secret\u0007"))
        .isInstanceOfSatisfying(
            InvalidOrganizationNameException.class,
            failure -> {
              assertThat(failure.code().value()).isEqualTo("organization.invalid_name");
              assertThat(failure.detail()).doesNotContain("secret");
            });
  }
}
