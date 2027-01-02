package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PayerDocument;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Um pedido para comprar um plano ({@code PAY-03}). Não tem preço, moeda nem período: quem pede
 * escolhe o que comprar e como pagar, e nunca quanto.
 *
 * @param access o acesso já resolvido de quem pede
 * @param idempotencyKey a chave desta tentativa, como veio; quem a valida é o caso de uso
 * @param plan o que comprar
 * @param method como é pago
 * @param payer o documento de quem paga: vai ao provedor e não é guardado
 */
public record CreatePaymentCommand(
    TenantAccess access,
    String idempotencyKey,
    PaidPlan plan,
    PaymentMethod method,
    PayerDocument payer) {

  public CreatePaymentCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(payer, "payer");
  }

  /**
   * A chave é o segredo do cliente para esta tentativa e nunca chega a uma linha de log; o
   * documento já se esconde sozinho.
   */
  @Override
  public String toString() {
    return "CreatePaymentCommand[access=%s, idempotencyKey=<redacted>, plan=%s, method=%s, payer=%s]"
        .formatted(access, plan, method, payer);
  }
}
