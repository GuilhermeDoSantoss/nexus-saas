package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * Result of a successful tenant resolution: the context to run in and the role the identity holds
 * in that organization.
 *
 * <p>Produced only by the tenant access resolver, after it confirmed an active membership in an
 * active organization; the {@link TenantContext} inside it cannot be built anywhere else (an
 * architecture rule enforces it). The role is the one stored on that membership at resolution time.
 *
 * <p>It is a value of one request. It is never stored in the session, a cache or a static field,
 * and a later request resolves again, so a revoked membership or a changed role takes effect on
 * that request.
 *
 * <p>What it does not prove: that the operation is allowed. The use case asks the permission matrix
 * ({@code ACC-01}) whether {@link #role()} may perform it, and Row-Level Security still limits
 * every statement to {@link TenantContext#tenantId()}.
 *
 * @param context tenant and identity to bind to the tenant transaction
 * @param role role of the identity in that tenant
 */
public record TenantAccess(TenantContext context, TenantRole role) {

  /**
   * Rejects an incomplete result.
   *
   * @throws NullPointerException if any component is null
   */
  public TenantAccess {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(role, "role");
  }
}
