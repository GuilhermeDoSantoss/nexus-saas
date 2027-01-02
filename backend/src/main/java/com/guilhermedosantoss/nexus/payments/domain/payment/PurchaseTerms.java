package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.util.Objects;

/**
 * O que a organização está comprando, como o catálogo dizia quando a compra começou: qual plano,
 * por quanto e por quanto tempo.
 *
 * <p>É uma cópia, de propósito. Uma cobrança em aberto quando o catálogo muda mantém o preço
 * mostrado a quem o aceitou, e o período que ela compra. Os valores vêm do catálogo por meio de
 * {@code entitlements}, e nunca da requisição.
 *
 * @param plan o plano comprado
 * @param price o valor exato a receber, em real
 * @param periodDays quantos dias o pagamento compra, sempre positivo
 */
public record PurchaseTerms(PaidPlan plan, Money price, int periodDays) {

  public PurchaseTerms {
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(price, "price");
    if (!Money.BRL.equals(price.currency())) {
      throw new IllegalArgumentException("The product only charges in Brazilian real");
    }
    if (periodDays <= 0) {
      throw new IllegalArgumentException("A payment buys at least one day");
    }
  }
}
