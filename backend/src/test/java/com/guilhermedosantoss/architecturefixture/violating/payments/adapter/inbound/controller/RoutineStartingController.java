package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase.ReconcilePaymentUseCase;

/**
 * Violation: it never sees the context without a person, and still acts on whatever organization
 * the client named, because the routine obtains that context for it.
 */
public final class RoutineStartingController {

  private final ReconcilePaymentUseCase reconcilePayment;

  public RoutineStartingController(ReconcilePaymentUseCase reconcilePayment) {
    this.reconcilePayment = reconcilePayment;
  }

  public void check(String tenantIdSentByTheClient) {
    reconcilePayment.execute(tenantIdSentByTheClient);
  }
}
