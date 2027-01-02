package com.guilhermedosantoss.nexus.organizations.domain.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A identidade externa guarda o que o provedor enviou, exatamente, e recusa o que nenhum provedor
 * em conformidade envia. Toda normalização que este teste exclui seria um jeito de fundir duas
 * pessoas diferentes numa identidade.
 */
class ExternalIdentityTest {

  private static final String ISSUER = "https://identity.example/realms/nexus";

  @Test
  void keepsBothValuesExactlyAsTheTokenCarriesThem() {
    ExternalIdentity identity = new ExternalIdentity(ISSUER, "Mixed-Case.Subject_42");

    assertThat(identity.issuer()).isEqualTo(ISSUER);
    assertThat(identity.subject()).isEqualTo("Mixed-Case.Subject_42");
  }

  /**
   * O mesmo par, a mesma identidade; qualquer diferença, inclusive maiúsculas ou uma barra no fim,
   * é outra.
   */
  @Test
  void equalityIsExactOnBothValues() {
    ExternalIdentity identity = new ExternalIdentity(ISSUER, "subject");

    assertThat(identity).isEqualTo(new ExternalIdentity(ISSUER, "subject"));
    assertThat(identity).isNotEqualTo(new ExternalIdentity(ISSUER, "Subject"));
    assertThat(identity).isNotEqualTo(new ExternalIdentity(ISSUER + "/", "subject"));
    assertThat(identity).isNotEqualTo(new ExternalIdentity("https://other.example/x", "subject"));
  }

  @Test
  void acceptsTheLongestSubjectTheSpecificationAllows() {
    String longest = "s".repeat(ExternalIdentity.MAX_SUBJECT_LENGTH);

    assertThat(new ExternalIdentity(ISSUER, longest).subject()).hasSize(255);
  }

  /**
   * O desenvolvimento local roda o Keycloak em http simples; a validação do token o fixa de
   * qualquer modo.
   */
  @Test
  void acceptsAnHttpIssuer() {
    assertThat(new ExternalIdentity("http://localhost:8081/realms/nexus", "s").issuer())
        .startsWith("http://");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "subject with space",
        " leading",
        "trailing ",
        "line\nbreak",
        "tab\tinside",
        "nul\u0000inside"
      })
  void refusesSubjectsNoProviderSends(String subject) {
    assertThatThrownBy(() -> new ExternalIdentity(ISSUER, subject))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void refusesASubjectLongerThanTheSpecificationAllows() {
    String tooLong = "s".repeat(ExternalIdentity.MAX_SUBJECT_LENGTH + 1);

    assertThatThrownBy(() -> new ExternalIdentity(ISSUER, tooLong))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "identity.example",
        "ftp://identity.example",
        "https://",
        "https://identity.example/realms/a b",
        " https://identity.example",
        "https://identity.example\n"
      })
  void refusesIssuersThatAreNotAbsoluteHttpUrls(String issuer) {
    assertThatThrownBy(() -> new ExternalIdentity(issuer, "subject"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void refusesMissingValues() {
    assertThatThrownBy(() -> new ExternalIdentity(null, "subject"))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new ExternalIdentity(ISSUER, null))
        .isInstanceOf(NullPointerException.class);
  }

  /** O subject identifica uma pessoa: não pode vazar por logs ou mensagens de exceção. */
  @Test
  void neverPrintsTheSubject() {
    assertThat(new ExternalIdentity(ISSUER, "person-123").toString())
        .contains(ISSUER)
        .doesNotContain("person-123");
  }
}
