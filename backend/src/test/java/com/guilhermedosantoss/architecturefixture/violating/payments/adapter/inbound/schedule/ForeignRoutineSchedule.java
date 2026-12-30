package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.schedule;

import com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase.RecordPlanExpirationUseCase;

/** Violation: a clock, but of another module than the routine it starts. */
public final class ForeignRoutineSchedule {

  private final RecordPlanExpirationUseCase recordPlanExpiration;

  public ForeignRoutineSchedule(RecordPlanExpirationUseCase recordPlanExpiration) {
    this.recordPlanExpiration = recordPlanExpiration;
  }

  public void round(String tenantIdFoundByThePlatform) {
    recordPlanExpiration.execute(tenantIdFoundByThePlatform);
  }
}
