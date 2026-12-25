package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;

/**
 * What the rest of the system does, in the same transaction, when a member leaves an organization
 * ({@code ACC-02}, GOV-05 Q6). {@code organizations} calls it right after revoking the membership;
 * {@code projects} implements it by removing every project assignment of the member, so a
 * membership reactivated later by a new invitation ({@code ACC-04}) starts with no project access
 * at all.
 *
 * <p>The contract lives in {@code shared} because {@code projects} already depends on {@code
 * organizations}: the reverse dependency would form a cycle. It runs inside the caller's read-write
 * tenant transaction, with the departing membership already locked for update, and its writes roll
 * back with the removal. A failure fails the removal.
 */
public interface MembershipEndedHandler {

  /**
   * Called once per revoked membership, after the revocation is stored and before the transaction
   * ends.
   *
   * @param context the organization and the identity performing the removal (the audit actor)
   * @param member the identity whose membership ended
   */
  void membershipEnded(TenantContext context, IdentityId member);
}
