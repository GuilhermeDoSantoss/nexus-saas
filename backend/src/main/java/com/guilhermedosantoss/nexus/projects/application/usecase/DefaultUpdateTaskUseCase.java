package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore.Revision;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore.StoredTask;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Default {@link UpdateTaskUseCase} (TSK-03).
 *
 * <p><b>Who may change what.</b> Each part of the request needs its own permission: the title,
 * description and due date {@code TASK_UPDATE}; the assignee {@code TASK_ASSIGN}; the status, which
 * is the task's progress (GOV-05), {@code TASK_UPDATE_PROGRESS}. A responsible MEMBER therefore
 * moves the status of its own task and nothing else; a request with no field needs the weakest of
 * them, {@code TASK_UPDATE_PROGRESS}.
 *
 * <p><b>Order, and why.</b>
 *
 * <ol>
 *   <li>Before any connection: each requested permission with the most favourable facts, so a
 *       VIEWER, or a MEMBER sending a title, is refused with {@code 403} without touching the
 *       database; the title and description are validated by the domain ({@code 400}).
 *   <li>In one read-write tenant transaction, in the lock order of ADR-006 ({@code projects →
 *       memberships → tasks}): the project {@code FOR SHARE} (no archive, no change of its
 *       participants until commit, while other tasks of it are still written); the task is read;
 *       then the caller's membership and the assignee's that this request must judge, together,
 *       {@code FOR SHARE}: a new assignee, or the kept one of a task being reopened.
 *   <li>The matrix again with the locked role: {@code 404 project.not_found} for a project the
 *       caller does not read, {@code 404 task.not_found} for a task not in it, {@code 403} for a
 *       part the caller may not change (whether the caller is the responsible person is read from
 *       the task as stored), {@code 404 tenant.not_found} for a membership that ended.
 *   <li>An archived project refuses ({@code 409 project.archived}): its tasks are read-only.
 *   <li>The domain applies the change: a move the state machine does not allow answers {@code 409
 *       task.invalid_transition}.
 *   <li>The assignee is judged ({@link TaskAssigneeEligibility}) when it changes to someone, and
 *       when a finished task is reopened with the assignee it had: reopening must not put a VIEWER
 *       back in charge of open work ({@code 422}).
 *   <li>The {@code If-Match} precondition against the version read ({@code 428}, {@code 412}).
 *   <li>A request that changes nothing answers the task as stored: no version, no event. Otherwise
 *       the update compares the version again ({@code 412} if another writer got there first) and
 *       one event is recorded per kind of change, last; any failure rolls everything back.
 * </ol>
 */
public final class DefaultUpdateTaskUseCase implements UpdateTaskUseCase {

  static final String UPDATED_ACTION = "task.updated";
  static final String ASSIGNED_ACTION = "task.assigned";
  static final String UNASSIGNED_ACTION = TaskUnassignment.UNASSIGNED_ACTION;
  static final String COMPLETED_ACTION = "task.completed";
  static final String CANCELED_ACTION = "task.canceled";
  static final String REOPENED_ACTION = "task.reopened";
  static final String STATUS_CHANGED_ACTION = "task.status_changed";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectRevisions projects;
  private final TaskStore tasks;
  private final LockMemberPairUseCase memberPair;
  private final TaskAssigneeEligibility eligibility;
  private final RecordAuditEventUseCase audit;

  public DefaultUpdateTaskUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions projects,
      ProjectAssignments assignments,
      TaskStore tasks,
      LockMemberPairUseCase memberPair,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.projects = Objects.requireNonNull(projects, "projects");
    this.tasks = Objects.requireNonNull(tasks, "tasks");
    this.memberPair = Objects.requireNonNull(memberPair, "memberPair");
    this.eligibility = new TaskAssigneeEligibility(guard, assignments);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public TaskDetails execute(UpdateTaskCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    Set<Permission> needed = permissionsFor(command);
    for (Permission permission : needed) {
      guard.require(access, permission, ResourceFacts.task(true, true));
    }
    Optional<TaskTitle> title =
        command.title().requested()
            ? Optional.of(TaskTitle.of(command.title().value()))
            : Optional.empty();
    FieldChange<TaskDescription> description =
        command.description().requested()
            ? FieldChange.to(TaskDescription.of(command.description().value()).orElse(null))
            : FieldChange.keep();
    TenantContext context = access.context();
    IdentityId caller = context.identityId();
    return transactions.execute(
        context,
        () -> {
          LockedProject locked =
              projects
                  .lockAgainstArchive(context.tenantId(), command.projectId(), caller)
                  .orElseThrow(ProjectNotFoundException::new);
          Optional<StoredTask> found =
              tasks
                  .find(context.tenantId(), command.taskId())
                  .filter(stored -> stored.task().projectId().equals(command.projectId()));
          Optional<IdentityId> judged = assigneeToJudge(command, found.map(StoredTask::task));
          LockedMemberPair roles =
              memberPair.execute(new MemberPairQuery(context, judged.orElse(caller)));
          TenantRole role = roles.caller().orElseThrow(TenantNotFoundException::new);
          boolean assigned = locked.changerAssigned();
          if (!guard
              .decideForRole(role, Permission.PROJECT_READ, ResourceFacts.project(assigned))
              .allowed()) {
            throw new ProjectNotFoundException();
          }
          StoredTask stored = found.orElseThrow(TaskNotFoundException::new);
          Task current = stored.task();
          ResourceFacts facts =
              ResourceFacts.task(assigned, current.assignee().filter(caller::equals).isPresent());
          for (Permission permission : needed) {
            if (!guard.decideForRole(role, permission, facts).allowed()) {
              throw new PermissionDeniedException();
            }
          }
          locked.project().requireActive();

          Change change = apply(current, command, title, description);
          change
              .assigneeToJudge()
              .ifPresent(assignee ->
                  eligibility.require(
                      context.tenantId(), command.projectId(), assignee, roles.other()));
          command.condition().requireMatch(stored.version(), StaleTaskVersionException::new);
          if (change.isEmpty()) {
            return TaskViews.details(stored);
          }
          Revision revision =
              tasks
                  .update(change.result(), stored.version())
                  .orElseThrow(StaleTaskVersionException::new);
          for (String action : change.actions()) {
            audit.execute(new AuditRecord(context, action, "task", current.id().toString()));
          }
          return TaskViews.details(
              new StoredTask(
                  change.result(), revision.version(), stored.createdAt(), revision.updatedAt()));
        });
  }

  // The permissions the parts of the request need; an empty request needs the weakest write.
  private static Set<Permission> permissionsFor(UpdateTaskCommand command) {
    Set<Permission> needed = EnumSet.noneOf(Permission.class);
    if (command.changesDetails()) {
      needed.add(Permission.TASK_UPDATE);
    }
    if (command.assignee().requested()) {
      needed.add(Permission.TASK_ASSIGN);
    }
    if (command.status().isPresent() || needed.isEmpty()) {
      needed.add(Permission.TASK_UPDATE_PROGRESS);
    }
    return needed;
  }

  // The membership this request must lock besides the caller's: the new assignee, or the kept
  // assignee of a finished task being reopened. Read before the lock from the task as stored; a
  // concurrent change of the task moves its version and fails the update (412).
  private static Optional<IdentityId> assigneeToJudge(
      UpdateTaskCommand command, Optional<Task> current) {
    if (command.assignee().requested()) {
      return Optional.ofNullable(command.assignee().value());
    }
    return current
        .filter(task -> isReopening(task.status(), command.status()))
        .flatMap(Task::assignee);
  }

  private static boolean isReopening(TaskStatus from, Optional<TaskStatus> to) {
    return from == TaskStatus.DONE && to.filter(TaskStatus.IN_PROGRESS::equals).isPresent();
  }

  private static Change apply(
      Task current,
      UpdateTaskCommand command,
      Optional<TaskTitle> title,
      FieldChange<TaskDescription> description) {
    Task result = current;
    if (command.changesDetails()) {
      FieldChange<LocalDate> due = command.dueDate();
      result =
          result
              .revise(
                  title.orElse(result.title()),
                  description.requested()
                      ? Optional.ofNullable(description.value())
                      : result.description(),
                  due.requested() ? Optional.ofNullable(due.value()) : result.dueDate())
              .orElse(result);
    }
    if (command.status().isPresent()) {
      result = result.transitionTo(command.status().get()).orElse(result);
    }
    if (command.assignee().requested()) {
      IdentityId assignee = command.assignee().value();
      result = (assignee == null ? result.unassign() : result.assignTo(assignee)).orElse(result);
    }
    return new Change(current, result);
  }

  /**
   * The task before and after the request. What changed decides everything that follows: whether to
   * write, which events to record, whether to judge the assignee. A request that changes nothing
   * records nothing.
   */
  private record Change(Task before, Task result) {

    /** The assignee to judge: a new one, or the kept one of a task being reopened. */
    Optional<IdentityId> assigneeToJudge() {
      boolean reopened = isReopening(before.status(), Optional.of(result.status()));
      return assigneeChanged() || reopened ? result.assignee() : Optional.empty();
    }

    boolean isEmpty() {
      return actions().isEmpty();
    }

    /** One audit action per kind of change, in a fixed order: details, status, assignee. */
    List<String> actions() {
      List<String> actions = new ArrayList<>();
      if (!result.title().equals(before.title())
          || !result.description().equals(before.description())
          || !result.dueDate().equals(before.dueDate())) {
        actions.add(UPDATED_ACTION);
      }
      if (result.status() != before.status()) {
        actions.add(statusAction(before.status(), result.status()));
      }
      if (assigneeChanged()) {
        actions.add(result.assignee().isPresent() ? ASSIGNED_ACTION : UNASSIGNED_ACTION);
      }
      return actions;
    }

    private boolean assigneeChanged() {
      return !result.assignee().equals(before.assignee());
    }

    private static String statusAction(TaskStatus from, TaskStatus to) {
      if (to == TaskStatus.DONE) {
        return COMPLETED_ACTION;
      }
      if (to == TaskStatus.CANCELED) {
        return CANCELED_ACTION;
      }
      if (from == TaskStatus.DONE) {
        return REOPENED_ACTION;
      }
      return STATUS_CHANGED_ACTION;
    }
  }
}
