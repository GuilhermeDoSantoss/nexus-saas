package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * The steps every change to a member shares ({@code ACC-02}), kept in one place so that the role
 * change and the removal cannot drift apart on what they verify.
 *
 * <p>The organization settings change ({@code ORG-03}) reuses {@link #lock} with the caller as
 * target: it needs only the re-validation of the caller, and taking it through the same statement
 * keeps a single lock discipline over membership rows, so an OWNER being demoted and the same OWNER
 * renaming the organization are serialized instead of racing.
 *
 * <p><b>Order of the checks, and why.</b>
 *
 * <ol>
 *   <li>Before the database: a role that can never perform the action (MANAGER, MEMBER, VIEWER) is
 *       refused with {@code 403}. Nothing is locked or read for them, and they cannot learn whether
 *       a person is a member by trying.
 *   <li>In the transaction, the lock: the rows of the actor, the target and every active OWNER,
 *       locked together ({@link MembershipRepository#lockForAdministration}).
 *   <li>The actor again, now from the locked row: a membership revoked meanwhile answers {@code
 *       404}, like the next request would; a role changed meanwhile is a conflict, because the
 *       request was authorized with a role the caller no longer has. From here on the role in the
 *       access is the role in the database, and stays so until commit.
 *   <li>The target: absent is {@code 404}. Its current role, read under the lock, is the fact the
 *       permission matrix receives, never a value from the request. The matrix itself is called by
 *       each use case, with the facts of its action.
 * </ol>
 */
final class MemberAdministration {

  private final PermissionGuard guard;
  private final MembershipRepository memberships;

  MemberAdministration(PermissionGuard guard, MembershipRepository memberships) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.memberships = Objects.requireNonNull(memberships, "memberships");
  }

  /**
   * Refuses, before any database access, a role that cannot perform {@code permission} on any
   * member. A role allowed only under a condition (ADMIN) passes here and is decided with the facts
   * read under the lock.
   *
   * @throws PermissionDeniedException if the role never allows the action
   */
  void requireRoleMayEverAct(TenantAccess access, Permission permission) {
    if (guard.decide(access, permission, ResourceFacts.none())
        == AuthorizationDecision.DENIED_FOR_ROLE) {
      throw new PermissionDeniedException();
    }
  }

  /**
   * Locks what a change to {@code target} depends on and re-validates the actor against the locked
   * row. Must run inside the read-write tenant transaction of {@code access}.
   *
   * @return the locked rows, with an active actor whose role is the one in {@code access}
   * @throws TenantNotFoundException if the actor's membership was revoked meanwhile
   * @throws MembershipChangedConcurrentlyException if the actor's role changed meanwhile
   * @throws MemberNotFoundException if {@code target} has no membership in the organization
   */
  Locked lock(TenantAccess access, IdentityId target) {
    LockedMemberships locked =
        memberships.lockForAdministration(
            access.context().tenantId(), access.context().identityId(), target);
    Membership actor =
        locked.actor().filter(Membership::grantsAccess).orElseThrow(TenantNotFoundException::new);
    if (MemberRoles.toTenantRole(actor.role()) != access.role()) {
      throw new MembershipChangedConcurrentlyException();
    }
    Membership member = locked.target().orElseThrow(MemberNotFoundException::new);
    return new Locked(locked, member);
  }

  /**
   * The locked rows and the target member.
   *
   * @param rows everything locked, including the active OWNERs
   * @param member the target's membership, as locked
   */
  record Locked(LockedMemberships rows, Membership member) {}
}
