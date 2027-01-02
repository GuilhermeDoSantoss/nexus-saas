package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Objects;

/**
 * O {@link ListTasksForIntegrationUseCase} padrão: numa transação só de leitura, a existência do
 * projeto na organização e depois uma página por cursor das tarefas dele. São dois comandos por
 * página, seja qual for o tamanho dela. Projetos arquivados listam as tarefas deles, como na API do
 * navegador.
 */
public final class DefaultListTasksForIntegrationUseCase implements ListTasksForIntegrationUseCase {

  private final IntegrationTransactionRunner transactions;
  private final ProjectQueries projects;
  private final TaskQueries tasks;

  public DefaultListTasksForIntegrationUseCase(
      IntegrationTransactionRunner transactions, ProjectQueries projects, TaskQueries tasks) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.projects = Objects.requireNonNull(projects, "projects");
    this.tasks = Objects.requireNonNull(tasks, "tasks");
  }

  @Override
  public KeysetSlice<TaskDetails> execute(IntegrationTasksQuery query) {
    Objects.requireNonNull(query, "query");
    TenantId tenantId = query.access().tenantId();
    List<TaskDetails> read =
        transactions.read(
            query.access(),
            () -> {
              IntegrationProjectReading.requireProject(projects, tenantId, query.projectId());
              return tasks.page(tenantId, query.projectId(), query.filter(), query.page());
            });
    return KeysetSlice.of(read, query.page());
  }
}
