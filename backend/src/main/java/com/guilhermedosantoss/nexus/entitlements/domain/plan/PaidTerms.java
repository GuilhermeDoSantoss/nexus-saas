package com.guilhermedosantoss.nexus.entitlements.domain.plan;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.util.Objects;

/**
 * Quanto custa um pagamento de um plano pago e quanto ele dura ({@code GOV-38}).
 *
 * <p>Um pagamento compra um período: não há renovação, parcela nem valor proporcional, então um
 * preço e um número de dias dizem tudo. Como o limite de um plano, os valores só são restaurados do
 * catálogo: é isso que faz ser o backend, e nunca o navegador, quem diz quanto é cobrado.
 *
 * @param price o valor de um pagamento
 * @param periodDays por quantos dias ele paga, sempre positivo
 */
public record PaidTerms(Money price, int periodDays) {

  public PaidTerms {
    Objects.requireNonNull(price, "price");
    if (periodDays <= 0) {
      throw new IllegalArgumentException("A payment buys at least one day");
    }
  }
}
