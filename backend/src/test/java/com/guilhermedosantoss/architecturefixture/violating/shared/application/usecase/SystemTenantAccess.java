package com.guilhermedosantoss.architecturefixture.violating.shared.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;

/** Stand-in for the shared contract, so the rule about who may use it can be tested. */
public interface SystemTenantAccess {

  TenantContext contextOf(String tenantId);
}
