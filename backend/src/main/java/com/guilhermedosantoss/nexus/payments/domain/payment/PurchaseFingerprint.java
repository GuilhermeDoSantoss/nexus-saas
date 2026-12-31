package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import java.util.Objects;

/**
 * A forma canônica de um pedido para comprar um plano: o plano e o meio de pagamento, que é tudo o
 * que uma pessoa decide.
 *
 * <p><b>O que fica de fora, de propósito.</b> Os dados de quem paga (documento, nome, cartão
 * protegido): o hash de um documento pessoal é achado tentando todos, então guardar um seria
 * guardar o documento (ADR-007, seção 10). Repetir a mesma tentativa com um documento corrigido é,
 * portanto, o mesmo pedido, e recebe o pagamento que já existe; uma tentativa nova envia uma chave
 * nova. O preço também fica de fora: ele vem do catálogo, e um pedido repetido depois de o catálogo
 * mudar continua sendo o mesmo.
 *
 * <p>Mudar a forma muda o hash de todo pedido já gravado: um cliente que repetisse um deles ouviria
 * que reusou a chave.
 */
public final class PurchaseFingerprint {

  private static final String FORM = "payment.create:v1";

  private PurchaseFingerprint() {}

  /** A impressão de comprar este plano com este meio. */
  public static RequestFingerprint of(PaidPlan plan, PaymentMethod method) {
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
    return RequestFingerprint.of(FORM, plan.name(), method.name());
  }
}
