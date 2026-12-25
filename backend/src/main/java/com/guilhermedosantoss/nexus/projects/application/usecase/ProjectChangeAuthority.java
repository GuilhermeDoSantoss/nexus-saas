package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * The re-check every change of an existing project makes inside its transaction (PRJ-03, PRJ-04):
 * the caller's membership is locked and read again ({@code FOR SHARE}, through {@code
 * organizations}), and the permission matrix decides with the role it has now and the assignment
 * read under the project's lock.
 *
 * <p><b>Reading first.</b> A project the caller may not read answers as absent ({@code 404
 * project.not_found}), even to a role that could change it if it were assigned: the answer never
 * confirms that a hidden project exists. Only a caller who reads it learns that it may not change
 * it ({@code 403}). A membership revoked during the request answers {@code 404 tenant.not_found}.
 * Until the transaction ends, neither the role nor the assignment can change.
 *
 * <p>Called after the project row is locked, so the lock order of ADR-006 ({@code projects} before
 * {@code memberships}) holds.
 */
final class ProjectChangeAuthority {

  private final PermissionGuard guard;
  private final LockMembershipRoleUseCase membershipRole;

  ProjectChangeAuthority(PermissionGuard guard, LockMembershipRoleUseCase membershipRole) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.membershipRole = Objects.requireNonNull(membershipRole, "membershipRole");
  }

  /**
   * Proceeds only if the caller still reads the project and may still perform {@code change} on it.
   *
   * @param assigned whether the caller takes part in the project, read under the project's lock
   */
  void requireStillAllowed(TenantContext context, boolean assigned, Permission change) {
    requireAllowed(membershipRole.execute(context), assigned, change);
  }

  /**
   * The same decision with a role the caller already locked, for a change that locks more than the
   * caller's membership in one statement (PRJ-05).
   *
   * @param role the caller's role as locked; empty when its membership is revoked or gone
   */
  void requireAllowed(Optional<TenantRole> lockedRole, boolean assigned, Permission change) {
    TenantRole role = lockedRole.orElseThrow(TenantNotFoundException::new);
    ResourceFacts facts = ResourceFacts.project(assigned);
    if (!guard.decideForRole(role, Permission.PROJECT_READ, facts).allowed()) {
      throw new ProjectNotFoundException();
    }
    if (!guard.decideForRole(role, change, facts).allowed()) {
      throw new PermissionDeniedException();
    }
  }
}
