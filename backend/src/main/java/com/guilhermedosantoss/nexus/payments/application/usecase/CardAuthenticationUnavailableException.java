package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O provedor não abriu a autenticação de um cartão ({@code PAY-09}). Nada foi cobrado nem gravado,
 * então pedir outra é seguro, e os meios que não a exigem continuam funcionando.
 */
public final class CardAuthenticationUnavailableException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.card_authentication_unavailable");

  public CardAuthenticationUnavailableException() {
    super(
        CODE,
        ErrorCategory.DEPENDENCY_UNAVAILABLE,
        "The provider cannot authenticate a card right now. Nothing was charged.");
  }
}
