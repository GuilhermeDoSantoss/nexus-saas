package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore.StoredTask;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link CreateTaskUseCase}.
 *
 * <p><b>Order, and why.</b>
 *
 * <ol>
 *   <li>Before any connection: the permission matrix with the most favourable fact ({@code
 *       TASK_CREATE} in a project the caller is assigned to). MEMBER and VIEWER create no task
 *       anywhere and are refused here with {@code 403}. Title and description are validated by the
 *       domain ({@code 400}).
 *   <li>In one read-write tenant transaction, in the lock order of ADR-006 ({@code projects →
 *       memberships → tasks}): the project {@code FOR SHARE} with the caller's assignment, so it
 *       cannot be archived until commit while other tasks of it are still written concurrently;
 *       then the caller's and the assignee's memberships together {@code FOR SHARE}.
 *   <li>The matrix again with the locked role: a caller who does not read the project gets {@code
 *       404}, one who reads it but may not create tasks {@code 403}, one whose membership ended
 *       {@code 404 tenant.not_found}.
 *   <li>An archived project refuses ({@code 409}).
 *   <li>The assignee, if any, must be eligible ({@link TaskAssigneeEligibility}): an active
 *       membership and a participation in the project ({@code 422 task.assignee_not_participant}),
 *       and a role that may hold tasks ({@code 422 task.assignee_not_eligible} for a VIEWER,
 *       TSK-03); the database checks the participation again ({@code tasks_assignee_fkey}).
 *   <li>The task is inserted, born {@code TODO} at version 0, and {@code task.created} is recorded,
 *       last. Any failure rolls the whole transaction back.
 * </ol>
 */
public final class DefaultCreateTaskUseCase implements CreateTaskUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectRevisions projects;
  private final TaskAssigneeEligibility eligibility;
  private final TaskStore tasks;
  private final LockMemberPairUseCase memberPair;
  private final ProjectChangeAuthority authority;
  private final RecordAuditEventUseCase audit;

  public DefaultCreateTaskUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions projects,
      ProjectAssignments assignments,
      TaskStore tasks,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.projects = Objects.requireNonNull(projects, "projects");
    this.eligibility = new TaskAssigneeEligibility(guard, assignments);
    this.tasks = Objects.requireNonNull(tasks, "tasks");
    this.memberPair = Objects.requireNonNull(memberPair, "memberPair");
    this.authority = new ProjectChangeAuthority(guard, membershipRole);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public TaskDetails execute(CreateTaskCommand command) {
    Objects.requireNonNull(command, "command");
    guard.require(command.access(), Permission.TASK_CREATE, ResourceFacts.task(true, false));
    TaskTitle title = TaskTitle.of(command.title());
    Optional<TaskDescription> description = TaskDescription.of(command.description());
    TenantContext context = command.access().context();
    IdentityId caller = context.identityId();
    return transactions.execute(
        context,
        () -> {
          LockedProject locked =
              projects
                  .lockAgainstArchive(context.tenantId(), command.projectId(), caller)
                  .orElseThrow(ProjectNotFoundException::new);
          LockedMemberPair roles =
              memberPair.execute(new MemberPairQuery(context, command.assignee().orElse(caller)));
          authority.requireAllowed(
              roles.caller(), locked.changerAssigned(), Permission.TASK_CREATE);
          locked.project().requireActive();
          command
              .assignee()
              .ifPresent(assignee ->
                  eligibility.require(
                      context.tenantId(), command.projectId(), assignee, roles.other()));
          Task task =
              Task.create(
                  context.tenantId(),
                  command.projectId(),
                  title,
                  description,
                  command.assignee(),
                  command.dueDate(),
                  caller);
          StoredTask stored = tasks.insert(task);
          audit.execute(new AuditRecord(context, AuditAction.TASK_CREATED, task.id().toString()));
          return TaskViews.details(stored);
        });
  }
}
