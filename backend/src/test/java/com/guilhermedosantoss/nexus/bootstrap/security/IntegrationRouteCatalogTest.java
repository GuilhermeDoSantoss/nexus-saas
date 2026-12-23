package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** The integration API's capability catalog and its invariants ({@code IAM-03}). */
class IntegrationRouteCatalogTest {

  /**
   * Tripwire. A business route opened by a scope alone would answer for whichever organization the
   * caller names in the path: the scope says what, not where. The first route may only be added by
   * a handler that resolves its organization through the service principal's link (an {@code
   * IntegrationAccess} parameter, {@code IAM-05}); change this test only in that change.
   */
  @Test
  void productionOpensNoBusinessRouteUntilServicePrincipalsAreBoundToTenants() {
    assertThat(new IntegrationApiAuthorizationConfiguration().integrationRouteCatalog().routes())
        .isEmpty();
  }

  /** Read capabilities only; a write scope needs an approved functional need first. */
  @Test
  void onlyTheApprovedReadScopesExist() {
    assertThat(Arrays.stream(IntegrationScope.values()).map(IntegrationScope::value))
        .containsExactly("projects:read", "tasks:read");
  }

  @Test
  void eachScopeMapsToTheAuthorityTheResourceServerDerives() {
    assertThat(IntegrationScope.PROJECTS_READ.authority()).isEqualTo("SCOPE_projects:read");
    assertThat(IntegrationScope.TASKS_READ.authority()).isEqualTo("SCOPE_tasks:read");
  }

  @Test
  void aRouteMustLiveUnderTheIntegrationApi() {
    assertThatThrownBy(() ->
            new IntegrationRoute(HttpMethod.GET, "/app/api/v1/x", IntegrationScope.TASKS_READ))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new IntegrationRoute(HttpMethod.GET, "/api/v1/", IntegrationScope.TASKS_READ))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new IntegrationRoute(null, "/api/v1/x", IntegrationScope.TASKS_READ))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new IntegrationRoute(HttpMethod.GET, "/api/v1/x", null))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  void theCatalogCannotBeChangedAfterCreation() {
    List<IntegrationRoute> routes =
        new ArrayList<>(
            List.of(
                new IntegrationRoute(HttpMethod.GET, "/api/v1/x", IntegrationScope.TASKS_READ)));
    IntegrationRouteCatalog catalog = new IntegrationRouteCatalog(routes);

    routes.clear();

    assertThat(catalog.routes()).hasSize(1);
    assertThatThrownBy(() -> catalog.routes().clear())
        .isInstanceOf(UnsupportedOperationException.class);
  }
}
