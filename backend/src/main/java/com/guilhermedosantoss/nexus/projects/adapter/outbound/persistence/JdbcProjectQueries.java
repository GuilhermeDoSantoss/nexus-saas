package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link ProjectQueries} sobre {@code projects} e {@code project_members}.
 *
 * <p><b>Um comando por página.</b> O alcance escolhido pela aplicação vira um predicado da própria
 * consulta paginada ({@link ReadableProjects}): {@link ProjectReadScope#ASSIGNED} acrescenta um
 * {@code EXISTS} sobre a participação de quem lê; {@link ProjectReadScope#ORGANIZATION} não
 * acrescenta nada. O banco, portanto, só devolve linhas que podem ser lidas, já ordenadas e
 * limitadas, e a página nunca é filtrada em memória. O predicado de continuação em {@code
 * (created_at, id)} acompanha o ORDER BY, então a próxima página começa estritamente depois da
 * última linha mostrada. Quais papéis recebem qual alcance não se sabe aqui.
 *
 * <p>O texto do comando é escolhido entre fragmentos constantes; todo valor é um parâmetro ligado.
 */
@Component
final class JdbcProjectQueries implements ProjectQueries {

  private static final String FROM_ORGANIZATION =
      "select " + ProjectRows.COLUMNS + " from public.projects p where p.tenant_id = :tenantId";

  // Todo fragmento começa com um espaço: eles são concatenados uns aos outros.
  private static final String AFTER_POSITION = " and (p.created_at, p.id) < (:createdAt, :id)";

  private static final String NEWEST_FIRST = " order by p.created_at desc, p.id desc limit :rows";

  private static final String FIND =
      "select "
          + ProjectRows.COLUMNS
          + ", exists (select 1 from public.project_members pm"
          + " where pm.tenant_id = p.tenant_id and pm.project_id = p.id"
          + " and pm.identity_id = :reader) as reader_assigned"
          + " from public.projects p where p.tenant_id = :tenantId and p.id = :id";

  private static final String FIND_IN_ORGANIZATION = FROM_ORGANIZATION + " and p.id = :id";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProjectQueries(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<ProjectDetails> page(
      TenantId tenantId,
      IdentityId reader,
      ProjectReadScope scope,
      PageRequest<ProjectCursor> page) {
    Objects.requireNonNull(reader, "reader");
    Objects.requireNonNull(scope, "scope");
    return keysetPage(tenantId, scope == ProjectReadScope.ASSIGNED ? reader : null, page);
  }

  @Override
  public List<ProjectDetails> organizationPage(TenantId tenantId, PageRequest<ProjectCursor> page) {
    return keysetPage(tenantId, null, page);
  }

  // Um comando paginado para os dois tipos de leitor: um membro limitado aos projetos de que
  // participa (com leitor) e a organização inteira (leitor nulo: um membro que lê tudo, ou uma
  // integração).
  private List<ProjectDetails> keysetPage(
      TenantId tenantId, IdentityId assignedReader, PageRequest<ProjectCursor> page) {
    Objects.requireNonNull(page, "page");
    guard.requireActive(tenantId);
    String sql =
        FROM_ORGANIZATION
            + ReadableProjects.predicate(
                assignedReader != null ? ProjectReadScope.ASSIGNED : ProjectReadScope.ORGANIZATION)
            + (page.after().isPresent() ? AFTER_POSITION : "")
            + NEWEST_FIRST;
    JdbcClient.StatementSpec statement =
        jdbc.sql(sql).param("tenantId", tenantId.value()).param("rows", page.rowsToRead());
    if (assignedReader != null) {
      statement = statement.param("reader", assignedReader.value());
    }
    if (page.after().isPresent()) {
      ProjectCursor after = page.after().get();
      statement =
          statement
              .param("createdAt", OffsetDateTime.ofInstant(after.createdAt(), ZoneOffset.UTC))
              .param("id", after.id().value());
    }
    return statement.query((row, number) -> ProjectRows.details(row)).list();
  }

  @Override
  public Optional<VisibleProject> find(TenantId tenantId, ProjectId projectId, IdentityId reader) {
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(reader, "reader");
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("id", projectId.value())
        .param("reader", reader.value())
        .query((row, number) ->
            new VisibleProject(ProjectRows.details(row), row.getBoolean("reader_assigned")))
        .optional();
  }

  @Override
  public Optional<ProjectDetails> findInOrganization(TenantId tenantId, ProjectId projectId) {
    Objects.requireNonNull(projectId, "projectId");
    guard.requireActive(tenantId);
    return jdbc.sql(FIND_IN_ORGANIZATION)
        .param("tenantId", tenantId.value())
        .param("id", projectId.value())
        .query((row, number) -> ProjectRows.details(row))
        .optional();
  }
}
