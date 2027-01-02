package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;
import com.guilhermedosantoss.architecturefixture.violating.shared.application.usecase.SystemTenantAccess;

/**
 * Violação: o identificador enviado pelo cliente vira um contexto sem conferência de membership. O
 * módulo é o que tem rotinas, e mesmo assim um controller não é uma delas.
 */
public final class MembershipSkippingController {

  private final SystemTenantAccess access;

  public MembershipSkippingController(SystemTenantAccess access) {
    this.access = access;
  }

  public TenantContext open(String tenantIdSentByTheClient) {
    return access.contextOf(tenantIdSentByTheClient);
  }
}
