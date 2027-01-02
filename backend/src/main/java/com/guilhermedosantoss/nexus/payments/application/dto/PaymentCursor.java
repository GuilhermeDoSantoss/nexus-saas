package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import java.time.Instant;
import java.util.Objects;

/**
 * Posição no histórico de pagamentos ({@code PAY-10}, {@code API-02}): a hora da criação e o
 * identificador do último pagamento da página anterior. Nenhum dos dois muda, então um pagamento
 * confirmado ou recusado entre duas páginas mantém o lugar dele.
 *
 * <p>É uma posição, e nunca uma permissão: quem pode ler é decidido de novo a cada página.
 *
 * @param createdAt a hora da criação do último pagamento mostrado, na precisão de microssegundos do
 *     banco
 * @param id o identificador do último pagamento mostrado
 */
public record PaymentCursor(Instant createdAt, PaymentId id) {

  public PaymentCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }
}
