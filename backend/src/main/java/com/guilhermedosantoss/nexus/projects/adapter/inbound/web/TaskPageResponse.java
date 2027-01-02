package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Uma página das tarefas de um projeto (TSK-02): {@code {"items": [...], "nextCursor": "..."}};
 * {@code nextCursor} é {@code null} na última página.
 */
public record TaskPageResponse(List<TaskResponse> items, String nextCursor) {

  static TaskPageResponse of(
      KeysetSlice<TaskDetails> page, TenantId tenantId, ProjectId projectId, TaskFilter filter) {
    return new TaskPageResponse(
        page.items().stream().map(TaskResponse::of).toList(),
        page.continueAfter(task -> new TaskCursor(task.createdAt(), task.id()))
            .map(cursor -> TaskCursorCodec.encode(cursor, tenantId, projectId, filter))
            .orElse(null));
  }
}
