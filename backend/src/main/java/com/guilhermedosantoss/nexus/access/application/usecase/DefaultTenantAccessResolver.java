package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * The tenant access resolver ({@code ISO-06}): the only place that turns a requested organization
 * into a {@link TenantContext}.
 *
 * <p>Order of the checks, each of which must pass:
 *
 * <ol>
 *   <li>The membership store is asked, at this moment, for an active membership of the principal in
 *       the requested organization. None: {@link TenantNotFoundException}, whatever the reason.
 *   <li>The membership must belong to the identity of the session. Issuer and subject resolve to
 *       one identity, and that identity is immutable, so a difference means the session and the
 *       store disagree (for example a session older than a restored database). No access is
 *       granted; the failure is reported as an unexpected error, because hiding it as "not found"
 *       would also hide the inconsistency.
 *   <li>The organization must be active. Suspended: {@link TenantSuspendedException}.
 * </ol>
 *
 * <p>Only then is the context built: the requested tenant, the identity of the session, and the
 * role stored on the membership. A failure of the store propagates unchanged and never produces a
 * context.
 *
 * <p>Why it reads membership through the {@code organizations} use case and not through a port of
 * its own: that use case already is the published, mockable boundary of the module that owns the
 * data. A port in this module would only forward to it.
 *
 * <p>Stateless and thread-safe. It keeps nothing between calls: no cache, no thread-bound value.
 */
public final class DefaultTenantAccessResolver implements TenantAccessResolver {

  private final FindActiveMembershipUseCase findActiveMembership;

  public DefaultTenantAccessResolver(FindActiveMembershipUseCase findActiveMembership) {
    this.findActiveMembership =
        Objects.requireNonNull(findActiveMembership, "findActiveMembership");
  }

  /**
   * @throws IllegalStateException if the stored identity of the principal differs from the identity
   *     of the session
   */
  @Override
  public TenantAccess resolve(AuthenticatedIdentity identity, TenantId requestedTenant) {
    Objects.requireNonNull(identity, "identity");
    Objects.requireNonNull(requestedTenant, "requestedTenant");

    ActiveMembership membership =
        findActiveMembership
            .execute(
                new ActiveMembershipQuery(identity.issuer(), identity.subject(), requestedTenant))
            .orElseThrow(TenantNotFoundException::new);

    if (!membership.identityId().equals(identity.identityId())) {
      throw new IllegalStateException("Stored identity of the principal differs from the session");
    }
    if (membership.organizationSuspended()) {
      throw new TenantSuspendedException();
    }
    return new TenantAccess(
        new TenantContext(requestedTenant, identity.identityId()), membership.role());
  }
}
