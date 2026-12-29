package com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase;

/** A routine of the platform, which works in whatever organization it is given. */
public interface ReconcilePaymentUseCase {

  String execute(String tenantIdFoundByThePlatform);
}
