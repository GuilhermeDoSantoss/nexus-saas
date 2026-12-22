package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A service principal (an integration token) asked for an organization's context.
 *
 * <p>A service principal becomes a member of nothing: its link to one tenant is a registration of
 * its own ({@code IAM-05}), which does not exist yet. Until it does, every tenant-scoped operation
 * of an integration token is denied, whatever its scopes and whatever organization it names. The
 * answer does not depend on the organization, so it reveals nothing about it.
 */
final class ServicePrincipalNotLinkedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Published in the error catalogue. */
  static final ErrorCode CODE = ErrorCode.of("tenant.service_principal_not_linked");

  ServicePrincipalNotLinkedException() {
    super(CODE, ErrorCategory.ACCESS_DENIED, "This integration is not linked to an organization.");
  }
}
