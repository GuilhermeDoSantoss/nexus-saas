package com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.usecase.SystemTenantAccess;

/** The only kind of code that works in an organization for nobody. */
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
