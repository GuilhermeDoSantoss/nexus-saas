package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * Default {@link SystemTenantAccess} ({@code PAY-06}): it does nothing but create the context, and
 * it exists so that this happens in the {@code access} module, like every other context, and can be
 * found by whoever looks for the ways into an organization.
 */
public final class DefaultSystemTenantAccess implements SystemTenantAccess {

  @Override
  public TenantContext contextOf(TenantId tenantId) {
    return new TenantContext(tenantId, Optional.empty());
  }
}
