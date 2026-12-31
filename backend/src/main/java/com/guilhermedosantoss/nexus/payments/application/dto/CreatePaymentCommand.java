package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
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
 */
public record CreatePaymentCommand(
    TenantAccess access, String idempotencyKey, PaidPlan plan, PaymentMethod method) {

  public CreatePaymentCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
  }

  /** A chave é o segredo do cliente para esta tentativa; nunca chega a uma linha de log. */
  @Override
  public String toString() {
    return "CreatePaymentCommand[access=%s, idempotencyKey=<redacted>, plan=%s, method=%s]"
        .formatted(access, plan, method);
  }
}
