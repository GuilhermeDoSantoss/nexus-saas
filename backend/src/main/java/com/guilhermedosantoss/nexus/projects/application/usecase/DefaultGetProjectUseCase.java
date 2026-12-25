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
 * Default {@link GetProjectUseCase}.
 *
 * <p>One statement reads the project and the caller's assignment; the permission matrix decides
 * with that fact ({@code PROJECT_READ}). Absent, of another organization or not readable: the same
 * {@link ProjectNotFoundException}, so the answer never confirms that a hidden project exists.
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
            .execute(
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
