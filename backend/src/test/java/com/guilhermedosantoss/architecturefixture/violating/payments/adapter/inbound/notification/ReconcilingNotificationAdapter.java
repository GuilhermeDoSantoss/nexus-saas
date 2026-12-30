package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.notification;

import com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase.ReconcilePaymentUseCase;

/**
 * Violation: it is the adapter of one routine and starts another. The provider would be asked while
 * the sender of the message waits, as many times as the message is sent.
 */
public final class ReconcilingNotificationAdapter {

  private final ReconcilePaymentUseCase reconcilePayment;

  public ReconcilingNotificationAdapter(ReconcilePaymentUseCase reconcilePayment) {
    this.reconcilePayment = reconcilePayment;
  }

  public void receive(String tenantIdOfTheCharge) {
    reconcilePayment.execute(tenantIdOfTheCharge);
  }
}
