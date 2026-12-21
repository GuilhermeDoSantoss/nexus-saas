package com.guilhermedosantoss.nexus.organizations.domain.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The external identity keeps what the provider sent, exactly, and refuses what no compliant
 * provider sends. Every normalization this test rules out would be a way to merge two different
 * people into one identity.
 */
class ExternalIdentityTest {

  private static final String ISSUER = "https://identity.example/realms/nexus";

  @Test
  void keepsBothValuesExactlyAsTheTokenCarriesThem() {
    ExternalIdentity identity = new ExternalIdentity(ISSUER, "Mixed-Case.Subject_42");

    assertThat(identity.issuer()).isEqualTo(ISSUER);
    assertThat(identity.subject()).isEqualTo("Mixed-Case.Subject_42");
  }

  /** Same pair, same identity; any difference, including case or a trailing slash, is another. */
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

  /** Local development runs Keycloak on plain http; the token validation pins it anyway. */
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

  /** The subject identifies a person: it must not leak through logs or exception messages. */
  @Test
  void neverPrintsTheSubject() {
    assertThat(new ExternalIdentity(ISSUER, "person-123").toString())
        .contains(ISSUER)
        .doesNotContain("person-123");
  }
}
