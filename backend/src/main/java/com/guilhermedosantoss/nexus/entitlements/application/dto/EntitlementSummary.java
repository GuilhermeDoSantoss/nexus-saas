package com.guilhermedosantoss.nexus.entitlements.application.dto;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * O plano em que uma organização está e quanto dele está em uso (ENT-05), num instante. Sem dados
 * financeiros: nem preço, nem pagamento, nem referência do provedor (decisão D3); as datas do
 * período são mostradas a todo membro porque dizem até quando os limites valem.
 *
 * @param plan o plano em vigor em {@code asOf}
 * @param periodStartsAt quando o período pago em vigor começou; vazio no FREE
 * @param periodEndsAt quando o período pago em vigor termina; vazio no FREE
 * @param activeProjectLimit o limite de projetos ativos do plano em vigor
 * @param activeProjects projetos ativos agora
 * @param slotsLeft quantos projetos ainda cabem; zero quando está cheio ou acima do limite
 * @param overLimit se a organização tem mais projetos ativos do que o plano permite, como depois de
 *     um período PRO que terminou (ADR-012): os projetos ficam, e a criação espera um arquivamento
 * @param asOf o instante do banco em que a resposta foi calculada
 */
public record EntitlementSummary(
    PlanCode plan,
    Optional<Instant> periodStartsAt,
    Optional<Instant> periodEndsAt,
    int activeProjectLimit,
    int activeProjects,
    int slotsLeft,
    boolean overLimit,
    Instant asOf) {

  public EntitlementSummary {
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(periodStartsAt, "periodStartsAt");
    Objects.requireNonNull(periodEndsAt, "periodEndsAt");
    Objects.requireNonNull(asOf, "asOf");
  }
}
