package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.Revision;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link UpdateProjectUseCase}.
 *
 * <p><b>Order, and why.</b>
 *
 * <ol>
 *   <li>Before any connection: the permission matrix with the most favourable fact ({@code
 *       PROJECT_UPDATE} on an assigned project). A role that may change no project at all (MEMBER,
 *       VIEWER) is refused here with {@code 403}, the same answer for any identifier, so it reveals
 *       nothing. The fields sent are validated by the domain's value objects.
 *   <li>In one read-write tenant transaction, in the global lock order of ADR-006: the project row
 *       is locked, together with the caller's assignment fact; then the caller's membership is
 *       locked ({@link LockMembershipRoleUseCase}) and the matrix decides again with the role it
 *       has now. Revoked during the request: {@code 404 tenant.not_found}. Not allowed to read the
 *       project (a MANAGER not assigned to it): {@code 404 project.not_found}, as if it did not
 *       exist. Allowed to read but not to change: {@code 403}. Neither the role nor the assignment
 *       can change until this transaction ends.
 *   <li>An archived project refuses any change ({@code 409 project.archived}).
 *   <li>The precondition, only now, after the permission and the membership (RFC 9110 section
 *       13.2.1): absent or {@code *}: {@code 428}; invalid: {@code 400}; a version it does not
 *       accept: {@code 412}. An edit that changes nothing ends here: no version, no event.
 *   <li>The update compares the version just read and accepted ({@code where version = :read}); the
 *       database moves the version and the change time. This statement, not the read before it, is
 *       what guarantees no change is silently lost.
 *   <li>The audit event {@code project.updated}, last; it names the project, never the old or the
 *       new name or description. Any failure rolls the whole transaction back, the revision
 *       included.
 * </ol>
 *
 * <p>The plan's quota is never involved: revising a project does not change how many are active.
 */
public final class DefaultUpdateProjectUseCase implements UpdateProjectUseCase {

  static final String UPDATED_ACTION = "project.updated";
  static final String RESOURCE_TYPE = "project";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectRevisions revisions;
  private final LockMembershipRoleUseCase membershipRole;
  private final RecordAuditEventUseCase audit;

  public DefaultUpdateProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions revisions,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.revisions = Objects.requireNonNull(revisions, "revisions");
    this.membershipRole = Objects.requireNonNull(membershipRole, "membershipRole");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public ProjectDetails execute(UpdateProjectCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    guard.require(access, Permission.PROJECT_UPDATE, ResourceFacts.project(true));
    Optional<ProjectName> name = requestedName(command.name());
    FieldChange<ProjectDescription> description = requestedDescription(command.description());
    TenantContext context = access.context();
    return transactions.execute(
        context,
        () -> {
          LockedProject locked =
              revisions
                  .lockForChange(context.tenantId(), command.projectId(), context.identityId())
                  .orElseThrow(ProjectNotFoundException::new);
          requireStillAllowed(context, locked.changerAssigned());
          Project stored = locked.project();
          Optional<Project> revised =
              stored.revise(
                  name.orElse(stored.name()),
                  description.requested()
                      ? Optional.ofNullable(description.value())
                      : stored.description());
          command.condition().requireMatch(locked.version(), StaleProjectVersionException::new);
          if (revised.isEmpty()) {
            return details(stored, locked.version(), locked);
          }
          Revision revision =
              revisions
                  .revise(revised.get(), locked.version())
                  .orElseThrow(StaleProjectVersionException::new);
          audit.execute(
              new AuditRecord(context, UPDATED_ACTION, RESOURCE_TYPE, stored.id().toString()));
          return new ProjectDetails(
              stored.id(),
              revised.get().name().value(),
              revised.get().description().map(ProjectDescription::value),
              stored.status(),
              revision.version(),
              locked.createdAt(),
              revision.updatedAt());
        });
  }

  /**
   * The matrix again, with the role the membership has now (locked) and the assignment read under
   * the project's lock. Reading comes first: a project the caller may not read answers as absent,
   * even to a role that could change it if it were assigned.
   */
  private void requireStillAllowed(TenantContext context, boolean assigned) {
    TenantRole role = membershipRole.execute(context).orElseThrow(TenantNotFoundException::new);
    ResourceFacts facts = ResourceFacts.project(assigned);
    if (!guard.decideForRole(role, Permission.PROJECT_READ, facts).allowed()) {
      throw new ProjectNotFoundException();
    }
    if (!guard.decideForRole(role, Permission.PROJECT_UPDATE, facts).allowed()) {
      throw new PermissionDeniedException();
    }
  }

  // A name sent must be a valid name: null, blank or invalid all answer project.invalid_name.
  private static Optional<ProjectName> requestedName(FieldChange<String> change) {
    return change.requested() ? Optional.of(ProjectName.of(change.value())) : Optional.empty();
  }

  // A description sent replaces the stored one; null or blank removes it (a requested null), as at
  // creation, where a blank description is no description.
  private static FieldChange<ProjectDescription> requestedDescription(FieldChange<String> change) {
    return change.requested()
        ? FieldChange.to(ProjectDescription.of(change.value()).orElse(null))
        : FieldChange.keep();
  }

  private static ProjectDetails details(Project project, long version, LockedProject locked) {
    return new ProjectDetails(
        project.id(),
        project.name().value(),
        project.description().map(ProjectDescription::value),
        project.status(),
        version,
        locked.createdAt(),
        locked.updatedAt());
  }
}
