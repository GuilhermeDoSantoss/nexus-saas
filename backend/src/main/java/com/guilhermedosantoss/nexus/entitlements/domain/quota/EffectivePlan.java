package com.guilhermedosantoss.nexus.entitlements.domain.quota;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * O plano em vigor de uma organização num instante (GOV-15, decidida em 2026-12-20): um período
 * pago que não esteja suspenso e cubra o instante; senão, o FREE de base. Quando períodos pagos se
 * sobrepõem, vale o que começou por último.
 *
 * <p>Recusa por segurança: uma organização sem o FREE de base é uma criação defeituosa, nunca "sem
 * limite". Só a decisão do plano em vigor mora aqui (ENT-02, ENT-04). Renovação e avisos de
 * vencimento não existem: um período PRO só vem de um pagamento confirmado, que o módulo {@code
 * payments} registra, e termina na própria data, sem renovação (GOV-14).
 */
public final class EffectivePlan {

  private EffectivePlan() {}

  /**
   * O período cujo plano vale em {@code instant}.
   *
   * @param periods todos os períodos da organização, em qualquer ordem
   * @param instant o instante da decisão, do relógio do banco na transação
   * @throws IllegalStateException se a organização não tem o FREE de base
   */
  public static PlanPeriod at(List<PlanPeriod> periods, Instant instant) {
    Objects.requireNonNull(periods, "periods");
    Objects.requireNonNull(instant, "instant");
    return periods.stream()
        .filter(period -> period.plan() != PlanCode.FREE && period.inForceAt(instant))
        .max(Comparator.comparing(PlanPeriod::startsAt))
        .or(() -> periods.stream().filter(period -> period.plan() == PlanCode.FREE).findFirst())
        .orElseThrow(
            () -> new IllegalStateException("The organization has no FREE baseline period"));
  }
}
