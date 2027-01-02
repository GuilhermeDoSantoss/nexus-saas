package com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.usecase.SystemTenantAccess;

/** Uma mensagem do provedor não tem uma pessoa por trás, como uma rotina. */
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
