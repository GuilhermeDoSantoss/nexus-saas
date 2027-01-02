package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** O que a página recebe para autenticar um cartão (PAY-09). */
class CardAuthenticationResponseTest {

  private static final Instant DEADLINE = Instant.parse("2027-01-02T15:00:00Z");

  /** A página precisa da sessão inteira; quem imprime a resposta não pode levá-la junto. */
  @Test
  void theSessionGoesToThePageAndNotToWhoPrintsTheResponse() {
    CardAuthenticationResponse response =
        CardAuthenticationResponse.of(new CardAuthenticationSession("sessao-sintetica", DEADLINE));

    assertThat(response.session()).isEqualTo("sessao-sintetica");
    assertThat(response.expiresAt()).isEqualTo(DEADLINE);
    assertThat(response)
        .hasToString("CardAuthenticationResponse[redacted, expiresAt=2027-01-02T15:00:00Z]");
  }
}
