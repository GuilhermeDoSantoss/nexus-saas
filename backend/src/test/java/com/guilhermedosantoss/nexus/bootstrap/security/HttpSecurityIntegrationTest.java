package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;

/**
 * Confere a base HTTP, negada por padrão, com requisições reais.
 *
 * <p>O que importa aqui é a diferença entre 401 (quem chama não foi aceito) e 403 (foi aceito, e a
 * operação não está declarada para ele): ela prova que é a validação do token, e não a falta de um
 * método que atenda a rota, que recusa quem chama.
 */
@IntegrationTest
class HttpSecurityIntegrationTest {

  private static final String INTEGRATION_API_ROUTE = "/api/v1/route-that-does-not-exist";

  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  HttpSecurityIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  /**
   * A prova de que se nega por padrão. A lista mistura endereços que não existem (a documentação da
   * API, um console do operador) com uma leitura do endereço das notificações de pagamento, de que
   * só o envio tem uma cadeia própria, com o caminho de erro do contêiner e com um nome de arquivo
   * do build da interface, que não é um endereço do catálogo de páginas. Nenhum tem uma cadeia de
   * filtros para este pedido, então todos têm de terminar na última. As rotas do navegador ({@code
   * /app/**}) têm a própria cadeia e as próprias provas em {@code BrowserLoginIntegrationTest}; as
   * páginas da interface têm as delas em {@code StaticPageDeliveryIntegrationTest}. Um 404 aqui
   * significaria que a requisição chegou ao despacho, ou seja, que dá para sondar rotas sem
   * autenticação.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/index.html",
        "/console/api/v1/organizations",
        "/webhooks/payments/pagbank",
        "/error",
        "/v3/api-docs"
      })
  void routesWithoutAnExplicitRuleAreDeniedToAnonymousCallers(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  /**
   * A cadeia de gerência nega tudo, menos as três sondas, então a resposta não depende de quais
   * endpoints do actuator estão expostos: {@code /actuator/health/db} é do endpoint de saúde
   * exposto e mesmo assim é recusado.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/actuator",
        "/actuator/env",
        "/actuator/beans",
        "/actuator/configprops",
        "/actuator/heapdump",
        "/actuator/metrics",
        "/actuator/prometheus",
        "/actuator/health/db"
      })
  void operationalEndpointsOtherThanTheProbesAreDenied(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
  }

  /**
   * Protege o motivo de a proteção de CSRF estar desligada nas cadeias sem estado (ver {@code
   * HttpSecurityConfiguration}): com o filtro de CSRF ligado, cada requisição anônima que muda
   * estado criava uma sessão HTTP. A requisição tem de ser recusada e não deixar estado nenhum.
   * {@code /} é a página de entrada para {@code GET}; qualquer outro método nele é uma rota
   * desconhecida.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {"/", "/console/api/v1/organizations", "/actuator/health", "/actuator/env"})
  void anonymousStateChangingRequestIsDeniedWithoutCreatingServerSideState(String path) {
    HttpResponse<String> response = http.post(path, "{}");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    // Uma sessão criada para uma requisição anônima deixaria qualquer um esgotar a memória do
    // servidor.
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  @Test
  void integrationApiRejectsRequestWithoutToken() {
    HttpResponse<String> response = http.get(INTEGRATION_API_ROUTE);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValueSatisfying(challenge -> assertThat(challenge).startsWith("Bearer"));
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  @Test
  void integrationApiRejectsStateChangingRequestWithoutToken() {
    HttpResponse<String> response = http.post(INTEGRATION_API_ROUTE, "{}");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  /**
   * O controle positivo de todo teste de recusa abaixo: aceito o token, a mesma rota responde 403
   * (autenticado, mas sem operação declarada), então um 401 em outro lugar é causado pela validação
   * do token, e não pela autorização.
   */
  @Test
  void integrationApiAcceptsTokenWithValidSignatureIssuerAudienceAndExpiry() {
    HttpResponse<String> response =
        http.getWithBearerToken(INTEGRATION_API_ROUTE, identityProvider.validToken());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.access_denied");
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValue("Bearer error=\"insufficient_scope\"");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  /**
   * Só existem as operações declaradas ({@code API-07}: quatro leituras sob {@code
   * /organizations/{tenantId}/projects}); qualquer outro caminho continua negado, mesmo para um
   * token que tem todas as capacidades, seja qual for a organização ou o recurso que o caminho
   * nomeie.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/v1/organizations/6f1c2a43-8a8e-4d3b-9a50-3c0b9e2f4a11/tasks",
        "/api/v1/organizations/6f1c2a43-8a8e-4d3b-9a50-3c0b9e2f4a11",
        "/api/v1/projects",
        "/api/v1/tasks"
      })
  void aFullyScopedTokenReachesNoUndeclaredRoute(String path) {
    HttpResponse<String> response =
        http.getWithBearerToken(path, identityProvider.tokenWithScope("projects:read tasks:read"));

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.access_denied");
  }

  /**
   * Uma leitura declarada, com todas as capacidades, ainda não chega a nenhuma organização a que o
   * cliente não está vinculado ({@code IAM-05}): o scope diz o quê, o vínculo diz onde.
   */
  @Test
  void aFullyScopedTokenReachesNoOrganizationItIsNotLinkedTo() {
    HttpResponse<String> response =
        http.getWithBearerToken(
            "/api/v1/organizations/6f1c2a43-8a8e-4d3b-9a50-3c0b9e2f4a11/projects",
            identityProvider.tokenWithScope("projects:read tasks:read"));

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("tenant.not_found");
  }

  @Test
  void integrationApiRejectsExpiredToken() {
    assertRejected(identityProvider.expiredToken());
  }

  @Test
  void integrationApiRejectsTokenFromAnotherIssuer() {
    assertRejected(identityProvider.tokenFromIssuer("https://attacker.test.invalid/realms/nexus"));
  }

  @Test
  void integrationApiRejectsTokenIssuedForAnotherAudience() {
    assertRejected(identityProvider.tokenForAudience("another-api"));
  }

  @Test
  void integrationApiRejectsTokenSignedByUntrustedKey() {
    assertRejected(identityProvider.tokenSignedByUntrustedKey());
  }

  @Test
  void integrationApiRejectsUnsignedToken() {
    assertRejected(identityProvider.unsignedToken());
  }

  @Test
  void integrationApiRejectsMalformedToken() {
    assertRejected("not-a-jwt");
  }

  /**
   * Toda superfície que responde JSON leva os cabeçalhos de segurança de uma API JSON (SEC-02), no
   * sucesso e na recusa: uma rota de cada uma de quatro cadeias de filtros (sonda de saúde, API de
   * integração, API do navegador e a última). A cadeia das páginas tem a política dos documentos
   * ({@code StaticPageDeliveryIntegrationTest}), e a das notificações de pagamento tem as próprias
   * provas.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {"/actuator/health", INTEGRATION_API_ROUTE, "/app/api/v1/session", "/index.html"})
  void everySurfaceCarriesTheSecurityHeadersOfAJsonApi(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("DENY");
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(cacheControl -> assertThat(cacheControl).contains("no-store"));
    assertThat(response.headers().firstValue("Content-Security-Policy"))
        .hasValue(
            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
    assertThat(response.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
    assertThat(response.headers().firstValue("Cross-Origin-Resource-Policy"))
        .hasValue("same-origin");
    // O HSTS só é escrito numa requisição que chegou por HTTPS; o TLS termina antes da aplicação.
    assertThat(response.headers().firstValue("Strict-Transport-Security")).isEmpty();
  }

  /**
   * Um token recusado recebe o desafio bearer padrão e um documento de erro fixo. O corpo é o mesmo
   * para todo motivo de recusa, então não serve para descobrir qual conferência falhou.
   */
  private void assertRejected(String token) {
    HttpResponse<String> response = http.getWithBearerToken(INTEGRATION_API_ROUTE, token);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValueSatisfying(challenge -> assertThat(challenge).startsWith("Bearer"));
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("auth.invalid_token");
    assertThat(problem.detail())
        .isEqualTo("The access token is malformed, expired or not valid for this API.");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }
}
