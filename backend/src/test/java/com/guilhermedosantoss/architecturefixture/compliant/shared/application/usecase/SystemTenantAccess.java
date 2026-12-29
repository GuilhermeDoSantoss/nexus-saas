package com.guilhermedosantoss.architecturefixture.compliant.shared.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.dto.TenantContext;

/** Gives a routine of the platform a context without a person. */
public interface SystemTenantAccess {

  TenantContext contextOf(String tenantId);
}
