package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * A autenticação 3DS que a página vai conduzir ({@code PAY-09}).
 *
 * @param session o que ela entrega à biblioteca do provedor
 * @param expiresAt até quando vale, pelo relógio do provedor
 */
public record CardAuthenticationResponse(
    @Schema(
            description =
                "Entregue à biblioteca do provedor (`PagSeguro.setUp`) e a mais ninguém: com ela se"
                    + " autentica um cartão em nome desta instalação. Não a guarde no navegador")
        String session,
    @Schema(description = "Depois disso, abra outra") Instant expiresAt) {

  static CardAuthenticationResponse of(CardAuthenticationSession session) {
    return new CardAuthenticationResponse(session.value(), session.expiresAt());
  }

  /** Sem a sessão: a forma padrão de um record a escreveria onde a resposta fosse impressa. */
  @Override
  public String toString() {
    return "CardAuthenticationResponse[redacted, expiresAt=%s]".formatted(expiresAt);
  }
}
