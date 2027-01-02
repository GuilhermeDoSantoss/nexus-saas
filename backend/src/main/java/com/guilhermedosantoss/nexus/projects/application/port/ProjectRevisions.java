package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Optional;

/**
 * A revisão do nome e da descrição de um projeto (PRJ-03) e o arquivamento dele (PRJ-04).
 *
 * <p>Todo método roda dentro da transação de tenant de escrita da organização do projeto e falha
 * fora de uma.
 *
 * <p><b>Ordem de locks.</b> {@link #lockForChange} pega primeiro a linha do projeto, antes de quem
 * chama travar a própria membership: a ordem global da ADR-006 põe {@code projects} antes de {@code
 * memberships}, e {@code memberships} antes de {@code project_members} e {@code tasks}. Todo fluxo
 * que muda os participantes de um projeto (PRJ-05) também tem de travar primeiro a linha do
 * projeto; é isso que mantém a participação lida aqui válida até a confirmação, sem travar a
 * própria linha dela.
 */
public interface ProjectRevisions {

  /**
   * O projeto, travado contra mudanças simultâneas até a transação terminar, e se {@code changer}
   * participa dele; vazio quando nenhum projeto da organização tem esse identificador.
   */
  Optional<LockedProject> lockForChange(TenantId tenantId, ProjectId projectId, IdentityId changer);

  /**
   * Grava o nome e a descrição revistos, só se a versão gravada ainda é {@code readVersion}: a
   * comparação faz parte da própria atualização, então nenhuma mudança se perde em silêncio. É o
   * banco que avança a versão e a data da mudança.
   *
   * @return a nova versão e a data da mudança, ou vazio quando a versão não correspondia mais
   */
  Optional<Revision> revise(Project revised, long readVersion);

  /**
   * O projeto com lock compartilhado e a participação de quem grava, para uma mudança nas tarefas
   * dele ({@code TSK-02}): outros que gravam tarefas do mesmo projeto passam, enquanto uma mudança
   * ou um arquivamento do projeto (que o travam para atualização) esperam até esta transação
   * terminar. É isso que impede uma tarefa de ser gravada num projeto arquivado nesse meio-tempo. O
   * limite da espera é o mesmo de {@link #lockForChange}.
   *
   * @return vazio quando nenhum projeto da organização tem esse identificador
   */
  Optional<LockedProject> lockAgainstArchive(
      TenantId tenantId, ProjectId projectId, IdentityId writer);

  /**
   * Grava o arquivamento de um projeto, só se a versão gravada ainda é {@code readVersion}. É o
   * banco que carimba quando ele foi arquivado e avança a versão e a data da mudança.
   *
   * @return a nova versão e a data da mudança, ou vazio quando a versão não correspondia mais
   */
  Optional<Revision> archive(Project archived, long readVersion);

  /**
   * Um projeto lido para ser mudado.
   *
   * @param project o projeto gravado
   * @param version a versão gravada dele
   * @param createdAt a hora do banco na criação dele
   * @param updatedAt a hora do banco na última revisão dele
   * @param changerAssigned se o membro que o muda participa dele
   */
  record LockedProject(
      Project project,
      long version,
      Instant createdAt,
      Instant updatedAt,
      boolean changerAssigned) {}

  /**
   * O que o banco gravou de uma revisão.
   *
   * @param version a nova versão
   * @param updatedAt a hora do banco na revisão
   */
  record Revision(long version, Instant updatedAt) {}
}
