package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Os membros que participam dos projetos ({@code project_members}, PRJ-05).
 *
 * <p>Todo método roda dentro de uma transação de tenant de {@code tenantId} e falha fora de uma; as
 * escritas precisam da de escrita. <b>Contrato de locks:</b> quem grava travou a membership do alvo
 * (compartilhada, ou para atualização quando a termina) antes de gravar e, menos no fim de uma
 * membership, travou primeiro a linha do projeto. É o lock da membership que impede uma
 * participação de ser gravada para uma membership que está sendo revogada, e o contrário.
 */
public interface ProjectAssignments {

  /**
   * Grava a participação; nada acontece se ela já existe.
   *
   * @return {@code true} se foi gravada agora
   */
  boolean assign(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * Retira a participação; nada acontece se não há nenhuma.
   *
   * @return {@code true} se uma foi retirada
   */
  boolean unassign(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * Retira todas as participações de {@code member} na organização, projetos arquivados incluídos:
   * o que sobra de uma membership que terminou.
   *
   * @return os projetos de que ele participava, na ordem do identificador
   */
  List<ProjectId> unassignEverywhere(TenantId tenantId, IdentityId member);

  /**
   * Se {@code member} participa do projeto. Vale até a confirmação quando quem chama tem o lock do
   * projeto e o da membership do membro, como todo mundo que grava participações os pega (ADR-006).
   */
  boolean isParticipant(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * Até {@link PageRequest#rowsToRead()} participantes do projeto, na ordem da identidade,
   * estritamente depois da posição da página.
   */
  List<ProjectMember> members(TenantId tenantId, ProjectId projectId, PageRequest<IdentityId> page);
}
