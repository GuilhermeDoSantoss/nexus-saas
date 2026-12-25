package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.util.List;
import java.util.Objects;

/**
 * Default {@link ListProjectsUseCase}.
 *
 * <p><b>Filter before the page.</b> The scope comes from the permission matrix ({@link
 * ProjectReadScopes}) before any connection, on every page: a cursor is only a position, so a
 * member whose role or assignments changed between two pages sees the next page with what it may
 * read now. The query that pages carries the scope as a predicate and reads one row more than the
 * page holds ({@code API-02}), so the page is full whenever enough readable projects exist, however
 * many invisible ones sort before them, and no count is ever made.
 */
public final class DefaultListProjectsUseCase implements ListProjectsUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectQueries queries;

  public DefaultListProjectsUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, ProjectQueries queries) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.queries = Objects.requireNonNull(queries, "queries");
  }

  @Override
  public ProjectPage execute(ListProjectsQuery query) {
    Objects.requireNonNull(query, "query");
    ProjectReadScope scope =
        ProjectReadScopes.of(guard, query.access()).orElseThrow(PermissionDeniedException::new);
    TenantContext context = query.access().context();
    List<ProjectDetails> read =
        transactions.execute(
            context,
            () -> queries.page(context.tenantId(), context.identityId(), scope, query.page()));
    KeysetSlice<ProjectDetails> slice = KeysetSlice.of(read, query.page());
    return new ProjectPage(
        slice.items(),
        slice.continueAfter(project -> new ProjectCursor(project.createdAt(), project.id())));
  }
}
