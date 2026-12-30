package com.guilhermedosantoss.architecturefixture.violating.entitlements.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase.RecordPlanExpirationUseCase;

/** Violation: a request starts the routine in whatever organization the client named. */
public final class ExpirationStartingController {

  private final RecordPlanExpirationUseCase recordPlanExpiration;

  public ExpirationStartingController(RecordPlanExpirationUseCase recordPlanExpiration) {
    this.recordPlanExpiration = recordPlanExpiration;
  }

  public void end(String tenantIdSentByTheClient) {
    recordPlanExpiration.execute(tenantIdSentByTheClient);
  }
}
