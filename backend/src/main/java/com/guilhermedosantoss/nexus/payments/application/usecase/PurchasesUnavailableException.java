package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Este ambiente subiu sem um provedor de pagamento, que é o padrão: uma instalação só vende depois
 * de alguém configurar como. É recusado antes de gravar qualquer coisa, então repetir a requisição
 * mais tarde é seguro. Respondida como {@code 503}; o resto da plataforma funciona.
 */
public final class PurchasesUnavailableException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.purchases_unavailable");

  public PurchasesUnavailableException() {
    super(
        CODE,
        ErrorCategory.DEPENDENCY_UNAVAILABLE,
        "Purchases are not available in this environment. This request charged nothing.");
  }
}
