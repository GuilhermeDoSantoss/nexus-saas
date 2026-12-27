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
 * Browser login of the backend-for-frontend, end to end over HTTP ({@code IAM-02}, {@code IAM-04}).
 *
 * <p>The application runs unchanged: real filter chain, real token exchange over HTTP, real ID
 * token validation, real identity registration in PostgreSQL. Only the person at the identity
 * provider's sign-in page is played by the test ({@link
 * TestIdentityProvider#issueAuthorizationCode}), and the provider's token endpoint enforces client
 * authentication, single-use codes, the redirect URI and PKCE like a real one.
 *
 * <p>What is proven, by group: the login request (PKCE, state, nonce, nothing secret in the URL);
 * the established session (identity registered, session id changed, cookie attributes, no token in
 * any response); every refusal leaves no signed-in session and registers nothing; logout ends the
 * local session only and requires the CSRF token; the session and the integration API do not accept
 * each other's credentials. The real Keycloak journey is in {@code scripts/smoke-test.sh}.
 */
@IntegrationTest
class BrowserLoginIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  BrowserLoginIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  // ---------------------------------------------------------------- the login request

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
    // S256 challenge: 32 bytes, base64url without padding. State and nonce are unguessable.
    assertThat(parameters.get("code_challenge")).matches("[A-Za-z0-9_-]{43}");
    assertThat(parameters.get("state")).hasSizeGreaterThanOrEqualTo(32);
    assertThat(parameters.get("nonce")).hasSizeGreaterThanOrEqualTo(32);
    assertThat(parameters).doesNotContainKeys("code_verifier", "client_secret", "id_token_hint");
    assertThat(location.toString()).doesNotContain(TestIdentityProvider.BFF_CLIENT_SECRET);
  }

  /** The pending login lives in a session whose cookie has every protective attribute. */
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

  // ---------------------------------------------------------------- the established session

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
   * The landing after login is fixed: a destination named in the callback (a common open-redirect
   * parameter) or in the {@code Referer} header is ignored, so a link built by a third party cannot
   * send the person anywhere else once signed in.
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
   * The session response describes the identity and nothing else: no token, no raw claim, no
   * subject, no e-mail, and a provider logout address without {@code id_token_hint}. The only value
   * that originates in a claim is the display name, as the platform recorded it.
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
    // This person's token carried no name: the field is present and null, never left out.
    assertThat(body.get("displayName").isNull()).isTrue();
    // No JWT (every serialized token starts with "eyJ"), no subject and no e-mail anywhere in the
    // body.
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
   * The session tells the person their own name as the platform recorded it at this sign-in ({@code
   * GOV-27}): cleaned like the name colleagues see (a text-direction override and the surrounding
   * spaces are gone), and replaced by the next sign-in, including by its absence.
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
    // A session keeps the name it was opened with: the later sign-in did not rewrite this one.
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
   * Two first logins of the same person at the same time, from two browsers: one identity, and
   * exactly one of the two sessions reports the first access.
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

  // ---------------------------------------------------------------- refused logins

  /**
   * Every way a callback can be wrong. Each is answered with the same problem, and none leaves a
   * signed-in session or a registered identity behind.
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
                  // Spent by another browser first; the provider removes a code on any attempt.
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

  // ---------------------------------------------------------------- logout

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

  // ---------------------------------------------------------------- chain isolation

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

  // ---------------------------------------------------------------- support

  /** One way of completing the callback wrongly. */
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
