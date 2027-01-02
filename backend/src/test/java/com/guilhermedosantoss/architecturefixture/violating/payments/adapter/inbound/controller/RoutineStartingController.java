package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase.ReconcilePaymentUseCase;

/**
 * Violação: nunca vê o contexto sem pessoa e, mesmo assim, age na organização que o cliente nomeou,
 * porque a rotina obtém esse contexto por ele.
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
