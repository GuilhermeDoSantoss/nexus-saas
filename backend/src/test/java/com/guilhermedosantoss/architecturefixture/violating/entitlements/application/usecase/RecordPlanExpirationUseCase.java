package com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase;

/** Stand-in for the second routine of the platform, so that no rule looks only at the first. */
public interface RecordPlanExpirationUseCase {

  void execute(String tenantId);
}
