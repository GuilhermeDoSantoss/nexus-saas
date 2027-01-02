package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.List;
import org.springframework.http.HttpMethod;

/**
 * Toda operação da API de integração que um service principal pode chamar, com o scope que cada uma
 * exige ({@code IAM-03}). O que não está na lista é negado, mesmo com um token válido.
 *
 * <p>Por que uma lista fechada, e não {@code authenticated()}: com ele, no momento em que um
 * controller fosse acrescentado sob {@code /api/v1}, todo token válido o alcançaria, para o que
 * quer que tivesse sido emitido. Com a lista, uma rota nova fica inalcançável até alguém declarar
 * qual capacidade a abre, e essa declaração é revisada junto com a rota.
 *
 * <p><b>Uma rota só é segura com a organização vinda do vínculo.</b> Um scope diz o que um cliente
 * pode fazer, não em qual organização. A organização vem do vínculo do service principal ({@code
 * IAM-05}): todo handler de uma rota listada aqui declara um {@code IntegrationAccess}, resolvido
 * contra esse vínculo a cada requisição. A produção lista as quatro leituras de projetos e tarefas
 * ({@code API-07}), todas {@code GET}; {@code IntegrationRouteCatalogTest} fixa a lista exata,
 * então uma rota nova, ou uma escrita, não pode aparecer sem uma mudança revisada desse teste.
 *
 * @param routes as operações declaradas, na ordem de avaliação
 */
public record IntegrationRouteCatalog(List<IntegrationRoute> routes) {

  public IntegrationRouteCatalog {
    routes = List.copyOf(routes);
  }

  /** O catálogo de produção: as leituras de projetos e tarefas, e nada mais ({@code API-07}). */
  public static IntegrationRouteCatalog production() {
    String projects = "/api/v1/organizations/{tenantId}/projects";
    String project = projects + "/{projectId}";
    String tasks = project + "/tasks";
    return new IntegrationRouteCatalog(
        List.of(
            new IntegrationRoute(HttpMethod.GET, projects, IntegrationScope.PROJECTS_READ),
            new IntegrationRoute(HttpMethod.GET, project, IntegrationScope.PROJECTS_READ),
            new IntegrationRoute(HttpMethod.GET, tasks, IntegrationScope.TASKS_READ),
            new IntegrationRoute(
                HttpMethod.GET, tasks + "/{taskId}", IntegrationScope.TASKS_READ)));
  }
}
