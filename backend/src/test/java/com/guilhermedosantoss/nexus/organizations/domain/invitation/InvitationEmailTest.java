package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Normalization and structural validation of the invitation address ({@code ACC-03}). */
class InvitationEmailTest {

  @Test
  void trimsAndLowersTheWholeAddressAndKeepsAliases() {
    assertThat(InvitationEmail.of("  Ana.Maria+Time@Example.COM\t").value())
        .isEqualTo("ana.maria+time@example.com");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        "a@b.c",
        "sem-arroba.example.com",
        "duas@@example.com",
        "dois@arrobas@example.com",
        "pessoa@semponto",
        "pessoa @example.com",
        "pessoa@exa mple.com",
        "pessoa@example.com\u0000",
        "pessoa\u0007@example.com",
        "@example.com",
        "pessoa@.",
      })
  void refusesWhatIsNotAnAddress(String text) {
    assertThatThrownBy(() -> InvitationEmail.of(text))
        .isInstanceOf(InvalidInvitationEmailException.class);
  }

  @Test
  void boundsTheLocalPartAndTheWholeAddress() {
    String local64 = "a".repeat(64);
    assertThat(InvitationEmail.of(local64 + "@example.com").value()).startsWith(local64);
    assertThatThrownBy(() -> InvitationEmail.of("a".repeat(65) + "@example.com"))
        .isInstanceOf(InvalidInvitationEmailException.class);
    String fits = "pessoa@" + "d".repeat(243) + ".com";
    assertThat(fits).hasSize(254);
    assertThat(InvitationEmail.of(fits).value()).isEqualTo(fits);
    assertThatThrownBy(() -> InvitationEmail.of("x" + fits))
        .isInstanceOf(InvalidInvitationEmailException.class);
  }

  @Test
  void theConstructorAcceptsOnlyANormalizedAddress() {
    assertThatThrownBy(() -> new InvitationEmail("Pessoa@example.com"))
        .isInstanceOf(InvalidInvitationEmailException.class);
    assertThatThrownBy(() -> new InvitationEmail(" pessoa@example.com"))
        .isInstanceOf(InvalidInvitationEmailException.class);
  }

  @Test
  void neverPrintsTheAddress() {
    assertThat(InvitationEmail.of("pessoa@example.com").toString()).doesNotContain("pessoa");
  }
}
