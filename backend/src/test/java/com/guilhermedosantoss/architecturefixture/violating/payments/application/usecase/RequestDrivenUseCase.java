package com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;
import com.guilhermedosantoss.architecturefixture.violating.shared.application.usecase.SystemTenantAccess;

/**
 * Violação: um caso de uso que responde a uma requisição, no módulo que tem a rotina, usa o
 * contexto da rotina no lugar do de quem pediu.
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
