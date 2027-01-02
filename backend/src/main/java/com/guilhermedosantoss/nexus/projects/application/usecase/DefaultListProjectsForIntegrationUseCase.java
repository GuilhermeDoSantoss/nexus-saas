package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import java.util.List;
import java.util.Objects;

/**
 * O {@link ListProjectsForIntegrationUseCase} padrão: um comando paginado por cursor sobre os
 * projetos da organização, numa transação só de leitura, com {@code limit + 1} linhas e sem
 * contagem. O acesso foi decidido antes de ele rodar ({@link IntegrationProjectReading}).
 */
public final class DefaultListProjectsForIntegrationUseCase
    implements ListProjectsForIntegrationUseCase {

  private final IntegrationTransactionRunner transactions;
  private final ProjectQueries projects;

  public DefaultListProjectsForIntegrationUseCase(
      IntegrationTransactionRunner transactions, ProjectQueries projects) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.projects = Objects.requireNonNull(projects, "projects");
  }

  @Override
  public ProjectPage execute(IntegrationProjectsQuery query) {
    Objects.requireNonNull(query, "query");
    List<ProjectDetails> read =
        transactions.read(
            query.access(),
            () -> projects.organizationPage(query.access().tenantId(), query.page()));
    KeysetSlice<ProjectDetails> slice = KeysetSlice.of(read, query.page());
    return new ProjectPage(
        slice.items(),
        slice.continueAfter(project -> new ProjectCursor(project.createdAt(), project.id())));
  }
}
