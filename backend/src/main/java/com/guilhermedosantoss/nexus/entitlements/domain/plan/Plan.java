package com.guilhermedosantoss.nexus.entitlements.domain.plan;

import java.util.Objects;
import java.util.Optional;

/**
 * Um plano do catálogo, como o banco o guarda.
 *
 * <p>Invariantes: o limite de projetos ativos é positivo, e um plano exige pagamento exatamente
 * quando tem as condições de um. Os valores nunca são escolhidos pelo código: uma instância só é
 * restaurada do catálogo. É por isso que um cliente nunca pode definir o limite, o preço ou o
 * período da própria organização: nada fora do catálogo produz um {@code Plan}.
 *
 * @param code qual plano
 * @param activeProjectLimit quantos projetos podem estar ativos ao mesmo tempo
 * @param paidTerms o preço e o período de um pagamento, ou vazio num plano que não custa nada
 */
public record Plan(PlanCode code, int activeProjectLimit, Optional<PaidTerms> paidTerms) {

  public Plan {
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(paidTerms, "paidTerms");
    if (activeProjectLimit <= 0) {
      throw new IllegalArgumentException("A plan must allow at least one active project: " + code);
    }
  }

  /** Se o plano só é ativado por um pagamento confirmado. */
  public boolean requiresPayment() {
    return paidTerms.isPresent();
  }

  /**
   * Confere que este plano pode ser dado a uma organização nova sem pagamento nenhum.
   *
   * <p>A criação de uma organização nunca cobra ninguém. Se o catálogo um dia dissesse que o plano
   * inicial exige pagamento, começá-lo daria de graça, em silêncio, um plano pago; por isso a
   * conferência recusa por segurança.
   *
   * @throws IllegalStateException se o plano exige pagamento
   */
  public Plan requireStartableWithoutPayment() {
    if (requiresPayment()) {
      throw new IllegalStateException(
          "The starting plan must not require a payment, but the catalog says " + code + " does");
    }
    return this;
  }
}
