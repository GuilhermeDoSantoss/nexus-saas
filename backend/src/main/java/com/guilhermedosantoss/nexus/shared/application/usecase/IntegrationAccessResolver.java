package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Decides whether a service principal may act in the organization an integration request names
 * ({@code IAM-05}). The machine counterpart of {@link TenantAccessResolver}.
 *
 * <p>The organization of the route is only a request. It becomes an {@link IntegrationAccess} only
 * after the implementation has confirmed, in the database and at the moment of the call, that the
 * principal holds an active link to that organization and that the organization is active. A claim
 * of the token that names a tenant is never evidence and is never read.
 *
 * <p><strong>Outcomes</strong>
 *
 * <ul>
 *   <li>active link to an active organization: the access;
 *   <li>no link, a revoked link, a link to another organization, or an organization that does not
 *       exist: {@link TenantNotFoundException}, one answer for all, so a principal cannot learn
 *       which organization it belongs to by probing;
 *   <li>active link to a suspended organization: {@link TenantSuspendedException};
 *   <li>the store does not answer: its failure propagates unchanged.
 * </ul>
 *
 * <p>The contract lives in the shared kernel so that integration controllers of every module can
 * declare it; the only implementation is in {@code access}.
 */
public interface IntegrationAccessResolver {

  /**
   * Resolves the organization {@code requestedTenant} for {@code principal}.
   *
   * @throws TenantNotFoundException if the principal has no active link to the organization
   * @throws TenantSuspendedException if it has one but the organization is suspended
   * @throws NullPointerException if an argument is null
   */
  IntegrationAccess resolve(ServicePrincipal principal, TenantId requestedTenant);
}
