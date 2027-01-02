package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A compra é nova, por cartão, e veio sem ele ({@code PAY-08}). É recusada antes de qualquer coisa
 * ser gravada: um pagamento que o provedor nunca aceitaria só ocuparia o lugar do próximo. A que já
 * existe é respondida sem cartão.
 */
public final class CardRequiredException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.card_required");

  public CardRequiredException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "This payment method needs a card encrypted by the page. This request charged nothing.");
  }
}
