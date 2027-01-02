package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * O token do convite: 256 bits aleatórios, seguro para URL, gravado só como SHA-256 ({@code
 * ACC-03}).
 */
class InvitationTokenTest {

  @Test
  void carries256BitsAsUrlSafeTextWithoutPadding() {
    String value = InvitationToken.generate().value();

    assertThat(value).hasSize(43).matches("[A-Za-z0-9_-]{43}");
    assertThat(Base64.getUrlDecoder().decode(value)).hasSize(32);
  }

  @Test
  void theHashIsTheSha256OfTheTextAndIs32Bytes() throws Exception {
    InvitationToken token = InvitationToken.generate();

    assertThat(token.hash())
        .hasSize(32)
        .isEqualTo(
            MessageDigest.getInstance("SHA-256")
                .digest(token.value().getBytes(StandardCharsets.US_ASCII)));
  }

  @Test
  void tenThousandTokensAreAllDifferent() {
    Set<String> seen = new HashSet<>();
    for (int index = 0; index < 10_000; index++) {
      seen.add(InvitationToken.generate().value());
    }
    assertThat(seen).hasSize(10_000);
  }

  @Test
  void neverPrintsTheSecret() {
    InvitationToken token = InvitationToken.generate();

    assertThat(token.toString()).doesNotContain(token.value()).contains("redacted");
  }

  /**
   * Só a forma de um token gerado é aceita ({@code ACC-04}); qualquer outra coisa não é um token.
   */
  @Test
  void parsesOnlyTheShapeOfAGeneratedToken() {
    InvitationToken generated = InvitationToken.generate();

    assertThat(InvitationToken.parse(generated.value()))
        .hasValueSatisfying(parsed -> assertThat(parsed.hash()).isEqualTo(generated.hash()));
    for (String text :
        new String[] {
          null,
          "",
          generated.value().substring(1),
          generated.value() + "A",
          "+".repeat(43),
          "=".repeat(43),
          " " + generated.value().substring(1),
          generated.value().substring(0, 42) + "\n"
        }) {
      assertThat(InvitationToken.parse(text)).as(String.valueOf(text)).isEmpty();
    }
  }
}
