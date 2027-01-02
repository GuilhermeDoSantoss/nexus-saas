package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * O que as leituras da API de integração ({@code API-07}) têm em comum, e por que não precisam de
 * uma decisão da matriz.
 *
 * <p>O scope da operação ({@code projects:read} ou {@code tasks:read}) é exigido pela cadeia de
 * segurança, a partir de um catálogo fechado; a organização é resolvida contra o vínculo ativo do
 * principal, nesta requisição, pelo resolvedor de acesso da integração, que também recusa uma
 * organização suspensa. Uma integração não tem papel: age pela organização e a lê inteira, como
 * OWNER e ADMIN. Toda leitura roda pela transação de integração, só de leitura, sobre as mesmas
 * consultas com que a API do navegador pagina ({@code API-02}), então um parceiro e uma pessoa com
 * a mesma visão veem os mesmos projetos, na mesma ordem e com as mesmas regras de cursor.
 */
final class IntegrationProjectReading {

  private IntegrationProjectReading() {}

  /**
   * Exige que o projeto exista na organização antes de as tarefas dele serem lidas, para uma rota
   * de tarefas responder {@code project.not_found} para um projeto de outra organização, como a API
   * do navegador. Tem de rodar dentro da transação de leitura que depois lê as tarefas.
   */
  static void requireProject(ProjectQueries projects, TenantId tenantId, ProjectId projectId) {
    projects.findInOrganization(tenantId, projectId).orElseThrow(ProjectNotFoundException::new);
  }
}
