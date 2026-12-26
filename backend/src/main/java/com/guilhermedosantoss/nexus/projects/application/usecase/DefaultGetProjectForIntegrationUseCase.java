package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import java.util.Objects;

/**
 * Default {@link GetProjectForIntegrationUseCase}: one statement in a read-only transaction; absent
 * or of another organization, the same {@link ProjectNotFoundException} (Row-Level Security makes
 * the second case indistinguishable from the first).
 */
public final class DefaultGetProjectForIntegrationUseCase
    implements GetProjectForIntegrationUseCase {

  private final IntegrationTransactionRunner transactions;
  private final ProjectQueries projects;

  public DefaultGetProjectForIntegrationUseCase(
      IntegrationTransactionRunner transactions, ProjectQueries projects) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.projects = Objects.requireNonNull(projects, "projects");
  }

  @Override
  public ProjectDetails execute(IntegrationProjectQuery query) {
    Objects.requireNonNull(query, "query");
    return transactions
        .read(
            query.access(),
            () -> projects.findInOrganization(query.access().tenantId(), query.projectId()))
        .orElseThrow(ProjectNotFoundException::new);
  }
}
