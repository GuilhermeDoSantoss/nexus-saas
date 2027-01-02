package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectMembersQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries.VisibleProject;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.List;
import java.util.Objects;

/**
 * O {@link ListProjectMembersUseCase} padrão: numa transação de tenant só de leitura, o projeto com
 * a participação de quem chama, a matriz ({@code PROJECT_READ}; a recusa responde {@code 404}, como
 * na leitura do projeto) e depois uma página por cursor, lida com {@code limit + 1} linhas.
 * Projetos arquivados mantêm os participantes e os listam.
 */
public final class DefaultListProjectMembersUseCase implements ListProjectMembersUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectQueries queries;
  private final ProjectAssignments assignments;

  public DefaultListProjectMembersUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectQueries queries,
      ProjectAssignments assignments) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.queries = Objects.requireNonNull(queries, "queries");
    this.assignments = Objects.requireNonNull(assignments, "assignments");
  }

  @Override
  public KeysetSlice<ProjectMember> execute(ListProjectMembersQuery query) {
    Objects.requireNonNull(query, "query");
    TenantContext context = query.access().context();
    List<ProjectMember> read =
        transactions.read(
            context,
            () -> {
              VisibleProject found =
                  queries
                      .find(context.tenantId(), query.projectId(), context.identityId())
                      .orElseThrow(ProjectNotFoundException::new);
              if (!guard
                  .decide(
                      query.access(),
                      Permission.PROJECT_READ,
                      ResourceFacts.project(found.readerAssigned()))
                  .allowed()) {
                throw new ProjectNotFoundException();
              }
              return assignments.members(context.tenantId(), query.projectId(), query.page());
            });
    return KeysetSlice.of(read, query.page());
  }
}
