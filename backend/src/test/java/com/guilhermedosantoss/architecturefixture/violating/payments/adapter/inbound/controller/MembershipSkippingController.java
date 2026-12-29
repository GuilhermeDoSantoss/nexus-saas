package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.TenantContext;
import com.guilhermedosantoss.architecturefixture.violating.shared.application.usecase.SystemTenantAccess;

/**
 * Violation: the identifier sent by the client becomes a context without any membership check. The
 * module is the one with routines, and a controller is still not one of them.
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
