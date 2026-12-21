package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;
import java.util.function.Function;

/** Violation: the same forgery written as a constructor reference instead of a direct call. */
public final class TenantContextReferencingUseCase {

  public Function<String, TenantContext> contextFactory() {
    return TenantContext::new;
  }
}
