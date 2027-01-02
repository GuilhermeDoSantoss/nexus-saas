package com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.usecase.SystemTenantAccess;

/** O único tipo de código que trabalha numa organização sem ser por ninguém. */
public final class DefaultReconcilePaymentUseCase implements ReconcilePaymentUseCase {

  private final SystemTenantAccess access;

  public DefaultReconcilePaymentUseCase(SystemTenantAccess access) {
    this.access = access;
  }

  @Override
  public String execute(String tenantIdFoundByThePlatform) {
    return access.contextOf(tenantIdFoundByThePlatform).toString();
  }
}
