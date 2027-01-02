package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.notification;

import com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase.ReconcilePaymentUseCase;

/**
 * Violação: é o adaptador de uma rotina e inicia outra. O provedor seria consultado enquanto quem
 * enviou a mensagem espera, tantas vezes quantas ela fosse enviada.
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
