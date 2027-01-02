package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** O catálogo de capacidades da API de integração e os invariantes dele ({@code IAM-03}). */
class IntegrationRouteCatalogTest {

  /**
   * Armadilha. Uma rota de negócio aberta só por um scope responderia pela organização que quem
   * chama nomeasse no caminho, fosse qual fosse: o scope diz o quê, e não onde. A produção abre
   * exatamente as quatro leituras de {@code API-07}, cada uma atendida com um {@code
   * IntegrationAccess} resolvido pelo vínculo do service principal ({@code
   * IntegrationProjectApiHttpIntegrationTest} confere quem as atende). Uma rota nova, um método de
   * escrita ou um scope mais amplo muda esta lista e, com ela, este teste, na mesma mudança
   * revisada.
   */
  @Test
  void productionOpensExactlyTheFourReadsOfProjectsAndTasks() {
    assertThat(new IntegrationApiAuthorizationConfiguration().integrationRouteCatalog().routes())
        .containsExactly(
            new IntegrationRoute(
                HttpMethod.GET,
                "/api/v1/organizations/{tenantId}/projects",
                IntegrationScope.PROJECTS_READ),
            new IntegrationRoute(
                HttpMethod.GET,
                "/api/v1/organizations/{tenantId}/projects/{projectId}",
                IntegrationScope.PROJECTS_READ),
            new IntegrationRoute(
                HttpMethod.GET,
                "/api/v1/organizations/{tenantId}/projects/{projectId}/tasks",
                IntegrationScope.TASKS_READ),
            new IntegrationRoute(
                HttpMethod.GET,
                "/api/v1/organizations/{tenantId}/projects/{projectId}/tasks/{taskId}",
                IntegrationScope.TASKS_READ));
  }

  /**
   * Só capacidades de leitura; um scope de escrita precisa antes de uma necessidade funcional
   * aprovada.
   */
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
