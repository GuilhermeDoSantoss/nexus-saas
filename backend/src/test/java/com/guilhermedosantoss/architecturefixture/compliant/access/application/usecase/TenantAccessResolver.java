package com.guilhermedosantoss.architecturefixture.compliant.access.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.dto.TenantContext;
import java.util.function.Function;

/**
 * O módulo de acesso é o único que pode criar um contexto de tenant, por chamada ou por referência.
 */
public final class TenantAccessResolver {

  public TenantContext resolve(String tenantIdOfTheRoute) {
    return new TenantContext(tenantIdOfTheRoute);
  }

  public Function<String, TenantContext> factory() {
    return TenantContext::new;
  }
}
