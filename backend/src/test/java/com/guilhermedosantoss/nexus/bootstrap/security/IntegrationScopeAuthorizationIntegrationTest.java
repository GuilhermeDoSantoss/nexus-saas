package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * A exigência de scope na cadeia real da API de integração ({@code IAM-03}).
 *
 * <p>Para testar as regras da cadeia separadas das leituras de produção ({@code API-07}), este
 * teste dá à mesma cadeia um catálogo de três operações de exemplo, atendidas por métodos que só
 * existem no contexto de aplicação dele: rotas funcionais declaradas pela configuração aninhada e
 * registradas por {@code @Import}, o que também as mantém fora de toda outra suíte. Todo o resto (o
 * decodificador de JWT, as conferências de emissor, audiência e validade, quem trata as recusas, os
 * documentos de erro) é a configuração de produção.
 *
 * <p>O que prova: cada operação só abre com o próprio scope, comparado exatamente; um scope de
 * leitura nunca abre uma escrita no mesmo caminho; uma operação que ninguém declarou está fechada
 * para todo token; e as duas recusas continuam distintas: {@code 401} quando quem chama não está
 * autenticado, {@code 403} com o desafio {@code insufficient_scope} quando está, mas não tem a
 * capacidade.
 */
@IntegrationTest
@Import(IntegrationScopeAuthorizationIntegrationTest.FixtureRoutes.class)
@ExtendWith(OutputCaptureExtension.class)
class IntegrationScopeAuthorizationIntegrationTest {

  private static final String PROJECTS = "/api/v1/fixtures/projects";
  private static final String TASKS = "/api/v1/fixtures/tasks";
  private static final String UNDECLARED = "/api/v1/fixtures/undeclared";

  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  IntegrationScopeAuthorizationIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  /** As operações de exemplo: o catálogo que a cadeia impõe e quem as atende por trás dele. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixtureRoutes {

    @Bean
    @Primary
    IntegrationRouteCatalog fixtureCatalog() {
      return new IntegrationRouteCatalog(
          List.of(
              new IntegrationRoute(HttpMethod.GET, PROJECTS, IntegrationScope.PROJECTS_READ),
              new IntegrationRoute(HttpMethod.GET, TASKS, IntegrationScope.TASKS_READ)));
    }

    @Bean
    RouterFunction<ServerResponse> fixtureHandlers() {
      return RouterFunctions.route()
          .GET(PROJECTS, request -> ServerResponse.ok().body("projects"))
          .POST(PROJECTS, request -> ServerResponse.ok().body("created"))
          .GET(TASKS, request -> ServerResponse.ok().body("tasks"))
          .GET(UNDECLARED, request -> ServerResponse.ok().body("undeclared"))
          .build();
    }
  }

  @Test
  void eachReadScopeOpensOnlyItsOwnOperation() {
    String projectsOnly = identityProvider.tokenWithScope("projects:read");
    String tasksOnly = identityProvider.tokenWithScope("tasks:read");

    assertGranted(PROJECTS, projectsOnly, "projects");
    assertInsufficientScope(http.getWithBearerToken(TASKS, projectsOnly));
    assertGranted(TASKS, tasksOnly, "tasks");
    assertInsufficientScope(http.getWithBearerToken(PROJECTS, tasksOnly));
  }

  @Test
  void bothScopesOpenBothOperations() {
    String both = identityProvider.tokenWithScope("projects:read tasks:read");

    assertGranted(PROJECTS, both, "projects");
    assertGranted(TASKS, both, "tasks");
  }

  /** Um token válido de service principal, sem capacidade nenhuma, não chega a nada. */
  @Test
  void aTokenWithoutScopeIsAuthenticatedButReachesNothing() {
    String noScope = identityProvider.validToken();

    assertInsufficientScope(http.getWithBearerToken(PROJECTS, noScope));
    assertInsufficientScope(http.getWithBearerToken(TASKS, noScope));
  }

  /**
   * Os scopes são comparados exatamente: nenhum prefixo, sufixo, maiúscula ou hierarquia concede
   * nada.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "projects:write",
        "projects:read:all",
        "projects",
        "PROJECTS:READ",
        "project:read",
        "projects:readx",
        "openid profile email"
      })
  void onlyTheExactScopeOpensTheOperation(String scopeClaim) {
    assertInsufficientScope(
        http.getWithBearerToken(PROJECTS, identityProvider.tokenWithScope(scopeClaim)));
  }

  /** A regra amarra o método: uma capacidade de leitura nunca abre uma escrita no mesmo caminho. */
  @Test
  void aReadScopeNeverOpensAWriteOnTheSamePath() {
    String both = identityProvider.tokenWithScope("projects:read tasks:read");

    assertInsufficientScope(
        http.exchange("POST", PROJECTS, Map.of("Authorization", "Bearer " + both), "{}"));
  }

  /** Uma rota que existe e nunca foi declarada no catálogo está fechada para todo token. */
  @Test
  void anUndeclaredOperationIsClosedEvenToAFullyScopedToken() {
    String both = identityProvider.tokenWithScope("projects:read tasks:read");

    assertInsufficientScope(http.getWithBearerToken(UNDECLARED, both));
  }

  /**
   * A autenticação é decidida antes dos scopes: sem token, ou com um recusado, é 401, nunca 403.
   */
  @Test
  void aMissingOrRefusedTokenIsUnauthenticatedNotForbidden() {
    HttpResponse<String> missing = http.get(PROJECTS);
    HttpResponse<String> expired =
        http.getWithBearerToken(PROJECTS, identityProvider.expiredTokenWithScope("projects:read"));
    HttpResponse<String> otherAudience =
        http.getWithBearerToken(
            PROJECTS, identityProvider.tokenWithScopeForAudience("projects:read", "nexus-bff"));

    assertThat(missing.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(missing).code()).isEqualTo("auth.authentication_required");
    for (HttpResponse<String> refused : List.of(expired, otherAudience)) {
      assertThat(refused.statusCode()).isEqualTo(401);
      assertThat(ProblemDocument.of(refused).code()).isEqualTo("auth.invalid_token");
      assertThat(refused.headers().firstValue("WWW-Authenticate"))
          .hasValue("Bearer error=\"invalid_token\"");
    }
  }

  /** Nem o token aceito nem o recusado são jamais escritos nos logs. */
  @Test
  void noTokenReachesTheLogs(CapturedOutput output) {
    String granted = identityProvider.tokenWithScope("projects:read");
    String refused = identityProvider.tokenWithScope("tasks:read");

    http.getWithBearerToken(PROJECTS, granted);
    http.getWithBearerToken(PROJECTS, refused);

    String signatureOfGranted = granted.substring(granted.lastIndexOf('.') + 1);
    String signatureOfRefused = refused.substring(refused.lastIndexOf('.') + 1);
    assertThat(output.getAll()).doesNotContain(signatureOfGranted, signatureOfRefused);
  }

  private void assertGranted(String path, String token, String body) {
    HttpResponse<String> response = http.getWithBearerToken(path, token);

    assertThat(response.statusCode()).as("%s", path).isEqualTo(200);
    assertThat(response.body()).isEqualTo(body);
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }

  private static void assertInsufficientScope(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.access_denied");
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValue("Bearer error=\"insufficient_scope\"");
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }
}
