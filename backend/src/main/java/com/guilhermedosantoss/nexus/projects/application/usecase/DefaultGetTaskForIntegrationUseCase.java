package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Default {@link GetTaskForIntegrationUseCase}: in one read-only transaction, the project's
 * existence in the organization, then the task only if it belongs to that project ({@code 404
 * task.not_found} otherwise, including a task of another project of the same organization).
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
