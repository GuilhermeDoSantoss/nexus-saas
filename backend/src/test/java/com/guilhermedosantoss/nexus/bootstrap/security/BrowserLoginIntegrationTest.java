package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.URI;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O login do navegador no backend-for-frontend, de ponta a ponta por HTTP ({@code IAM-02}, {@code
 * IAM-04}).
 *
 * <p>A aplicação roda sem mudança: cadeia de filtros real, troca de token real por HTTP, validação
 * real do ID token, registro real da identidade no PostgreSQL. Só a pessoa na página de entrada do
 * provedor de identidade é representada pelo teste ({@link
 * TestIdentityProvider#issueAuthorizationCode}), e o endpoint de token do provedor impõe a
 * autenticação do cliente, códigos de uso único, o endereço de retorno e o PKCE como um de verdade.
 *
 * <p>O que se prova, por grupo: a requisição de login (PKCE, state, nonce, nada secreto na URL); a
 * sessão estabelecida (identidade registrada, identificador da sessão trocado, atributos do cookie,
 * nenhum token em resposta nenhuma); toda recusa não deixa sessão autenticada nem registra nada; a
 * saída encerra só a sessão local e exige o token de CSRF; a sessão e a API de integração não
 * aceitam a credencial uma da outra. A jornada com o Keycloak real está em {@code
 * scripts/smoke-test.sh}.
 */
@IntegrationTest
class BrowserLoginIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  BrowserLoginIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  // ------------------------------------------------------------------------- a requisição de login

  @Test
  void aLoginRedirectsToTheProviderWithPkceStateAndNonceAndNothingSecretInTheUrl() {
    BrowserSession browser = new BrowserSession(port);
    HttpResponse<String> redirect = browser.get(BrowserSession.LOGIN_PATH);

    assertThat(redirect.statusCode()).isEqualTo(302);
    URI location = BrowserSession.location(redirect);
    assertThat(location.getScheme() + "://" + location.getAuthority() + location.getPath())
        .isEqualTo(TestIdentityProvider.ISSUER + "/protocol/openid-connect/auth");
    Map<String, String> parameters = TestIdentityProvider.queryParameters(location);
    assertThat(parameters)
        .containsEntry("response_type", "code")
        .containsEntry("client_id", TestIdentityProvider.BFF_CLIENT_ID)
        .containsEntry("scope", "openid nexus-display-name nexus-verified-email")
        .containsEntry("code_challenge_method", "S256")
        .containsEntry(
            "redirect_uri", BrowserSession.PUBLIC_BASE_URL + BrowserSession.CALLBACK_PATH);
    // Desafio S256: 32 bytes, base64url sem preenchimento. State e nonce não podem ser adivinhados.
    assertThat(parameters.get("code_challenge")).matches("[A-Za-z0-9_-]{43}");
    assertThat(parameters.get("state")).hasSizeGreaterThanOrEqualTo(32);
    assertThat(parameters.get("nonce")).hasSizeGreaterThanOrEqualTo(32);
    assertThat(parameters).doesNotContainKeys("code_verifier", "client_secret", "id_token_hint");
    assertThat(location.toString()).doesNotContain(TestIdentityProvider.BFF_CLIENT_SECRET);
  }

  /** O login pendente fica numa sessão cujo cookie tem todos os atributos de proteção. */
  @Test
  void theSessionCookieIsHttpOnlySecureAndSameSiteLax() {
    BrowserSession browser = new BrowserSession(port);
    HttpResponse<String> redirect = browser.get(BrowserSession.LOGIN_PATH);

    String cookie =
        BrowserSession.setCookieHeader(redirect, BrowserSession.SESSION_COOKIE).orElseThrow();
    assertThat(BrowserSession.attributes(cookie))
        .containsKey("httponly")
        .containsKey("secure")
        .containsEntry("samesite", "Lax")
        .containsEntry("path", "/");
  }

  // ------------------------------------------------------------------------- a sessão estabelecida

  @Test
  void aSuccessfulLoginRegistersTheIdentityAndChangesTheSessionId() throws SQLException {
    BrowserSession browser = new BrowserSession(port);
    String subject = "browser-first-access-" + UUID.randomUUID();
    Map<String, String> authorization = browser.startLogin();
    String sessionBeforeLogin = browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();

    HttpResponse<String> callback =
        browser.returnFromIdentityProvider(
            identityProvider.issueAuthorizationCode(authorization, subject),
            authorization.get("state"));

    assertThat(callback.statusCode()).isEqualTo(302);
    assertThat(BrowserSession.location(callback).getPath()).isEqualTo(BrowserSession.HOME_PATH);
    String sessionAfterLogin = browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();
    assertThat(sessionAfterLogin).as("session fixation").isNotEqualTo(sessionBeforeLogin);

    HttpResponse<String> session = browser.get(BrowserSession.SESSION_PATH);
    assertThat(session.statusCode()).isEqualTo(200);
    JsonNode body = JSON.readTree(session.body());
    assertThat(body.get("firstAccess").asBoolean()).isTrue();
    assertThat(UUID.fromString(body.get("identityId").asString()))
        .isEqualTo(registeredIdentity(subject));

    BrowserSession replayingTheOldId = new BrowserSession(port);
    replayingTheOldId.setCookie(BrowserSession.SESSION_COOKIE, sessionBeforeLogin);
    assertThat(replayingTheOldId.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(401);
  }

  /**
   * O destino depois do login é fixo: um destino nomeado no retorno (um parâmetro comum de
   * redirecionamento aberto) ou no cabeçalho {@code Referer} é ignorado, então um link montado por
   * terceiros não pode levar a pessoa a nenhum outro lugar depois de ela entrar.
   */
  @Test
  void theLandingAfterLoginIsFixedWhateverTheRequestNames() {
    BrowserSession browser = new BrowserSession(port);
    Map<String, String> authorization = browser.startLogin();
    String code =
        identityProvider.issueAuthorizationCode(
            authorization, "browser-landing-" + UUID.randomUUID());

    HttpResponse<String> callback =
        browser.send(
            "GET",
            BrowserSession.CALLBACK_PATH
                + "?code="
                + code
                + "&state="
                + authorization.get("state")
                + "&next=https://attacker.example/&continue=https://attacker.example/",
            Map.of("Referer", "https://attacker.example/"));

    assertThat(callback.statusCode()).isEqualTo(302);
    assertThat(BrowserSession.location(callback).toString())
        .endsWith(BrowserSession.HOME_PATH)
        .doesNotContain("attacker");
  }

  /**
   * A resposta da sessão descreve a identidade e mais nada: nenhum token, nenhuma claim crua,
   * nenhum subject, nenhum e-mail, e um endereço de saída do provedor sem {@code id_token_hint}. O
   * único valor que se origina numa claim é o nome de exibição, como a plataforma o registrou.
   */
  @Test
  void theSessionResponseCarriesNoTokenNoRawClaimAndNoSubject() {
    BrowserSession browser = new BrowserSession(port);
    String subject = "browser-privacy-" + UUID.randomUUID();
    String email = "privacy-" + UUID.randomUUID() + "@example.test";
    browser.signInWithEmail(identityProvider, subject, email, true);

    HttpResponse<String> session = browser.get(BrowserSession.SESSION_PATH);
    JsonNode body = JSON.readTree(session.body());

    assertThat(body.propertyNames())
        .containsExactlyInAnyOrder(
            "identityId", "displayName", "firstAccess", "identityProviderLogoutUrl");
    // O token desta pessoa não levava nome: o campo está presente e é null, nunca omitido.
    assertThat(body.get("displayName").isNull()).isTrue();
    // Nenhum JWT (todo token serializado começa com "eyJ"), nenhum subject e nenhum e-mail em lugar
    // nenhum do corpo.
    assertThat(session.body()).doesNotContain("eyJ", subject, email);
    assertThat(session.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    Map<String, String> logout =
        TestIdentityProvider.queryParameters(
            URI.create(body.get("identityProviderLogoutUrl").asString()));
    assertThat(logout)
        .containsEntry("client_id", TestIdentityProvider.BFF_CLIENT_ID)
        .containsEntry("post_logout_redirect_uri", BrowserSession.PUBLIC_BASE_URL + "/")
        .doesNotContainKey("id_token_hint");
  }

  /**
   * A sessão diz à pessoa o próprio nome como a plataforma o registrou neste login ({@code
   * GOV-27}): limpo como o nome que os colegas veem (um caractere que troca a direção do texto e os
   * espaços em volta sumiram), e substituído pelo próximo login, inclusive pela falta dele.
   */
  @Test
  void theSessionCarriesTheNameRecordedAtThisSignIn() {
    String subject = "browser-named-" + UUID.randomUUID();
    BrowserSession named = new BrowserSession(port);
    named.signIn(identityProvider, subject, "  Ana \u202EMaria  ");
    BrowserSession later = new BrowserSession(port);
    later.signIn(identityProvider, subject);

    JsonNode namedSession = JSON.readTree(named.get(BrowserSession.SESSION_PATH).body());
    JsonNode laterSession = JSON.readTree(later.get(BrowserSession.SESSION_PATH).body());

    assertThat(namedSession.get("displayName").asString()).isEqualTo("Ana Maria");
    assertThat(laterSession.get("identityId")).isEqualTo(namedSession.get("identityId"));
    assertThat(laterSession.get("displayName").isNull()).isTrue();
    // Uma sessão mantém o nome com que foi aberta: o login posterior não reescreveu o desta.
    assertThat(JSON.readTree(named.get(BrowserSession.SESSION_PATH).body()).get("displayName"))
        .isEqualTo(namedSession.get("displayName"));
  }

  @Test
  void aLaterLoginOfTheSamePersonResolvesTheSameIdentity() {
    String subject = "browser-returning-" + UUID.randomUUID();
    BrowserSession first = new BrowserSession(port);
    first.signIn(identityProvider, subject);
    BrowserSession second = new BrowserSession(port);
    second.signIn(identityProvider, subject);

    JsonNode firstSession = JSON.readTree(first.get(BrowserSession.SESSION_PATH).body());
    JsonNode secondSession = JSON.readTree(second.get(BrowserSession.SESSION_PATH).body());

    assertThat(secondSession.get("identityId")).isEqualTo(firstSession.get("identityId"));
    assertThat(firstSession.get("firstAccess").asBoolean()).isTrue();
    assertThat(secondSession.get("firstAccess").asBoolean()).isFalse();
  }

  /**
   * Dois primeiros logins da mesma pessoa ao mesmo tempo, de dois navegadores: uma identidade, e
   * exatamente uma das duas sessões relata o primeiro acesso.
   */
  @Test
  void concurrentFirstLoginsOfOnePersonShareOneIdentity() throws Exception {
    String subject = "browser-concurrent-" + UUID.randomUUID();
    List<BrowserSession> browsers = List.of(new BrowserSession(port), new BrowserSession(port));
    List<Map<String, String>> authorizations =
        browsers.stream().map(BrowserSession::startLogin).toList();
    List<String> codes =
        authorizations.stream()
            .map(authorization -> identityProvider.issueAuthorizationCode(authorization, subject))
            .toList();
    CyclicBarrier start = new CyclicBarrier(2);

    List<CompletableFuture<Integer>> callbacks =
        List.of(0, 1).stream()
            .map(index ->
                CompletableFuture.supplyAsync(() -> {
                  await(start);
                  return browsers
                      .get(index)
                      .returnFromIdentityProvider(
                          codes.get(index), authorizations.get(index).get("state"))
                      .statusCode();
                }))
            .toList();

    assertThat(callbacks).allSatisfy(callback -> assertThat(callback.get()).isEqualTo(302));
    List<JsonNode> sessions =
        browsers.stream()
            .map(browser -> JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body()))
            .toList();
    assertThat(sessions.get(0).get("identityId")).isEqualTo(sessions.get(1).get("identityId"));
    assertThat(sessions).filteredOn(session -> session.get("firstAccess").asBoolean()).hasSize(1);
  }

  @Test
  void anAnonymousRequestIsAnsweredWithAProblemAndNoSession() {
    HttpResponse<String> response = new HttpProbe(port).get(BrowserSession.SESSION_PATH);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("Location")).isEmpty();
    assertThat(BrowserSession.setCookieHeader(response, BrowserSession.SESSION_COOKIE)).isEmpty();
  }

  // ------------------------------------------------------------------------------ logins recusados

  /**
   * Todos os jeitos de um retorno estar errado. Cada um é respondido com o mesmo problema, e nenhum
   * deixa uma sessão autenticada ou uma identidade registrada.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("refusedCallbacks")
  void aRefusedLoginLeavesNoSessionAndRegistersNothing(String reason, RefusedCallback refusal)
      throws SQLException {
    BrowserSession browser = new BrowserSession(port);
    String subject = "browser-refused-" + UUID.randomUUID();
    Map<String, String> authorization = browser.startLogin();

    HttpResponse<String> callback = refusal.send(browser, identityProvider, authorization, subject);

    assertThat(callback.statusCode()).as(reason).isEqualTo(401);
    assertThat(ProblemDocument.of(callback).code()).isEqualTo("auth.login_failed");
    assertThat(callback.body()).doesNotContain("<script>", "invalid_grant", "nonce");
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(401);
    assertThat(registeredIdentityCount(subject)).isZero();
  }

  static Stream<Arguments> refusedCallbacks() {
    return Stream.of(
        Arguments.of(
            "state of another login",
            (RefusedCallback)
                (browser, provider, authorization, subject) ->
                    browser.returnFromIdentityProvider(
                        provider.issueAuthorizationCode(authorization, subject), "forged-state")),
        Arguments.of(
            "nonce of another login", altered(claims -> claims.claim("nonce", "replayed-nonce"))),
        Arguments.of(
            "ID token from another issuer",
            altered(claims -> claims.issuer("https://other.test.invalid/realms/nexus"))),
        Arguments.of(
            "ID token for another client",
            altered(claims -> claims.audience("another-client").claim("azp", "another-client"))),
        Arguments.of(
            "code bound to another PKCE challenge",
            (RefusedCallback)
                (browser, provider, authorization, subject) -> {
                  Map<String, String> otherChallenge = new java.util.HashMap<>(authorization);
                  otherChallenge.put("code_challenge", "A".repeat(43));
                  return browser.returnFromIdentityProvider(
                      provider.issueAuthorizationCode(otherChallenge, subject),
                      authorization.get("state"));
                }),
        Arguments.of(
            "code already used",
            (RefusedCallback)
                (browser, provider, authorization, subject) -> {
                  // Gasto antes por outro navegador; o provedor descarta um código em qualquer
                  // tentativa.
                  String code = provider.issueAuthorizationCode(authorization, subject);
                  BrowserSession other = new BrowserSession(browser.port());
                  Map<String, String> otherLogin = other.startLogin();
                  other.returnFromIdentityProvider(code, otherLogin.get("state"));
                  return browser.returnFromIdentityProvider(code, authorization.get("state"));
                }),
        Arguments.of(
            "error reported by the provider, with a forged description",
            (RefusedCallback)
                (browser, provider, authorization, subject) ->
                    browser.get(
                        BrowserSession.CALLBACK_PATH
                            + "?error=access_denied&error_description=%3Cscript%3E&state="
                            + authorization.get("state"))),
        Arguments.of(
            "subject no compliant provider sends",
            (RefusedCallback)
                (browser, provider, authorization, subject) ->
                    browser.returnFromIdentityProvider(
                        provider.issueAuthorizationCode(authorization, subject + " with spaces"),
                        authorization.get("state"))));
  }

  // ----------------------------------------------------------------------------------------- saída

  @Test
  void logoutRequiresTheCsrfTokenAndEndsTheLocalSessionOnly() {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "browser-logout-" + UUID.randomUUID());
    browser.get(BrowserSession.SESSION_PATH);
    String signedInSession = browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();

    HttpResponse<String> withoutToken = browser.send("POST", BrowserSession.LOGOUT_PATH, Map.of());
    assertThat(withoutToken.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(withoutToken).code()).isEqualTo("auth.csrf_rejected");
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);

    HttpResponse<String> logout = browser.postWithCsrfToken(BrowserSession.LOGOUT_PATH);

    assertThat(logout.statusCode()).isEqualTo(204);
    assertThat(logout.body()).isEmpty();
    assertThat(browser.cookie(BrowserSession.SESSION_COOKIE)).isEmpty();
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(401);
    BrowserSession replay = new BrowserSession(port);
    replay.setCookie(BrowserSession.SESSION_COOKIE, signedInSession);
    assertThat(replay.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(401);
  }

  @Test
  void theCsrfCookieIsReadableByScriptsButSecureAndStrict() {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "browser-csrf-cookie-" + UUID.randomUUID());

    browser.get(BrowserSession.SESSION_PATH);

    assertThat(browser.cookie(BrowserSession.CSRF_COOKIE)).isPresent();
    assertThat(browser.lastSetCookieHeader(BrowserSession.CSRF_COOKIE))
        .hasValueSatisfying(header ->
            assertThat(BrowserSession.attributes(header))
                .doesNotContainKey("httponly")
                .containsKey("secure")
                .containsEntry("samesite", "Strict")
                .containsEntry("path", "/"));
  }

  // ------------------------------------------------------------------- isolamento entre as cadeias

  @Test
  void aBearerTokenDoesNotOpenTheBrowserSurface() {
    HttpResponse<String> response =
        new HttpProbe(port)
            .getWithBearerToken(BrowserSession.SESSION_PATH, identityProvider.validToken());

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
  }

  @Test
  void aBrowserSessionDoesNotOpenTheIntegrationApi() {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "browser-api-" + UUID.randomUUID());

    HttpResponse<String> response = browser.get("/api/v1/organizations");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
  }

  // --------------------------------------------------------------------------------------- suporte

  /** Um jeito de completar o retorno errado. */
  @FunctionalInterface
  interface RefusedCallback {
    HttpResponse<String> send(
        BrowserSession browser,
        TestIdentityProvider provider,
        Map<String, String> authorization,
        String subject);
  }

  private static RefusedCallback altered(
      UnaryOperator<com.nimbusds.jwt.JWTClaimsSet.Builder> alteration) {
    return (browser, provider, authorization, subject) ->
        browser.returnFromIdentityProvider(
            provider.issueAuthorizationCode(authorization, subject, alteration),
            authorization.get("state"));
  }

  private static UUID registeredIdentity(String subject) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "select id from public.identities where issuer = ? and subject = ?")) {
      statement.setString(1, TestIdentityProvider.ISSUER);
      statement.setString(2, subject);
      try (ResultSet row = statement.executeQuery()) {
        assertThat(row.next()).as("identity registered").isTrue();
        return row.getObject(1, UUID.class);
      }
    }
  }

  private static int registeredIdentityCount(String subjectPrefix) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "select count(*) from public.identities where subject like ? || '%'")) {
      statement.setString(1, subjectPrefix);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getInt(1);
      }
    }
  }

  private static void await(CyclicBarrier barrier) {
    try {
      barrier.await();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
