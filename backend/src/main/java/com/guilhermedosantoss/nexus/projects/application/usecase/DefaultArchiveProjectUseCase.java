package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReleaseProjectSlotUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link ArchiveProjectUseCase}.
 *
 * <p><b>Order, and why.</b>
 *
 * <ol>
 *   <li>Before any connection: the permission matrix with the most favourable fact ({@code
 *       PROJECT_ARCHIVE} on an assigned project). MEMBER and VIEWER archive no project at all and
 *       are refused here with {@code 403}, the same answer for any identifier.
 *   <li>In one read-write tenant transaction, in the global lock order of ADR-006: the
 *       organization's usage counter ({@link LockProjectQuotaUseCase}), then the project row with
 *       the caller's assignment, then the caller's membership ({@link ProjectChangeAuthority}).
 *       Holding the counter from the start serializes archiving with creation in the same
 *       organization, so a creation at the plan's limit and an archive never see a half-done state.
 *   <li>The precondition, after the authorization (RFC 9110 section 13.2.1): absent or {@code *}:
 *       {@code 428}; invalid: {@code 400}; a version it does not accept: {@code 412}. The same
 *       evaluation as every other change ({@code API-04}): a client that archived, lost the answer
 *       and repeats with the old tag gets {@code 412}, reads the project and sees it archived.
 *   <li>An archived project ends here (UC-PRJ-06, A1): nothing is written, no slot is freed twice,
 *       no event is recorded.
 *   <li>The status is written with the version just read and accepted; the database stamps when and
 *       moves the version once.
 *   <li>Exactly one slot is returned ({@link ReleaseProjectSlotUseCase}); the counter never goes
 *       below zero.
 *   <li>The audit event {@code project.archived}, last. Any failure rolls the whole transaction
 *       back: the project stays active and the slot stays taken.
 * </ol>
 */
public final class DefaultArchiveProjectUseCase implements ArchiveProjectUseCase {

  static final String ARCHIVED_ACTION = "project.archived";
  static final String RESOURCE_TYPE = "project";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final LockProjectQuotaUseCase lockQuota;
  private final ReleaseProjectSlotUseCase releaseSlot;
  private final ProjectRevisions revisions;
  private final ProjectChangeAuthority authority;
  private final RecordAuditEventUseCase audit;

  public DefaultArchiveProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      LockProjectQuotaUseCase lockQuota,
      ReleaseProjectSlotUseCase releaseSlot,
      ProjectRevisions revisions,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.lockQuota = Objects.requireNonNull(lockQuota, "lockQuota");
    this.releaseSlot = Objects.requireNonNull(releaseSlot, "releaseSlot");
    this.revisions = Objects.requireNonNull(revisions, "revisions");
    this.authority = new ProjectChangeAuthority(guard, membershipRole);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public void execute(ArchiveProjectCommand command) {
    Objects.requireNonNull(command, "command");
    guard.require(command.access(), Permission.PROJECT_ARCHIVE, ResourceFacts.project(true));
    TenantContext context = command.access().context();
    transactions.execute(
        context,
        () -> {
          lockQuota.execute(context);
          LockedProject locked =
              revisions
                  .lockForChange(context.tenantId(), command.projectId(), context.identityId())
                  .orElseThrow(ProjectNotFoundException::new);
          authority.requireStillAllowed(
              context, locked.changerAssigned(), Permission.PROJECT_ARCHIVE);
          command.condition().requireMatch(locked.version(), StaleProjectVersionException::new);
          Optional<Project> archived = locked.project().archive();
          if (archived.isEmpty()) {
            return null;
          }
          revisions
              .archive(archived.get(), locked.version())
              .orElseThrow(StaleProjectVersionException::new);
          releaseSlot.execute(context);
          audit.execute(
              new AuditRecord(
                  context, ARCHIVED_ACTION, RESOURCE_TYPE, command.projectId().toString()));
          return null;
        });
  }
}
