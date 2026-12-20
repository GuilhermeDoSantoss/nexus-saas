package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;

/** Violation: a business module builds a tenant context from a value it was handed. */
public final class TenantContextForgingUseCase {

  public TenantContext contextFor(String tenantIdSentByTheClient) {
    return new TenantContext(tenantIdSentByTheClient);
  }
}
