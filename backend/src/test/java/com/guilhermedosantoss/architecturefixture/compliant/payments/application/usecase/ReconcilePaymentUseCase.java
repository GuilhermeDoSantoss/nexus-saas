package com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase;

/** Uma rotina da plataforma, que trabalha na organização que lhe derem, seja qual for. */
public interface ReconcilePaymentUseCase {

  String execute(String tenantIdFoundByThePlatform);
}
