package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O provedor foi consultado sobre a cobrança aberta por outro método e, depois disso, a compra não
 * pôde ser decidida, quase sempre porque o banco não respondeu a tempo.
 *
 * <p>Existe porque a resposta geral para um banco indisponível diz que nada foi alterado, e a
 * interface conta com isso para oferecer a repetição. Aqui seria falso: a consulta pode ter
 * confirmado o pagamento anterior e ativado o PRO, ou tê-lo encerrado. Se foi a confirmação da nova
 * compra que ficou sem resposta (R-19), ela pode até estar guardada, sem cobrança. O que se pode
 * afirmar é que esta requisição não cobrou nada. Repeti-la com a mesma chave é seguro e mostra o
 * estado atual. Respondida como {@code 503}; a causa vai para o log com o identificador de
 * correlação.
 */
public final class PurchaseNotDecidedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.purchase_not_decided");

  public PurchaseNotDecidedException(RuntimeException cause) {
    super(
        CODE,
        ErrorCategory.DEPENDENCY_UNAVAILABLE,
        "Nothing was charged by this request, but the open charge was checked and may have changed."
            + " Repeat the request with the same Idempotency-Key.",
        cause);
  }
}
