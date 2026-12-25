package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.util.List;
import java.util.Objects;

/**
 * Default {@link ListTasksUseCase}: in one read-only tenant transaction, the project with the
 * caller's assignment and the matrix ({@link TaskReading}), then one keyset page of tasks read with
 * {@code limit + 1} rows. Two statements per page, whatever its size: no per-task query. Archived
 * projects list their tasks.
 */
public final class DefaultListTasksUseCase implements ListTasksUseCase {

  private final TenantTransactionRunner transactions;
  private final TaskQueries tasks;
  private final TaskReading reading;

  public DefaultListTasksUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectQueries projects,
      TaskQueries tasks) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.tasks = Objects.requireNonNull(tasks, "tasks");
    this.reading = new TaskReading(guard, projects);
  }

  @Override
  public KeysetSlice<TaskDetails> execute(ListTasksQuery query) {
    Objects.requireNonNull(query, "query");
    TenantContext context = query.access().context();
    List<TaskDetails> read =
        transactions.read(
            context,
            () -> {
              reading.requireReadable(query.access(), query.projectId());
              return tasks.page(
                  context.tenantId(), query.projectId(), query.filter(), query.page());
            });
    return KeysetSlice.of(read, query.page());
  }
}
