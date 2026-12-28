package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.usecase.CountCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.GetOrganizationSummaryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.OrganizationSummary;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.port.WorkIndicatorQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Default {@link GetOrganizationSummaryUseCase}.
 *
 * <p><b>The same scope as the lists.</b> The projects counted are the ones {@link
 * ProjectReadScopes} gives the project list, so a number never tells of a project the person could
 * not open. The tasks are counted over those same projects, and that is only right while whoever
 * reads a project also reads its tasks: the matrix is asked for {@code TASK_READ} too, with the
 * fact the scope stands for, and a matrix that separated the two would refuse the summary instead
 * of revealing how many tasks exist.
 *
 * <p><b>One transaction, two statements.</b> The indicators and the count of members are read in
 * one read-only tenant transaction, on one connection; the count belongs to {@code organizations}
 * and is asked through its use case, which also decides who may know it.
 */
public final class DefaultGetOrganizationSummaryUseCase implements GetOrganizationSummaryUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final WorkIndicatorQueries queries;
  private final CountCollaboratorsUseCase collaborators;

  public DefaultGetOrganizationSummaryUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      WorkIndicatorQueries queries,
      CountCollaboratorsUseCase collaborators) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.queries = Objects.requireNonNull(queries, "queries");
    this.collaborators = Objects.requireNonNull(collaborators, "collaborators");
  }

  @Override
  public OrganizationSummary execute(GetOrganizationSummaryQuery query) {
    Objects.requireNonNull(query, "query");
    TenantAccess access = query.access();
    ProjectReadScope scope =
        ProjectReadScopes.of(guard, access).orElseThrow(PermissionDeniedException::new);
    guard.require(
        access,
        Permission.TASK_READ,
        ResourceFacts.task(scope == ProjectReadScope.ASSIGNED, false));
    TenantContext context = access.context();
    return transactions.read(
        context,
        () ->
            new OrganizationSummary(
                scope,
                queries.indicators(context.tenantId(), context.identityId(), scope, query.today()),
                collaborators.execute(access)));
  }
}
