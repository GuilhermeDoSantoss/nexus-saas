package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;

/**
 * Reading tasks (TSK-02). Every method runs inside a tenant transaction of the organization and
 * fails outside one. Who may read is decided before, on the project; these queries only read the
 * tasks of a project the caller may read.
 */
public interface TaskQueries {

  /**
   * Up to {@link PageRequest#rowsToRead()} tasks of the project matching the filter, newest first
   * with ties by identifier, strictly after the page's position: one query, no count, the filter
   * part of the same query so a page is never short because other tasks were filtered out.
   */
  List<TaskDetails> page(
      TenantId tenantId, ProjectId projectId, TaskFilter filter, PageRequest<TaskCursor> page);

  /** The task, only if it belongs to the project; empty otherwise. */
  Optional<TaskDetails> find(TenantId tenantId, ProjectId projectId, TaskId taskId);
}
