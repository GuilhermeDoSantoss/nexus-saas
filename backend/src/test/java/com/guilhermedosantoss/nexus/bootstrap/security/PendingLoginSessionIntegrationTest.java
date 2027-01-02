package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.apache.catalina.Context;
import org.apache.catalina.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;

/**
 * Uma sessão que só guarda um login pendente vive pelo limite de inatividade (30 min), e não pelo
 * tempo do contêiner (8 h); completado o login, a sessão autenticada recebe de volta o tempo do
 * contêiner (SEC-02, {@link PendingLoginRequestRepository}).
 *
 * <p>O tempo é lido do próprio objeto de sessão do contêiner de servlets, porque não é visível por
 * HTTP: é o contêiner que descarta a sessão quando ela vence.
 */
@IntegrationTest
class PendingLoginSessionIntegrationTest {

  private static final int IDLE_LIMIT_SECONDS = 30 * 60;
  private static final int CONTAINER_TIMEOUT_SECONDS = 8 * 60 * 60;

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  @Autowired private WebServerApplicationContext context;

  PendingLoginSessionIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @Test
  void aPendingSignInExpiresAfterTheIdleLimitAndASignedInSessionAfterTheContainerTimeout()
      throws IOException {
    BrowserSession browser = new BrowserSession(port);

    Map<String, String> authorization = browser.startLogin();
    String pending = browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();

    assertThat(containerSession(pending).getMaxInactiveInterval()).isEqualTo(IDLE_LIMIT_SECONDS);

    String code =
        identityProvider.issueAuthorizationCode(
            authorization, "pending-login-" + UUID.randomUUID());
    assertThat(browser.returnFromIdentityProvider(code, authorization.get("state")).statusCode())
        .isEqualTo(302);
    String signedIn = browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();

    // A proteção contra fixação trocou o identificador; a sessão autenticada tem de novo o tempo do
    // contêiner.
    assertThat(signedIn).isNotEqualTo(pending);
    assertThat(containerSession(signedIn).getMaxInactiveInterval())
        .isEqualTo(CONTAINER_TIMEOUT_SECONDS);
  }

  private Session containerSession(String id) throws IOException {
    TomcatWebServer server = (TomcatWebServer) context.getWebServer();
    Context application = (Context) server.getTomcat().getHost().findChildren()[0];
    Session session = application.getManager().findSession(id);
    assertThat(session).as("container session %s", id).isNotNull();
    return session;
  }
}
