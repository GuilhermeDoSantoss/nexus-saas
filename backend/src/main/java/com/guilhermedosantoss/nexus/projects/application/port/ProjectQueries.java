package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;

/**
 * Lê projetos para listar e mostrar (PRJ-02).
 *
 * <p>Todo método roda dentro da transação de tenant de {@code tenantId}; o Row-Level Security
 * mantém toda linha nessa organização. Para quem um projeto é visível é decisão da aplicação
 * ({@link ProjectReadScope}, ou o fato da participação devolvido por {@link #find}); esta porta a
 * traduz em predicados e nunca a decide.
 */
public interface ProjectQueries {

  /**
   * Até {@link PageRequest#rowsToRead()} projetos de {@code scope}, do mais recente ao mais antigo,
   * estritamente depois da posição da página: o predicado de visibilidade faz parte da mesma
   * consulta, então a página é cortada só de projetos que podem ser lidos, e quem lê nunca recebe
   * uma página curta porque outros foram escondidos. Nenhuma consulta de contagem é feita.
   *
   * @param reader o membro que lê; só {@link ProjectReadScope#ASSIGNED} olha para ele
   */
  List<ProjectDetails> page(
      TenantId tenantId,
      IdentityId reader,
      ProjectReadScope scope,
      PageRequest<ProjectCursor> page);

  /**
   * O projeto e se {@code reader} participa dele, num comando só; vazio quando nenhum projeto da
   * organização tem esse identificador. Quem chama decide a visibilidade a partir do fato.
   */
  Optional<VisibleProject> find(TenantId tenantId, ProjectId projectId, IdentityId reader);

  /**
   * Até {@link PageRequest#rowsToRead()} projetos da organização inteira, do mais recente ao mais
   * antigo, estritamente depois da posição da página: a leitura de uma integração ({@code API-07}),
   * que age pela organização e não tem participação por que filtrar.
   */
  List<ProjectDetails> organizationPage(TenantId tenantId, PageRequest<ProjectCursor> page);

  /**
   * O projeto da organização com esse identificador, sejam quais forem os participantes; vazio
   * quando a organização não tem nenhum. É a leitura de uma integração ({@code API-07}).
   */
  Optional<ProjectDetails> findInOrganization(TenantId tenantId, ProjectId projectId);

  /**
   * Um projeto e o único fato de que a matriz de permissões precisa sobre ele para quem lê.
   *
   * @param details o projeto
   * @param readerAssigned se quem lê participa dele
   */
  record VisibleProject(ProjectDetails details, boolean readerAssigned) {}
}
