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
 * which organization. Until a service principal is bound to its tenant ({@code IAM-05}) and the
 * route resolves the tenant through that binding ({@code ISO-06}), any business route would answer
 * for whichever organization the caller names. {@code IntegrationRouteCatalogTest} fails if a route
 * is added here, so the binding cannot be forgotten by the person who adds the first one.
 *
 * @param routes the declared operations, in evaluation order
 */
public record IntegrationRouteCatalog(List<IntegrationRoute> routes) {

  public IntegrationRouteCatalog {
    routes = List.copyOf(routes);
  }

  /** The production catalog: no business route until service principals are bound to tenants. */
  public static IntegrationRouteCatalog production() {
    return new IntegrationRouteCatalog(List.of());
  }
}
