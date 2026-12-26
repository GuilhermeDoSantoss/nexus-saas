package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.Objects;
import org.springframework.http.HttpMethod;

/**
 * One operation of the integration API and the single scope it requires.
 *
 * <p>The method is part of the rule on purpose: a read scope must never open a write on the same
 * path. The pattern must live under {@code /api/v1/}, the only surface whose chain evaluates these
 * rules; a pattern elsewhere would silently protect nothing.
 *
 * @param method the HTTP method of the operation
 * @param pathPattern a Spring {@code PathPattern} (the syntax Spring Security 7 request matchers
 *     use, such as {@code /api/v1/organizations/{tenantId}/projects}) under {@code /api/v1/}
 * @param requiredScope the capability the token must carry
 */
public record IntegrationRoute(
    HttpMethod method, String pathPattern, IntegrationScope requiredScope) {

  static final String API_PREFIX = "/api/v1/";

  /**
   * Validates the rule.
   *
   * @throws NullPointerException if any component is null
   * @throws IllegalArgumentException if the pattern is outside the integration API
   */
  public IntegrationRoute {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(pathPattern, "pathPattern");
    Objects.requireNonNull(requiredScope, "requiredScope");
    if (!pathPattern.startsWith(API_PREFIX) || pathPattern.length() == API_PREFIX.length()) {
      throw new IllegalArgumentException("Integration routes live under " + API_PREFIX);
    }
  }
}
