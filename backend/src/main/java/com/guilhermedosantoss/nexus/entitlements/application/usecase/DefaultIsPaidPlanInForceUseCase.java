package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.EffectivePlan;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/**
 * O {@link IsPaidPlanInForceUseCase} padrão. A leitura e a regra são as da página do plano e da
 * quota de projetos ({@link EffectivePlan}), então os três nunca podem discordar sobre qual plano
 * vale.
 */
public final class DefaultIsPaidPlanInForceUseCase implements IsPaidPlanInForceUseCase {

  private final PlanUsageReader reader;

  public DefaultIsPaidPlanInForceUseCase(PlanUsageReader reader) {
    this.reader = Objects.requireNonNull(reader, "reader");
  }

  @Override
  public Boolean execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    PlanUsageReader.Reading reading =
        reader
            .read(context.tenantId())
            .orElseThrow(() -> new IllegalStateException("The organization has no usage counter"));
    return EffectivePlan.at(reading.periods(), reading.readAt()).plan() != PlanCode.FREE;
  }
}
