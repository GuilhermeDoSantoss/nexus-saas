package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.LocalDate;

/**
 * A task as the browser API shows it (TSK-02). The version is not a field: it travels as the {@code
 * ETag} of a single task.
 */
public record TaskResponse(
    String id,
    String projectId,
    String title,
    String description,
    String status,
    String assigneeId,
    String dueDate,
    String createdBy,
    String createdAt,
    String updatedAt) {

  static TaskResponse of(TaskDetails task) {
    return new TaskResponse(
        task.id().toString(),
        task.projectId().toString(),
        task.title(),
        task.description().orElse(null),
        task.status().name(),
        task.assignee().map(IdentityId::toString).orElse(null),
        task.dueDate().map(LocalDate::toString).orElse(null),
        task.createdBy().toString(),
        task.createdAt().toString(),
        task.updatedAt().toString());
  }
}
