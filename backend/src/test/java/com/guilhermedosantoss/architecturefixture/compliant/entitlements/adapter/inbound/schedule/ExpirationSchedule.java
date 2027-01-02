package com.guilhermedosantoss.architecturefixture.compliant.entitlements.adapter.inbound.schedule;

import com.guilhermedosantoss.architecturefixture.compliant.entitlements.application.usecase.RecordPlanExpirationUseCase;

/** O relógio deste módulo inicia a rotina deste módulo. */
public final class ExpirationSchedule {

  private final RecordPlanExpirationUseCase recordPlanExpiration;

  public ExpirationSchedule(RecordPlanExpirationUseCase recordPlanExpiration) {
    this.recordPlanExpiration = recordPlanExpiration;
  }

  public void round(String tenantIdFoundByThePlatform) {
    recordPlanExpiration.execute(tenantIdFoundByThePlatform);
  }
}
