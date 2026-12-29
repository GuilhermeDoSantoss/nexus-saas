package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.EffectivePlan;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/**
 * Default {@link IsPaidPlanInForceUseCase}. Same reading and same rule as the plan page and the
 * project quota ({@link EffectivePlan}), so the three can never disagree about which plan applies.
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
