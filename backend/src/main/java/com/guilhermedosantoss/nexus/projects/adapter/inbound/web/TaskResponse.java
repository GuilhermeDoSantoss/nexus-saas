package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.LocalDate;

/**
 * Uma tarefa como a API do navegador a mostra (TSK-02). A versão não é um campo: viaja como o
 * {@code ETag} de uma tarefa lida sozinha.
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
