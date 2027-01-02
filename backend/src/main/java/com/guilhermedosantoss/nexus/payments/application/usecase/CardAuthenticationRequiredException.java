package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A compra é nova, por um meio que só é cobrado depois de o banco autenticar o portador do cartão
 * ({@code PAY-09}), e veio sem essa autenticação, ou com um texto que não é o identificador de uma.
 * Os dois são a mesma recusa porque quem recebe faz a mesma coisa: autentica de novo.
 */
public final class CardAuthenticationRequiredException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.card_authentication_required");

  public CardAuthenticationRequiredException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "This payment method needs the bank to authenticate the holder of the card first. This"
            + " request charged nothing.");
  }
}
