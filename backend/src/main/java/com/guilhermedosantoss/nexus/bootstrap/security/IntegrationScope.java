package com.guilhermedosantoss.nexus.bootstrap.security;

/**
 * Capabilities a service principal can be granted on the integration API ({@code IAM-01}, {@code
 * IAM-03}).
 *
 * <p>Each constant is an OAuth2 scope declared in the identity provider (realm file {@code
 * infra/keycloak/realm/nexus-realm.json}) and requested by the client in the client credentials
 * grant. A scope names <em>what</em> the client may do; it never says <em>in which
 * organization</em>. The organization comes from the route and must be checked against the service
 * principal's persisted binding ({@code IAM-05}), so a token carrying {@code projects:read} can
 * never read the projects of every organization by itself.
 *
 * <p>Only read capabilities exist. They are the minimum the first enterprise integration needs (the
 * partner system reads projects and tasks). Write scopes are added only with an approved functional
 * need and the route that uses them; adding one here without that review would let the identity
 * provider issue a capability nobody authorized.
 *
 * <p>The value is compared exactly: {@code projects:read} does not imply {@code projects:read:all},
 * {@code projects:write} or anything else, and there is no hierarchy between scopes.
 */
public enum IntegrationScope {
  /** Read the projects of an organization the service principal is bound to. */
  PROJECTS_READ("projects:read"),
  /** Read the tasks of an organization the service principal is bound to. */
  TASKS_READ("tasks:read");

  /** Spring Security turns each value of the {@code scope} claim into this kind of authority. */
  private static final String AUTHORITY_PREFIX = "SCOPE_";

  private final String value;

  IntegrationScope(String value) {
    this.value = value;
  }

  /** The scope exactly as the identity provider issues it in the {@code scope} claim. */
  public String value() {
    return value;
  }

  /** The granted authority the resource server derives from the scope. */
  public String authority() {
    return AUTHORITY_PREFIX + value;
  }
}
