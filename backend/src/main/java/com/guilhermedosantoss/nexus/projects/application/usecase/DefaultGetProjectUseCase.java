package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries.VisibleProject;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * O {@link GetProjectUseCase} padrão.
 *
 * <p>Um comando lê o projeto e a participação de quem chama; a matriz de permissões decide com esse
 * fato ({@code PROJECT_READ}). Ausente, de outra organização ou sem permissão de leitura: a mesma
 * {@link ProjectNotFoundException}, então a resposta nunca confirma que um projeto escondido
 * existe.
 */
public final class DefaultGetProjectUseCase implements GetProjectUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectQueries queries;

  public DefaultGetProjectUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, ProjectQueries queries) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.queries = Objects.requireNonNull(queries, "queries");
  }

  @Override
  public ProjectDetails execute(GetProjectQuery query) {
    Objects.requireNonNull(query, "query");
    TenantContext context = query.access().context();
    VisibleProject found =
        transactions
            .read(
                context,
                () -> queries.find(context.tenantId(), query.projectId(), context.identityId()))
            .orElseThrow(ProjectNotFoundException::new);
    if (!guard
        .decide(
            query.access(), Permission.PROJECT_READ, ResourceFacts.project(found.readerAssigned()))
        .allowed()) {
      throw new ProjectNotFoundException();
    }
    return found.details();
  }
}
