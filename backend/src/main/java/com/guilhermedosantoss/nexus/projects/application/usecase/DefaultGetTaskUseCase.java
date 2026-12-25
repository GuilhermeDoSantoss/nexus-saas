package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.util.Objects;

/**
 * Default {@link GetTaskUseCase}: in one read-only tenant transaction, the project and the matrix
 * ({@link TaskReading}), then the task only if it belongs to that project ({@code 404
 * task.not_found} otherwise, including a task of another project of the same organization).
 */
public final class DefaultGetTaskUseCase implements GetTaskUseCase {

  private final TenantTransactionRunner transactions;
  private final TaskQueries tasks;
  private final TaskReading reading;

  public DefaultGetTaskUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectQueries projects,
      TaskQueries tasks) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.tasks = Objects.requireNonNull(tasks, "tasks");
    this.reading = new TaskReading(guard, projects);
  }

  @Override
  public TaskDetails execute(GetTaskQuery query) {
    Objects.requireNonNull(query, "query");
    return transactions.read(
        query.access().context(),
        () -> {
          reading.requireReadable(query.access(), query.projectId());
          return tasks
              .find(query.access().context().tenantId(), query.projectId(), query.taskId())
              .orElseThrow(TaskNotFoundException::new);
        });
  }
}
