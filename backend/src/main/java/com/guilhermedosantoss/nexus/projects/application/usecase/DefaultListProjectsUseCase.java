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
 * O {@link ListProjectsUseCase} padrão.
 *
 * <p><b>O filtro vem antes da página.</b> O alcance sai da matriz de permissões ({@link
 * ProjectReadScopes}) antes de qualquer conexão, em toda página: um cursor é só uma posição, então
 * um membro cujo papel ou cujas participações mudaram entre duas páginas vê a próxima com o que
 * pode ler agora. A consulta que pagina leva o alcance como predicado e lê uma linha a mais do que
 * cabe na página ({@code API-02}), então a página vem cheia sempre que há projetos suficientes que
 * podem ser lidos, por mais invisíveis que haja antes deles, e nenhuma contagem é feita.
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
        transactions.read(
            context,
            () -> queries.page(context.tenantId(), context.identityId(), scope, query.page()));
    KeysetSlice<ProjectDetails> slice = KeysetSlice.of(read, query.page());
    return new ProjectPage(
        slice.items(),
        slice.continueAfter(project -> new ProjectCursor(project.createdAt(), project.id())));
  }
}
