package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * Decides whether the member behind a resolved tenant access may perform an action ({@code
 * ACC-01}): the second of the three checks of ADR-005.
 *
 * <p>Position in a request: the tenant access resolver has already proved an active membership in
 * an active organization and produced a {@link TenantAccess}; this guard answers from the role in
 * that access and the permission matrix, deny-by-default; then the use case runs its business rules
 * in the tenant transaction, where Row-Level Security still limits every statement. The role is
 * always the one read from the membership for this request, never a value from the client.
 *
 * <p>The contract lives in the shared kernel so that use cases of every module can call it; the
 * only implementation is in {@code access}. It reads nothing from the database: the role is already
 * in the access, and the matrix is fixed in code.
 *
 * <p>What it does not decide: invariants that depend on other rows (never leave an organization
 * without an OWNER, a task's assignee must be a member of the project). Those belong to the use
 * case that changes the data, inside its transaction.
 */
public interface PermissionGuard {

  /**
   * The decision for {@code permission}, with the facts the caller verified about the resource. For
   * callers that answer a resource-scope denial differently, for example {@code 404} for a project
   * the member cannot see.
   *
   * @param access the resolved access of the member; never built from client input
   * @param permission the action
   * @param facts what the use case verified about the resource; {@link ResourceFacts#none()} when
   *     the action targets no particular resource
   * @return the decision, never {@code null}
   * @throws NullPointerException if an argument is null
   */
  AuthorizationDecision decide(TenantAccess access, Permission permission, ResourceFacts facts);

  /**
   * Proceeds only if {@link #decide} allows the action.
   *
   * @throws PermissionDeniedException for any denial, of the role or of the resource
   */
  default void require(TenantAccess access, Permission permission, ResourceFacts facts) {
    if (!decide(access, permission, facts).allowed()) {
      throw new PermissionDeniedException();
    }
  }

  /**
   * The decision the matrix gives to a member holding {@code role}, outside any request. Used to
   * re-check, at the moment it is exercised, an authority granted earlier by someone else: the
   * acceptance of an invitation asks whether its inviter may still grant the invited role ({@code
   * ACC-04}). Never a substitute for {@link #decide} on the caller's own access.
   */
  AuthorizationDecision decideForRole(TenantRole role, Permission permission, ResourceFacts facts);
}
