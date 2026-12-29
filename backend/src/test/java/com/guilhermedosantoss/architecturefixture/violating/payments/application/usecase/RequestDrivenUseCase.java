package com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;
import com.guilhermedosantoss.architecturefixture.violating.shared.application.usecase.SystemTenantAccess;

/**
 * Violation: a use case that answers a request, in the module that has the routine, takes the
 * context of the routine instead of the one of the person who asked.
 */
public final class RequestDrivenUseCase {

  private final SystemTenantAccess access;

  public RequestDrivenUseCase(SystemTenantAccess access) {
    this.access = access;
  }

  public TenantContext open(String tenantIdOfTheRequest) {
    return access.contextOf(tenantIdOfTheRequest);
  }
}
