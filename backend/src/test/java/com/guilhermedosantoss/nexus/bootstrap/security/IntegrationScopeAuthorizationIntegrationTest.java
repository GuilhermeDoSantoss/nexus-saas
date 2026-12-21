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
 * Scope enforcement of the real integration API chain ({@code IAM-03}).
 *
 * <p>Production declares no business route yet ({@link IntegrationRouteCatalog}), so this test
 * gives the same chain a catalog of three fixture operations, answered by handlers that exist only
 * in this test's application context: functional routes declared by the nested configuration and
 * registered through {@code @Import}, which also keeps them out of every other suite. Everything
 * else (the JWT decoder, the issuer, audience and expiry checks, the refusal handlers, the error
 * documents) is the production configuration.
 *
 * <p>What it proves: each operation opens only with its own scope, compared exactly; a read scope
 * never opens a write on the same path; an operation nobody declared is closed to every token; and
 * the two refusals stay distinct: {@code 401} when the caller is not authenticated, {@code 403}
 * with the {@code insufficient_scope} challenge when it is, but lacks the capability.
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

  /** Fixture operations: the catalog the chain enforces and the handlers behind it. */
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

  /** A valid service principal token without any capability reaches nothing. */
  @Test
  void aTokenWithoutScopeIsAuthenticatedButReachesNothing() {
    String noScope = identityProvider.validToken();

    assertInsufficientScope(http.getWithBearerToken(PROJECTS, noScope));
    assertInsufficientScope(http.getWithBearerToken(TASKS, noScope));
  }

  /** Scopes are compared exactly: no prefix, suffix, case or hierarchy grants anything. */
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

  /** The rule binds the method: a read capability never opens a write on the same path. */
  @Test
  void aReadScopeNeverOpensAWriteOnTheSamePath() {
    String both = identityProvider.tokenWithScope("projects:read tasks:read");

    assertInsufficientScope(
        http.exchange("POST", PROJECTS, Map.of("Authorization", "Bearer " + both), "{}"));
  }

  /** A handler that exists but was never declared in the catalog is closed to every token. */
  @Test
  void anUndeclaredOperationIsClosedEvenToAFullyScopedToken() {
    String both = identityProvider.tokenWithScope("projects:read tasks:read");

    assertInsufficientScope(http.getWithBearerToken(UNDECLARED, both));
  }

  /** Authentication is decided before scopes: no token, or a refused one, is 401, never 403. */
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

  /** Neither the granted nor the refused token is ever written to the logs. */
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
