package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A service principal (an integration token) reached a route made for people, one that needs a
 * {@code TenantAccess}: a member with a role.
 *
 * <p>A service principal is never a member and never has a role. It acts for an organization only
 * through its own link ({@code IAM-05}, ADR-016), on integration routes that declare an {@code
 * IntegrationAccess}. On a route for people it is denied whatever its scopes, its link and the
 * organization it names; the answer does not depend on the organization, so it reveals nothing
 * about it. The code keeps its published name.
 */
final class ServicePrincipalNotLinkedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Published in the error catalogue. */
  static final ErrorCode CODE = ErrorCode.of("tenant.service_principal_not_linked");

  ServicePrincipalNotLinkedException() {
    super(
        CODE,
        ErrorCategory.ACCESS_DENIED,
        "This route is for people; integrations act through the integration API.");
  }
}
