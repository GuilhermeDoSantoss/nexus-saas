package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.dto.WorkIndicators;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.LocalDate;

/**
 * Conta projetos e tarefas para o resumo de uma organização ({@code WEB-05}).
 *
 * <p>Roda dentro da transação de tenant da organização. Quais projetos contam é decisão da
 * aplicação ({@link ProjectReadScope}), a mesma que a lista de projetos recebe; esta porta só a
 * traduz, então os números nunca podem incluir um projeto que a lista esconderia.
 */
public interface WorkIndicatorQueries {

  /**
   * Os indicadores dos projetos de {@code scope}, contados pelo banco num comando só: nenhum
   * projeto ou tarefa é carregado, seja qual for o tamanho da organização, e todos os números
   * descrevem o mesmo instante.
   *
   * @param tenantId a organização; a transação tem de estar ligada a ela
   * @param reader o membro que lê; só {@link ProjectReadScope#ASSIGNED} olha para ele
   * @param scope quais projetos quem lê pode ler
   * @param today o dia de quem lê: uma tarefa aberta está atrasada quando o prazo dela é anterior a
   *     ele
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code tenantId}
   */
  WorkIndicators indicators(
      TenantId tenantId, IdentityId reader, ProjectReadScope scope, LocalDate today);
}
