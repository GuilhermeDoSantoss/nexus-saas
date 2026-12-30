package com.guilhermedosantoss.architecturefixture.compliant.entitlements.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.usecase.SystemTenantAccess;

/** The routine of this module, which works in an organization for nobody. */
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
