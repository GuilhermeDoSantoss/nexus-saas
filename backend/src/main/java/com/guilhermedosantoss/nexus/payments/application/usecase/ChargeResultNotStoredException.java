package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A cobrança foi pedida ao provedor, e não se confirmou que a resposta dele ficou gravada. O
 * pagamento continua aberto e impede outra cobrança, que é o lado seguro da dúvida.
 *
 * <p>Existe porque a resposta geral para um banco indisponível diz que nada foi alterado, e aqui
 * isso seria falso: pode existir uma cobrança, e um cartão pode ter sido debitado. A resposta geral
 * para uma gravação sem confirmação também não basta, porque o que está em jogo é dinheiro, e não
 * só um registro. Repetir a requisição com a mesma chave é seguro e mostra o pagamento. É
 * respondida como {@code 503}; a causa vai para o log com o identificador de correlação.
 */
public final class ChargeResultNotStoredException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.result_not_stored");

  public ChargeResultNotStoredException(RuntimeException cause) {
    super(
        CODE,
        ErrorCategory.DEPENDENCY_UNAVAILABLE,
        "The charge was requested, but it could not be confirmed that its result was stored. Repeat"
            + " the request with the same Idempotency-Key to see the payment.",
        cause);
  }
}
