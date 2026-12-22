package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Decides whether an authenticated identity may act in the organization a request names, and in
 * which context ({@code ISO-06}).
 *
 * <p>The organization named by the request (the route) is only a request for a context. It becomes
 * a {@link TenantAccess} only after the implementation has confirmed, in the database and at the
 * moment of the call, that the identity holds an active membership in that organization and that
 * the organization is active. Nothing else is evidence: not a header, a token claim, a slug, a
 * value the browser stored, or an organization resolved by an earlier request.
 *
 * <p>The contract lives in the shared kernel so that controllers and use cases of every module can
 * call it; the only implementation is in the {@code access} module, the only module allowed to
 * build a tenant context.
 *
 * <p><strong>Outcomes</strong>
 *
 * <ul>
 *   <li>active membership in an active organization: the context and the member's role;
 *   <li>no membership, a revoked membership, an organization that does not exist, or one that
 *       belongs to others: {@link TenantNotFoundException}, one answer for all, so a caller cannot
 *       learn whether an organization it does not belong to exists;
 *   <li>active membership in a suspended organization: {@link TenantSuspendedException};
 *   <li>the membership store does not answer: its failure propagates unchanged. It is never turned
 *       into a context, and never into "not found" either, so an outage is not mistaken for a lost
 *       membership.
 * </ul>
 *
 * <p><strong>Consistency.</strong> Each call reads the committed state of that moment; nothing is
 * cached. A revocation committed before a call is honoured by that call. One committed after the
 * call while the operation is still running does not interrupt it: the window lasts as long as the
 * request. An operation that cannot accept that window re-reads the membership inside its own
 * tenant transaction.
 */
public interface TenantAccessResolver {

  /**
   * Resolves the context of {@code identity} in {@code requestedTenant}.
   *
   * @param identity the authenticated person, from the server-side session
   * @param requestedTenant the organization named by the route; a request, not a proof
   * @return the context and the role, never {@code null}
   * @throws TenantNotFoundException if the identity has no active membership in the organization
   * @throws TenantSuspendedException if it has one but the organization is suspended
   * @throws NullPointerException if an argument is null
   */
  TenantAccess resolve(AuthenticatedIdentity identity, TenantId requestedTenant);
}
