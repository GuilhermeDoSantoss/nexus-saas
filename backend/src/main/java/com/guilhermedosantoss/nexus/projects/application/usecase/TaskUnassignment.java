package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Objects;

/**
 * The tasks a participant leaves behind (GOV-05, decided on 2026-12-25): when someone stops taking
 * part in a project, or leaves the organization, every task assigned to them loses its assignee in
 * the same transaction, archived projects included, and each one is audited as {@code
 * task.unassigned} with the person who caused the removal as actor. The task itself, its status and
 * its history stay.
 *
 * <p><b>Order.</b> Called before the participation is removed: the foreign key {@code
 * tasks_assignee_fkey} refuses to remove a {@code project_members} row that a task still points to,
 * so a path that forgot this step fails loudly instead of losing the audit trail. The caller
 * already holds the member's membership lock (for share when a participant is removed, for update
 * when the member leaves), which every writer of an assignment takes first (ADR-006, order amended
 * on 2026-12-25), so writing these rows here cannot form a waiting cycle.
 */
final class TaskUnassignment {

  static final String UNASSIGNED_ACTION = "task.unassigned";
  static final String RESOURCE_TYPE = "task";

  private final TaskStore tasks;
  private final RecordAuditEventUseCase audit;

  TaskUnassignment(TaskStore tasks, RecordAuditEventUseCase audit) {
    this.tasks = Objects.requireNonNull(tasks, "tasks");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  /** {@code member} stops taking part in {@code project}. */
  void fromProject(TenantContext context, ProjectId project, IdentityId member) {
    record(context, tasks.unassignInProject(context.tenantId(), project, member));
  }

  /** {@code member} leaves the organization. */
  void everywhere(TenantContext context, IdentityId member) {
    record(context, tasks.unassignEverywhere(context.tenantId(), member));
  }

  /** {@code member} can no longer hold tasks: its open tasks in active projects only (TSK-03). */
  void openInActiveProjects(TenantContext context, IdentityId member) {
    record(context, tasks.unassignOpenInActiveProjects(context.tenantId(), member));
  }

  private void record(TenantContext context, List<TaskId> unassigned) {
    for (TaskId task : unassigned) {
      audit.execute(new AuditRecord(context, UNASSIGNED_ACTION, RESOURCE_TYPE, task.toString()));
    }
  }
}
