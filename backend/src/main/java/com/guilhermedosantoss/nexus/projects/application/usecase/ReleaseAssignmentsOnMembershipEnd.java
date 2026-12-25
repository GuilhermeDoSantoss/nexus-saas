package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipEndedHandler;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * The project side of a member leaving the organization (GOV-05 Q6, PRJ-05): every assignment of
 * the member is removed, archived projects included, and each removal is audited as {@code
 * project.member_unassigned} with the administrator who removed the member as actor.
 *
 * <p><b>Why.</b> A revoked membership already sees nothing, but the same row becomes active again
 * when the person accepts a new invitation ({@code ACC-04}); assignments left behind would give it
 * back the projects it had, with whatever new role it received. Removing them here makes a return
 * start from nothing.
 *
 * <p><b>Locks.</b> Runs inside the removal's transaction, which already holds the membership {@code
 * FOR UPDATE}. It deletes {@code project_members} rows without locking projects: every other writer
 * of those rows locks the target's membership first ({@link
 * com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments}), so no one can be
 * holding them while waiting for something this transaction holds. The member's tasks lose their
 * assignee first, each audited as {@code task.unassigned} ({@link TaskUnassignment}).
 */
public final class ReleaseAssignmentsOnMembershipEnd implements MembershipEndedHandler {

  private final ProjectAssignments assignments;
  private final TaskUnassignment taskUnassignment;
  private final RecordAuditEventUseCase audit;

  public ReleaseAssignmentsOnMembershipEnd(
      ProjectAssignments assignments, TaskStore tasks, RecordAuditEventUseCase audit) {
    this.assignments = Objects.requireNonNull(assignments, "assignments");
    this.taskUnassignment = new TaskUnassignment(tasks, audit);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public void membershipEnded(TenantContext context, IdentityId member) {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(member, "member");
    // Tasks first: tasks_assignee_fkey refuses to remove a participation a task still points to.
    taskUnassignment.everywhere(context, member);
    for (ProjectId project : assignments.unassignEverywhere(context.tenantId(), member)) {
      audit.execute(
          new AuditRecord(
              context,
              AuditAction.PROJECT_MEMBER_UNASSIGNED,
              ProjectMemberAdministration.resourceId(project, member)));
    }
  }
}
