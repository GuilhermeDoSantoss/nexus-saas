package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.List;
import org.springframework.http.HttpMethod;

/**
 * Every operation of the integration API that a service principal may call, with the scope each one
 * requires ({@code IAM-03}). Anything not listed is denied, even with a valid token.
 *
 * <p>Why a closed list instead of {@code authenticated()}: with {@code authenticated()}, the moment
 * a controller is added under {@code /api/v1} it is reachable by every valid token, whatever the
 * token was issued for. With the list, a new route is unreachable until someone declares which
 * capability opens it, and that declaration is reviewed with the route.
 *
 * <p><b>A route is safe only with its organization from the link.</b> A scope says what a client
 * may do, not in which organization. The organization comes from the service principal's link
 * ({@code IAM-05}): every handler of a route listed here declares an {@code IntegrationAccess},
 * resolved against that link at each request. Production lists the four reads of projects and tasks
 * ({@code API-07}), all {@code GET}; {@code IntegrationRouteCatalogTest} pins the exact list, so a
 * new route, or a write, cannot appear without a reviewed change of that test.
 *
 * @param routes the declared operations, in evaluation order
 */
public record IntegrationRouteCatalog(List<IntegrationRoute> routes) {

  public IntegrationRouteCatalog {
    routes = List.copyOf(routes);
  }

  /** The production catalog: the reads of projects and tasks, nothing else ({@code API-07}). */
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
