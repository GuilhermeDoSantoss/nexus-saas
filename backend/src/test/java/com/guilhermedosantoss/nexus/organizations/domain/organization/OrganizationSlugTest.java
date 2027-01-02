package com.guilhermedosantoss.nexus.organizations.domain.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** O contrato do slug ({@code ORG-01}). */
class OrganizationSlugTest {

  @ParameterizedTest
  @ValueSource(strings = {"abc", "agencia-lume", "3m-brasil", "a1-b2-c3", "123"})
  void canonicalSlugsAreAccepted(String slug) {
    assertThat(OrganizationSlug.of(slug).value()).isEqualTo(slug);
    assertThat(new OrganizationSlug(slug).value()).isEqualTo(slug);
  }

  @Test
  void inputIsTrimmedAndLowercased() {
    assertThat(OrganizationSlug.of("  Agencia-LUME ").value()).isEqualTo("agencia-lume");
  }

  /**
   * Passar para minúsculas com o locale do servidor transformaria "I" num "ı" sem ponto num
   * servidor turco e recusaria um slug válido; Locale.ROOT dá a mesma resposta em todo lugar.
   */
  @Test
  void lowercasingDoesNotDependOnTheServerLocale() {
    Locale previous = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));
      assertThat(OrganizationSlug.of("NEXUS-IT").value()).isEqualTo("nexus-it");
    } finally {
      Locale.setDefault(previous);
    }
  }

  @Test
  void theLengthIsBetweenThreeAndSixtyThree() {
    assertThat(OrganizationSlug.of("a".repeat(63)).value()).hasSize(63);
    assertThatThrownBy(() -> OrganizationSlug.of("a".repeat(64)))
        .isInstanceOf(InvalidOrganizationSlugException.class);
    assertThatThrownBy(() -> OrganizationSlug.of("ab"))
        .isInstanceOf(InvalidOrganizationSlugException.class);
  }

  /** Nada é transliterado: uma grafia adivinhada poderia colidir com a de outra organização. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "-abc",
        "abc-",
        "a--b",
        "ab_c",
        "ab c",
        "a.bc",
        "agência",
        "abc/def",
        "abc\u0000"
      })
  void anythingElseIsRejected(String slug) {
    assertThatThrownBy(() -> OrganizationSlug.of(slug))
        .isInstanceOf(InvalidOrganizationSlugException.class);
  }

  @Test
  void theConstructorAcceptsOnlyTheCanonicalForm() {
    assertThatThrownBy(() -> new OrganizationSlug("Agencia"))
        .isInstanceOf(InvalidOrganizationSlugException.class);
    assertThatThrownBy(() -> new OrganizationSlug(" agencia"))
        .isInstanceOf(InvalidOrganizationSlugException.class);
    assertThatThrownBy(() -> OrganizationSlug.of(null))
        .isInstanceOf(InvalidOrganizationSlugException.class);
  }

  @Test
  void theFailureIsPublishedWithAConstantDetail() {
    assertThatThrownBy(() -> OrganizationSlug.of("secret_value"))
        .isInstanceOfSatisfying(
            InvalidOrganizationSlugException.class,
            failure -> {
              assertThat(failure.code().value()).isEqualTo("organization.invalid_slug");
              assertThat(failure.detail()).doesNotContain("secret");
            });
  }
}
