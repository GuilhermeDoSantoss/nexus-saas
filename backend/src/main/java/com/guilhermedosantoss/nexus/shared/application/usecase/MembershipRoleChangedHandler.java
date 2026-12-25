package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * What the rest of the system does, in the same transaction, when a member's role changes ({@code
 * ACC-02}, TSK-03). {@code organizations} calls it right after storing the new role; {@code
 * projects} implements it by unassigning the member from its open tasks when the new role can no
 * longer hold tasks (a member demoted to VIEWER).
 *
 * <p>The contract lives in {@code shared} for the same reason as {@link MembershipEndedHandler}:
 * {@code projects} already depends on {@code organizations}, and the reverse would form a cycle. It
 * runs inside the caller's read-write tenant transaction, with the member's membership already
 * locked for update, and its writes roll back with the role change. A failure fails the change.
 */
public interface MembershipRoleChangedHandler {

  /**
   * Called once per effective role change, after the new role is stored and before the transaction
   * ends; never for a request that leaves the role as it was.
   *
   * @param context the organization and the identity changing the role (the audit actor)
   * @param member the identity whose role changed
   * @param previous the role it had
   * @param current the role it has now
   */
  void roleChanged(
      TenantContext context, IdentityId member, TenantRole previous, TenantRole current);
}
