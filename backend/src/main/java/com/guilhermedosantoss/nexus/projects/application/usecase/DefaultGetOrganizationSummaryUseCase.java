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
 * O {@link GetOrganizationSummaryUseCase} padrão.
 *
 * <p><b>O mesmo alcance das listas.</b> Os projetos contados são os que {@link ProjectReadScopes}
 * dá à lista de projetos, então um número nunca fala de um projeto que a pessoa não poderia abrir.
 * As tarefas são contadas sobre esses mesmos projetos, e isso só está certo enquanto quem lê um
 * projeto também lê as tarefas dele: a matriz também é consultada por {@code TASK_READ}, com o fato
 * que o alcance representa, e uma matriz que separasse os dois recusaria o resumo, em vez de
 * revelar quantas tarefas existem.
 *
 * <p><b>Uma transação, dois comandos.</b> Os indicadores e a contagem de membros são lidos numa
 * transação de tenant só de leitura, numa conexão só; a contagem é de {@code organizations} e é
 * pedida pelo caso de uso dele, que também decide quem pode sabê-la.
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
