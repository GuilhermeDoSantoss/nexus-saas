package com.guilhermedosantoss.architecturefixture.compliant.entitlements.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.usecase.SystemTenantAccess;

/** A rotina deste módulo, que trabalha numa organização sem ser por ninguém. */
public final class DefaultRecordPlanExpirationUseCase implements RecordPlanExpirationUseCase {

  private final SystemTenantAccess access;

  public DefaultRecordPlanExpirationUseCase(SystemTenantAccess access) {
    this.access = access;
  }

  @Override
  public String execute(String tenantIdFoundByThePlatform) {
    return access.contextOf(tenantIdFoundByThePlatform).toString();
  }
}
