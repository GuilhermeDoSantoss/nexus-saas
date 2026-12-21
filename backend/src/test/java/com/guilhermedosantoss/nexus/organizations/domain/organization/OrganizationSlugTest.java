package com.guilhermedosantoss.nexus.organizations.domain.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The slug contract ({@code ORG-01}). */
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
   * Lowercasing with the server's locale would turn "I" into a dotless "ı" on a Turkish server and
   * reject a valid slug; Locale.ROOT gives the same answer everywhere.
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

  /** Nothing is transliterated: a guessed spelling could collide with another organization's. */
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
