package com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.usecase.SystemTenantAccess;

/** A message of the provider has no person behind it, like a routine. */
public final class DefaultReceivePaymentNotificationUseCase
    implements ReceivePaymentNotificationUseCase {

  private final SystemTenantAccess access;

  public DefaultReceivePaymentNotificationUseCase(SystemTenantAccess access) {
    this.access = access;
  }

  @Override
  public String execute(String charge) {
    return access
        .contextOf("the organization that the platform associated to " + charge)
        .toString();
  }
}
