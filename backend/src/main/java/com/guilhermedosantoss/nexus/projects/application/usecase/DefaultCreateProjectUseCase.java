package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRepository;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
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
 * Default {@link CreateProjectUseCase}.
 *
 * <p><b>Order, and why.</b>
 *
 * <ol>
 *   <li>Before any connection: the permission matrix for the role the request was resolved with,
 *       and the name and description rules. A MEMBER, a VIEWER or invalid input never touches the
 *       database.
 *   <li>In one read-write tenant transaction:
 *       <ol>
 *         <li>Take a quota slot ({@code entitlements}): the usage counter is locked for update, the
 *             plan in force decides the limit, and the counter advances, or the creation is refused
 *             with {@code 409}.
 *         <li>Lock the caller's membership against change ({@code organizations}) and decide again
 *             with the role it holds now: a member revoked or demoted while the request was in
 *             flight creates nothing ({@code 404} or {@code 403}), and cannot be changed until this
 *             transaction ends, so the decision holds at commit.
 *         <li>Insert the project and assign its creator to it (FR-PRJ-02: a MANAGER keeps access to
 *             the project they created, PRJ-02 reads it).
 *         <li>Record {@code project.created}, last. It names the project, never its name or text.
 *       </ol>
 * </ol>
 *
 * <p><b>Locks.</b> On existing rows: the organization's usage counter, then the caller's
 * membership, the order of ADR-006 ({@code usage} before {@code memberships}). The project and
 * assignment rows are new, so no other transaction can be waiting for them. Member administration
 * locks memberships and never the usage counter, so the two cannot wait for each other in a cycle.
 *
 * <p><b>Atomicity.</b> Any failure after the slot was taken (role re-check, insert, assignment,
 * audit) rolls the whole transaction back, the counter included: there is no reservation to
 * release, and none can be left behind.
 */
public final class DefaultCreateProjectUseCase implements CreateProjectUseCase {

  static final String CREATED_ACTION = "project.created";
  static final String RESOURCE_TYPE = "project";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ReserveProjectSlotUseCase quota;
  private final LockMembershipRoleUseCase membershipRole;
  private final ProjectRepository projects;
  private final RecordAuditEventUseCase audit;

  public DefaultCreateProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ReserveProjectSlotUseCase quota,
      LockMembershipRoleUseCase membershipRole,
      ProjectRepository projects,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.quota = Objects.requireNonNull(quota, "quota");
    this.membershipRole = Objects.requireNonNull(membershipRole, "membershipRole");
    this.projects = Objects.requireNonNull(projects, "projects");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public CreatedProject execute(CreateProjectCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    guard.require(access, Permission.PROJECT_CREATE, ResourceFacts.none());
    ProjectName name = ProjectName.of(command.name());
    Optional<ProjectDescription> description = ProjectDescription.of(command.description());
    TenantContext context = access.context();
    return transactions.execute(
        context,
        () -> {
          quota.execute(context);
          requireStillAllowed(context);
          Project project =
              Project.create(
                  context.tenantId(),
                  ProjectId.generate(),
                  name,
                  description,
                  context.identityId());
          ProjectRepository.Stored stored = projects.add(project);
          projects.assignMember(context.tenantId(), project.id(), context.identityId());
          audit.execute(
              new AuditRecord(context, CREATED_ACTION, RESOURCE_TYPE, project.id().toString()));
          return new CreatedProject(
              project.id(),
              project.name().value(),
              project.description().map(ProjectDescription::value),
              stored.status(),
              stored.version(),
              stored.createdAt());
        });
  }

  // The role the caller holds now, under a lock held until commit, asked to the matrix again.
  private void requireStillAllowed(TenantContext context) {
    TenantRole role = membershipRole.execute(context).orElseThrow(TenantNotFoundException::new);
    if (!guard.decideForRole(role, Permission.PROJECT_CREATE, ResourceFacts.none()).allowed()) {
      throw new PermissionDeniedException();
    }
  }
}
