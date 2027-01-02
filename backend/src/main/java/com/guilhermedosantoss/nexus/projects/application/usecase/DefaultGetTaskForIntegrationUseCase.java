package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * O {@link GetTaskForIntegrationUseCase} padrão: numa transação só de leitura, a existência do
 * projeto na organização e depois a tarefa, só se ela é desse projeto (senão, {@code 404
 * task.not_found}, inclusive para uma tarefa de outro projeto da mesma organização).
 */
public final class DefaultGetTaskForIntegrationUseCase implements GetTaskForIntegrationUseCase {

  private final IntegrationTransactionRunner transactions;
  private final ProjectQueries projects;
  private final TaskQueries tasks;

  public DefaultGetTaskForIntegrationUseCase(
      IntegrationTransactionRunner transactions, ProjectQueries projects, TaskQueries tasks) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.projects = Objects.requireNonNull(projects, "projects");
    this.tasks = Objects.requireNonNull(tasks, "tasks");
  }

  @Override
  public TaskDetails execute(IntegrationTaskQuery query) {
    Objects.requireNonNull(query, "query");
    TenantId tenantId = query.access().tenantId();
    return transactions.read(
        query.access(),
        () -> {
          IntegrationProjectReading.requireProject(projects, tenantId, query.projectId());
          return tasks
              .find(tenantId, query.projectId(), query.taskId())
              .orElseThrow(TaskNotFoundException::new);
        });
  }
}
