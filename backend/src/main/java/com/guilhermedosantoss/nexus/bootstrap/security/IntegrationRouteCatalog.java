package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.List;

/**
 * Every operation of the integration API that a service principal may call, with the scope each one
 * requires ({@code IAM-03}). Anything not listed is denied, even with a valid token.
 *
 * <p>Why a closed list instead of {@code authenticated()}: with {@code authenticated()}, the moment
 * a controller is added under {@code /api/v1} it is reachable by every valid token, whatever the
 * token was issued for. With the list, a new route is unreachable until someone declares which
 * capability opens it, and that declaration is reviewed with the route.
 *
 * <p><b>Production holds no route yet, deliberately.</b> A scope says what a client may do, not in
 * which organization. The organization comes from the service principal's link ({@code IAM-05}): a
 * route is safe only if its handler declares an {@code IntegrationAccess}, resolved against that
 * link. No business operation of the integration API exists yet (projects and tasks), and {@code
 * IntegrationRouteCatalogTest} fails if a route is added here, so whoever adds the first one
 * reviews that it resolves its organization through the link.
 *
 * @param routes the declared operations, in evaluation order
 */
public record IntegrationRouteCatalog(List<IntegrationRoute> routes) {

  public IntegrationRouteCatalog {
    routes = List.copyOf(routes);
  }

  /** The production catalog: no integration operation exists yet. */
  public static IntegrationRouteCatalog production() {
    return new IntegrationRouteCatalog(List.of());
  }
}
