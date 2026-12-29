package com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase;

/** Stand-in for a routine of the platform, so the rule about who may start it can be tested. */
public interface ReconcilePaymentUseCase {

  void execute(String tenantId);
}
