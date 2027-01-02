package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * O {@link SystemTenantAccess} padrão ({@code PAY-06}): não faz nada além de criar o contexto, e
 * existe para isso acontecer no módulo {@code access}, como com todo outro contexto, e poder ser
 * encontrado por quem procura os caminhos para dentro de uma organização.
 */
public final class DefaultSystemTenantAccess implements SystemTenantAccess {

  @Override
  public TenantContext contextOf(TenantId tenantId) {
    return new TenantContext(tenantId, Optional.empty());
  }
}
