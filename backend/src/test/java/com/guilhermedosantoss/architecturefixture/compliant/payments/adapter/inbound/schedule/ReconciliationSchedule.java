package com.guilhermedosantoss.architecturefixture.compliant.payments.adapter.inbound.schedule;

import com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase.ReconcilePaymentUseCase;

/** O que inicia a rotina: um relógio, e nunca uma requisição. */
public final class ReconciliationSchedule {

  private final ReconcilePaymentUseCase reconcilePayment;

  public ReconciliationSchedule(ReconcilePaymentUseCase reconcilePayment) {
    this.reconcilePayment = reconcilePayment;
  }

  public void round(String tenantIdFoundByThePlatform) {
    reconcilePayment.execute(tenantIdFoundByThePlatform);
  }
}
