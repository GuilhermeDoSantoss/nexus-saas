package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Registro dos pagamentos confirmados que o provedor passou a negar ({@code
 * payment_contradictions}). Só acrescenta: uma contradição nunca é alterada nem apagada.
 *
 * <p>Existe para chamar uma pessoa e continuar chamando até ela responder. O pagamento e o plano
 * não mudam por causa disto: se o dinheiro saiu, quem registra é um operador (ADR-012).
 *
 * <p>Roda dentro de uma transação da organização do pagamento, a mesma que bloqueou o pagamento, e
 * falha fora dela.
 */
public interface PaymentContradictionLog {

  /** O que o provedor passou a mostrar no lugar do pagamento. */
  enum Answer {
    DECLINED,
    CANCELED
  }

  /**
   * Registra a contradição, a não ser que ela não acrescente nada: já existe uma do mesmo pagamento
   * esperando por uma pessoa, ou alguém já registrou que o dinheiro dele saiu, e então o provedor
   * só confirma o que se sabe. O dinheiro de um pagamento em duplicidade sai pelo tratamento da
   * divergência dele, e não por uma devolução.
   *
   * <p>Quem chama tem o pagamento bloqueado. É esse lock que impede duas respostas simultâneas de
   * registrarem a mesma contradição, e um operador de responder no meio do registro.
   *
   * @return se é nova. Só uma nova é auditada
   */
  boolean register(TenantId tenantId, PaymentId paymentId, Answer answer);
}
