package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Storage of tasks ({@code tasks}, TSK-01).
 *
 * <p>Every method runs inside a tenant transaction of the task's organization and fails outside
 * one; the writes need the read-write one. The store writes what the domain decided and nothing
 * more: the status is never computed here, the version and the timestamps are the database's, and
 * an update applies only to the version the caller read. The database refuses a task whose project
 * or creator belongs to another organization, and an assignee who does not take part in the
 * project.
 */
public interface TaskStore {

  /** Records a new task and returns it as stored (version 0, the database's time). */
  StoredTask insert(Task task);

  /** The task, or empty when no task of the organization has that identifier. */
  Optional<StoredTask> find(TenantId tenantId, TaskId taskId);

  /**
   * Stores the changed task only if the stored version is still {@code readVersion}.
   *
   * @return the new version and change time, or empty when the version no longer matched
   */
  Optional<Revision> update(Task changed, long readVersion);

  /**
   * Removes {@code member} as assignee of every task of the project, before its participation is
   * removed: the foreign key to {@code project_members} refuses the removal otherwise.
   *
   * @return the tasks unassigned, in identifier order
   */
  List<TaskId> unassignInProject(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * Removes {@code member} as assignee of every task of the organization, archived projects
   * included, when its membership ends.
   *
   * @return the tasks unassigned, in identifier order
   */
  List<TaskId> unassignEverywhere(TenantId tenantId, IdentityId member);

  /**
   * Removes {@code member} as assignee of its open tasks ({@code TODO}, {@code IN_PROGRESS}, {@code
   * BLOCKED}) in the organization's active projects, for a member whose new role can no longer hold
   * tasks (TSK-03). Finished and canceled tasks, and tasks of archived projects, keep their
   * assignee. Each changed task moves one version.
   *
   * @return the tasks unassigned, in identifier order; empty when there were none
   */
  List<TaskId> unassignOpenInActiveProjects(TenantId tenantId, IdentityId member);

  /**
   * A task as stored.
   *
   * @param task the task
   * @param version the version a change must name ({@code If-Match})
   * @param createdAt when it was created, at the database's time
   * @param updatedAt when it last changed, at the database's time
   */
  record StoredTask(Task task, long version, Instant createdAt, Instant updatedAt) {

    public StoredTask {
      Objects.requireNonNull(task, "task");
      Objects.requireNonNull(createdAt, "createdAt");
      Objects.requireNonNull(updatedAt, "updatedAt");
    }
  }

  /**
   * The outcome of an update.
   *
   * @param version the new version
   * @param updatedAt the change time
   */
  record Revision(long version, Instant updatedAt) {}
}
