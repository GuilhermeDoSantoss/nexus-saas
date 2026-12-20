package com.guilhermedosantoss.architecturefixture.compliant.access.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.dto.TenantContext;
import java.util.function.Function;

/** The access module is the only one allowed to create a tenant context, by call or reference. */
public final class TenantAccessResolver {

  public TenantContext resolve(String tenantIdOfTheRoute) {
    return new TenantContext(tenantIdOfTheRoute);
  }

  public Function<String, TenantContext> factory() {
    return TenantContext::new;
  }
}
