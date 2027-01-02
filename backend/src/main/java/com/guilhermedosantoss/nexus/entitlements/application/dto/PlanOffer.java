package com.guilhermedosantoss.nexus.entitlements.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Objects;

/**
 * Quanto o plano pago custa a uma organização neste momento, como diz o catálogo ({@code GOV-38}).
 *
 * <p>É assim que um preço chega ao módulo que o cobra: lido pelo servidor, dentro da transação que
 * registra a compra, e nunca tirado da requisição.
 *
 * @param price o valor de um pagamento
 * @param periodDays quantos dias um pagamento compra
 * @param offeredAt o instante do banco em que a oferta foi lida, para os prazos que a compra começa
 *     a contar
 */
public record PlanOffer(Money price, int periodDays, Instant offeredAt) {

  public PlanOffer {
    Objects.requireNonNull(price, "price");
    Objects.requireNonNull(offeredAt, "offeredAt");
  }
}
