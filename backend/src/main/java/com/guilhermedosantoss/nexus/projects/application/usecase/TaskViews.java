package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore.StoredTask;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;

/** A única conversão de uma tarefa gravada no que a API mostra. */
final class TaskViews {

  private TaskViews() {}

  static TaskDetails details(StoredTask stored) {
    Task task = stored.task();
    return new TaskDetails(
        task.id(),
        task.projectId(),
        task.title().value(),
        task.description().map(TaskDescription::value),
        task.status(),
        task.assignee(),
        task.dueDate(),
        task.createdBy(),
        stored.createdAt(),
        stored.updatedAt(),
        stored.version());
  }
}
