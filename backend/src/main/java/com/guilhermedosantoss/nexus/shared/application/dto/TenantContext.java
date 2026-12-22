package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Who acts on which tenant: the immutable pair that accompanies the input of every tenant-scoped
 * use case and names the tenant of every tenant-scoped transaction.
 *
 * <p>It travels as an explicit value. Nothing reads the tenant from the thread, from a request
 * attribute or from a static holder, so asynchronous work cannot inherit a tenant by accident: it
 * must be handed one.
 *
 * <p><strong>Who may create it.</strong> Production code builds a context in exactly one place, the
 * tenant access resolver of the {@code access} module, after it has checked the route tenant
 * against the active membership of the authenticated principal and the state of the organization.
 * An architecture rule rejects any other construction site. A tenant identifier sent by a client is
 * only a request until that check has passed.
 *
 * <p><strong>What it does not prove.</strong> Holding a context means the membership check
 * happened; it does not mean the action is allowed. Each use case still authorizes the specific
 * operation against the permission matrix before opening its transaction. The role of the member is
 * not part of this record: the resolver returns it next to the context, in {@link TenantAccess}, so
 * that persistence code, which only needs the tenant, never sees an authorization input.
 *
 * @param tenantId tenant whose data the operation may read and write
 * @param identityId identity on whose behalf the operation runs
 */
public record TenantContext(TenantId tenantId, IdentityId identityId) {

  /**
   * Rejects an incomplete context.
   *
   * @throws NullPointerException if any component is null
   */
  public TenantContext {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(identityId, "identityId");
  }
}
