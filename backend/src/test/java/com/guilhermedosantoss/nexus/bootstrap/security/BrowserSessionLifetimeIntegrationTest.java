package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * Os limites de sessão da superfície do navegador de ponta a ponta ({@code IAM-06}): login real,
 * cadeia de filtros real, armazenamento de sessões real; o teste só move o relógio, então nenhum
 * espera.
 *
 * <p>Os limites são os padrões configurados: 30 minutos de inatividade e 8 horas no total.
 */
@IntegrationTest
class BrowserSessionLifetimeIntegrationTest {

  private final int port;
  private final MutableClock clock;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired
  BrowserSessionLifetimeIntegrationTest(
      @Value("${local.server.port}") int port, MutableClock clock) {
    this.port = port;
    this.clock = clock;
  }

  @AfterEach
  void backToTheRealTime() {
    clock.reset();
  }

  /**
   * Cada requisição renova o limite de inatividade; trinta minutos sem uma encerram a sessão. O
   * cookie antigo é então descartado e, reapresentado, não autentica mais.
   */
  @Test
  void aSessionEndsAfterThirtyMinutesWithoutARequest() {
    BrowserSession browser = signedIn("idle");
    String cookie = browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();

    clock.advance(Duration.ofMinutes(29));
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
    clock.advance(Duration.ofMinutes(29));
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode())
        .as("58 minutes after sign-in, 29 after the last request")
        .isEqualTo(200);

    clock.advance(Duration.ofMinutes(30));
    HttpResponse<String> expired = browser.get(BrowserSession.SESSION_PATH);

    assertThat(expired.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(expired).code()).isEqualTo("auth.session_expired");
    assertThat(expired.body()).doesNotContain("identityId");
    // A resposta do vencimento é escrita pelo próprio filtro de duração; mesmo assim leva os
    // cabeçalhos de segurança de toda outra resposta (o filtro roda depois do que escreve os
    // cabeçalhos).
    assertThat(expired.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
    assertThat(expired.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
    assertThat(browser.cookie(BrowserSession.SESSION_COOKIE)).as("cookie dropped").isEmpty();
    BrowserSession replay = new BrowserSession(port);
    replay.setCookie(BrowserSession.SESSION_COOKIE, cookie);
    HttpResponse<String> replayed = replay.get(BrowserSession.SESSION_PATH);
    assertThat(replayed.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(replayed).code()).isEqualTo("auth.authentication_required");
  }

  /** Uma requisição a cada 25 minutos só mantém a sessão viva até oito horas depois do login. */
  @Test
  void anActiveSessionEndsEightHoursAfterSignIn() {
    BrowserSession browser = signedIn("absolute");
    for (int request = 1; request <= 19; request++) {
      clock.advance(Duration.ofMinutes(25));
      assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode())
          .as("%d minutes after sign-in", request * 25)
          .isEqualTo(200);
    }

    clock.advance(Duration.ofMinutes(5));
    HttpResponse<String> expired = browser.get(BrowserSession.SESSION_PATH);

    assertThat(expired.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(expired).code()).isEqualTo("auth.session_expired");
  }

  /**
   * Uma mudança enviada numa sessão vencida, com um token de CSRF válido, é respondida com 401
   * antes do CSRF e antes de qualquer controller: nada é criado.
   */
  @Test
  void aMutationOnAnExpiredSessionChangesNothing() throws SQLException {
    BrowserSession browser = signedIn("mutation");
    String token = browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    String slug = "expired-" + UUID.randomUUID().toString().substring(0, 13);

    clock.advance(Duration.ofMinutes(31));
    HttpResponse<String> refused =
        browser.send(
            "POST",
            "/app/api/v1/organizations",
            Map.of(
                BrowserSession.CSRF_HEADER, token, "Idempotency-Key", UUID.randomUUID().toString()),
            "{\"name\":\"Empresa expirada\",\"slug\":\"" + slug + "\"}");

    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(refused).code()).isEqualTo("auth.session_expired");
    assertThat(organizationsWithSlug(slug)).isZero();
  }

  /** Também não se sai de uma sessão que venceu pelo tempo: ela não existe mais. */
  @Test
  void logoutOfAnExpiredSessionIsAnsweredAsExpired() {
    BrowserSession browser = signedIn("logout");

    clock.advance(Duration.ofHours(9));
    HttpResponse<String> logout = browser.postWithCsrfToken(BrowserSession.LOGOUT_PATH);

    assertThat(logout.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(logout).code()).isEqualTo("auth.session_expired");
  }

  private BrowserSession signedIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "session-" + label + "-" + UUID.randomUUID());
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
    return browser;
  }

  private static long organizationsWithSlug(String slug) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement("select count(*) from public.tenants where slug = ?")) {
      statement.setString(1, slug);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getLong(1);
      }
    }
  }
}
