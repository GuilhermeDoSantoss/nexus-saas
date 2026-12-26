package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * What assigning and unassigning a project member share (PRJ-05): the refusal before any
 * transaction, the locks and re-checks inside it, and the audit record.
 *
 * <p><b>Inside the transaction, in the global lock order of ADR-006</b> ({@code projects}, then
 * {@code memberships}, then the writes to {@code tasks} and {@code project_members}; a removal
 * writes tasks first because the foreign key requires it, the exception ADR-006 records):
 *
 * <ol>
 *   <li>the project row, {@code FOR UPDATE}, with the caller's assignment: every change of a
 *       project's members is serialized on it, so two administrators never interleave;
 *   <li>the caller's and the target's memberships together, {@code FOR SHARE}, in identity order:
 *       neither can be revoked or change role until commit, and a removal from the organization
 *       already in progress is waited for and its result read;
 *   <li>the permission matrix again with the locked role: a caller who no longer reads the project
 *       gets {@code 404}, one who reads it but may not manage its members gets {@code 403}, a
 *       caller whose membership ended gets {@code 404 tenant.not_found};
 *   <li>an archived project refuses ({@code 409}).
 * </ol>
 *
 * <p>Only then may the caller write {@code project_members}. A membership ended concurrently can
 * therefore never keep an assignment: either its removal commits first and the target is no longer
 * active here, or this transaction commits first and the removal, which waits for the share lock,
 * deletes what was just recorded.
 */
final class ProjectMemberAdministration {

  private final PermissionGuard guard;
  private final ProjectRevisions revisions;
  private final LockMemberPairUseCase memberPair;
  private final ProjectChangeAuthority authority;
  private final RecordAuditEventUseCase audit;

  ProjectMemberAdministration(
      PermissionGuard guard,
      ProjectRevisions revisions,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.revisions = Objects.requireNonNull(revisions, "revisions");
    this.memberPair = Objects.requireNonNull(memberPair, "memberPair");
    this.authority = new ProjectChangeAuthority(guard, membershipRole);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  /**
   * Before any connection: MEMBER and VIEWER manage no project's members, assigned or not; refused
   * with {@code 403}, the same answer for any identifier.
   */
  void requireRoleMayEverManage(ProjectMemberCommand command) {
    guard.require(command.access(), Permission.PROJECT_MANAGE_MEMBERS, ResourceFacts.project(true));
  }

  /**
   * Steps 1 to 4 above. Must run inside the read-write tenant transaction of the command.
   *
   * @return whether the target holds an active membership now (locked until commit)
   */
  boolean lockAndRecheck(ProjectMemberCommand command) {
    TenantContext context = command.access().context();
    LockedProject locked =
        revisions
            .lockForChange(context.tenantId(), command.projectId(), context.identityId())
            .orElseThrow(ProjectNotFoundException::new);
    LockedMemberPair roles = memberPair.execute(new MemberPairQuery(context, command.member()));
    authority.requireAllowed(
        roles.caller(), locked.changerAssigned(), Permission.PROJECT_MANAGE_MEMBERS);
    locked.project().requireActive();
    return roles.other().isPresent();
  }

  void record(TenantContext context, AuditAction action, ProjectId project, IdentityId member) {
    audit.execute(new AuditRecord(context, action, resourceId(project, member)));
  }

  // The pair names the assignment, which has no identifier of its own: the catalog's UUID_PAIR
  // shape (AuditAction.IdentifierFormat), 73 characters of the 128 the column allows.
  static String resourceId(ProjectId project, IdentityId member) {
    return project + ":" + member;
  }
}
