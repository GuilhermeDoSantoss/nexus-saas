package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;
import com.guilhermedosantoss.architecturefixture.violating.shared.application.usecase.SystemTenantAccess;

/** Violation: a module without routines of its own enters an organization with nobody behind it. */
public final class ContextWithoutPersonUseCase {

  private final SystemTenantAccess access;

  public ContextWithoutPersonUseCase(SystemTenantAccess access) {
    this.access = access;
  }

  public TenantContext contextFor(String tenantId) {
    return access.contextOf(tenantId);
  }
}
