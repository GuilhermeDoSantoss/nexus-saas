package com.guilhermedosantoss.nexus.payments.application.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A sessão que autoriza a página a autenticar um cartão (PAY-09): inteira ou nenhuma. */
class CardAuthenticationSessionTest {

  private static final Instant DEADLINE = Instant.parse("2027-01-02T15:00:00Z");

  @Test
  void whatTheProviderAnsweredIsKeptAsItCame() {
    String longest = "a".repeat(4096);

    assertThat(new CardAuthenticationSession("eyJ+/=.-_", DEADLINE).value()).isEqualTo("eyJ+/=.-_");
    assertThat(new CardAuthenticationSession(longest, DEADLINE).value()).isEqualTo(longest);
  }

  @Test
  void whatCannotBeASessionIsRefusedAndNotRepeated() {
    for (String value :
        List.of("", " ", "sessao sintetica", "sessao\n", "sess\u00e3o", "a".repeat(4097))) {
      assertThatThrownBy(() -> new CardAuthenticationSession(value, DEADLINE))
          .as(value)
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("Not a session to authenticate a card");
    }
  }

  /** Quem a lê num log poderia falar com o provedor em nome da conta. */
  @Test
  void theTextDoesNotRevealIt() {
    assertThat(new CardAuthenticationSession("sessao-sintetica", DEADLINE))
        .hasToString("CardAuthenticationSession[redacted, expiresAt=2027-01-02T15:00:00Z]");
  }
}
