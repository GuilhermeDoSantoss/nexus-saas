package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.util.Objects;

/**
 * O {@link GetTaskUseCase} padrão: numa transação de tenant só de leitura, o projeto e a matriz
 * ({@link TaskReading}) e depois a tarefa, só se ela é desse projeto (senão, {@code 404
 * task.not_found}, inclusive para uma tarefa de outro projeto da mesma organização).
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
