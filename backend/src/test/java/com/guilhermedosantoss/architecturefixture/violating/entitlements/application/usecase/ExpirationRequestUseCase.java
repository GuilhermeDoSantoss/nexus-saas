package com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;
import com.guilhermedosantoss.architecturefixture.violating.shared.application.usecase.SystemTenantAccess;

/** Violação: fica ao lado da rotina do módulo e responde a uma requisição. */
public final class ExpirationRequestUseCase {

  private final SystemTenantAccess access;

  public ExpirationRequestUseCase(SystemTenantAccess access) {
    this.access = access;
  }

  public TenantContext open(String tenantIdOfTheRequest) {
    return access.contextOf(tenantIdOfTheRequest);
  }
}
