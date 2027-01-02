package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository.LockedUsage;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.EffectivePlan;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuota;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/**
 * O {@link ReserveProjectSlotUseCase} padrão, com os passos da ADR-006 em ordem:
 *
 * <ol>
 *   <li>Travar e ler o contador de consumo. Todo passo seguinte roda com esse lock, então nenhuma
 *       outra reserva da organização pode se intercalar.
 *   <li>Ler os períodos de plano e decidir o plano em vigor no relógio do banco lido depois de
 *       obtido o lock (ENT-04): uma reserva que esperou até depois do fim de um período PRO decide
 *       sob o FREE, que é o plano em vigor quando ela de fato tem o contador.
 *   <li>Recusar quando o contador está no limite do plano ou acima dele.
 *   <li>Avançar o contador em um.
 * </ol>
 *
 * <p>Recusa por segurança: a falta do contador ou do FREE de base é um erro interno, nunca uma
 * criação sem limite.
 */
public final class DefaultReserveProjectSlotUseCase implements ReserveProjectSlotUseCase {

  private final ProjectQuotaRepository quota;

  public DefaultReserveProjectSlotUseCase(ProjectQuotaRepository quota) {
    this.quota = Objects.requireNonNull(quota, "quota");
  }

  @Override
  public void execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    LockedUsage counter =
        quota
            .lockUsage(context.tenantId())
            .orElseThrow(() -> new IllegalStateException("The organization has no usage counter"));
    PlanPeriod inForce =
        EffectivePlan.at(quota.planPeriods(context.tenantId()), counter.lockedAt());
    new ProjectQuota(counter.activeProjects(), inForce.activeProjectLimit())
        .requireRoomForOneMore();
    quota.addActiveProject(context.tenantId());
  }
}
