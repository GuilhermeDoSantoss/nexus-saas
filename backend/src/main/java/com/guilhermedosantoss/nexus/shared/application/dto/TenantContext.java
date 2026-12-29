package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Optional;

/**
 * Who acts on which tenant: the immutable pair that accompanies the input of every tenant-scoped
 * use case and names the tenant of every tenant-scoped transaction.
 *
 * <p>It travels as an explicit value. Nothing reads the tenant from the thread, from a request
 * attribute or from a static holder, so asynchronous work cannot inherit a tenant by accident: it
 * must be handed one.
 *
 * <p><strong>Who may create it.</strong> Production code builds a context only in the {@code
 * access} module, normally in the tenant access resolver, after it has checked the route tenant
 * against the active membership of the authenticated principal and the state of the organization.
 * The exceptions are contracts of their own, each with its reason. An architecture rule rejects any
 * other construction site. A tenant identifier sent by a client is only a request until that check
 * has passed.
 *
 * <p><strong>What it does not prove.</strong> Holding the context of a person means the membership
 * check happened; it does not mean the action is allowed. Each use case still authorizes the
 * specific operation against the permission matrix before opening its transaction. The role of the
 * member is not part of this record: the resolver returns it next to the context, in {@link
 * TenantAccess}, so that persistence code, which only needs the tenant, never sees an authorization
 * input.
 *
 * <p><strong>Work of the platform itself.</strong> A context may have no identity: that of a
 * routine nobody asked for, obtained through {@link
 * com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess}. It is not a
 * wildcard: code that needs to know who is acting fails with it.
 *
 * @param tenantId tenant whose data the operation may read and write
 * @param identity identity on whose behalf the operation runs; empty when it is nobody's
 */
public record TenantContext(TenantId tenantId, Optional<IdentityId> identity) {

  /**
   * Rejects an incomplete context.
   *
   * @throws NullPointerException if any component is null
   */
  public TenantContext {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(identity, "identity");
  }

  /** The context of somebody acting in an organization, which is the normal one. */
  public TenantContext(TenantId tenantId, IdentityId identityId) {
    this(tenantId, Optional.of(Objects.requireNonNull(identityId, "identityId")));
  }

  /**
   * Who is acting.
   *
   * @throws IllegalStateException if nobody is. Any value answered instead would record the work as
   *     somebody's
   */
  public IdentityId identityId() {
    return identity.orElseThrow(
        () -> new IllegalStateException("This work is of the platform, and not of a person"));
  }
}
