package com.guilhermedosantoss.nexus.entitlements.domain.quota;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import java.time.Instant;
import java.util.Objects;

/**
 * Um período de um plano para uma organização, com o limite que o catálogo dá a esse plano.
 *
 * <p>O FREE de base não tem fim; um período PRO tem, e só existe depois de um pagamento confirmado
 * (ENT-01, PAY). {@code suspended} é a situação da GOV-15 que retira um benefício PRO depois de um
 * estorno confirmado; o vencimento não é uma situação, ele decorre de {@code endsAt}.
 *
 * @param plan o plano do período
 * @param suspended se o período está SUSPENDED
 * @param startsAt primeiro instante que o período cobre
 * @param endsAt primeiro instante que ele não cobre mais, ou {@code null} quando não tem fim
 * @param activeProjectLimit o limite de projetos ativos que o catálogo dá a {@code plan}
 */
public record PlanPeriod(
    PlanCode plan, boolean suspended, Instant startsAt, Instant endsAt, int activeProjectLimit) {

  public PlanPeriod {
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(startsAt, "startsAt");
    if (endsAt != null && !endsAt.isAfter(startsAt)) {
      throw new IllegalArgumentException("A period must end after it starts");
    }
    if (activeProjectLimit <= 0) {
      throw new IllegalArgumentException("A plan must allow at least one active project");
    }
  }

  /** Se o período está em vigor em {@code instant}: não suspenso e cobrindo-o. */
  boolean inForceAt(Instant instant) {
    return !suspended && !startsAt.isAfter(instant) && (endsAt == null || endsAt.isAfter(instant));
  }
}
