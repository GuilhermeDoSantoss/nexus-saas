package com.guilhermedosantoss.architecturefixture.compliant.payments.adapter.inbound.schedule;

import com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase.ReconcilePaymentUseCase;

/** What starts the routine: a clock, and never a request. */
public final class ReconciliationSchedule {

  private final ReconcilePaymentUseCase reconcilePayment;

  public ReconciliationSchedule(ReconcilePaymentUseCase reconcilePayment) {
    this.reconcilePayment = reconcilePayment;
  }

  public void round(String tenantIdFoundByThePlatform) {
    reconcilePayment.execute(tenantIdFoundByThePlatform);
  }
}
