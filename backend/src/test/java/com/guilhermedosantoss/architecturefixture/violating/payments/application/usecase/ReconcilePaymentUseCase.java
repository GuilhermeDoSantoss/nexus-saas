package com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase;

/**
 * Faz as vezes de uma rotina da plataforma, para a regra sobre quem pode iniciá-la poder ser
 * testada.
 */
public interface ReconcilePaymentUseCase {

  void execute(String tenantId);
}
