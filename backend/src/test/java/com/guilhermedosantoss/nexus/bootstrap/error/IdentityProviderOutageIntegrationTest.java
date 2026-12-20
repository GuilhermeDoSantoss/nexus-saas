package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.TestPropertySource;

/**
 * Behaviour of the integration API while the identity provider's signing keys cannot be fetched.
 *
 * <p>The application is started with a key-set address where nothing listens, which is what a
 * Keycloak outage looks like from here. A token cannot be verified in that state, and that is not
 * the same as a bad token: answering 401 would make every correctly configured client discard a
 * valid credential. The outage must surface as a retryable 503, with no detail about the provider.
 *
 * <p>The failure is raised inside the security filter chain, before any controller. During an
 * outage it happens on every authenticated request, so how it is logged matters as much as how it
 * is answered: once, by the application, with the correlation id, and never by the servlet
 * container, whose entry would carry a second stack trace and no correlation.
 *
 * <p>The health probes do not depend on the identity provider, so the instance stays in rotation
 * and recovers by itself when the keys become reachable again.
 */
@IntegrationTest
@TestPropertySource(
    properties =
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri="
            + "http://127.0.0.1:9/realms/nexus/protocol/openid-connect/certs")
class IdentityProviderOutageIntegrationTest {

  private final HttpProbe http;
  private final ListAppender<ILoggingEvent> problemLog = new ListAppender<>();
  private final ListAppender<ILoggingEvent> containerLog = new ListAppender<>();

  IdentityProviderOutageIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @BeforeEach
  void captureLogs() {
    problemLog.start();
    logger(ProblemLogger.class.getName()).addAppender(problemLog);
    containerLog.start();
    logger(SERVLET_CONTAINER).addAppender(containerLog);
  }

  @AfterEach
  void releaseLogs() {
    logger(ProblemLogger.class.getName()).detachAppender(problemLog);
    problemLog.stop();
    logger(SERVLET_CONTAINER).detachAppender(containerLog);
    containerLog.stop();
  }

  @Test
  void tokenThatCannotBeVerifiedIsReportedAsATemporaryOutage() {
    HttpResponse<String> response =
        http.getWithBearerToken("/api/v1/anything", TestIdentityProvider.shared().validToken());

    assertThat(response.statusCode()).isEqualTo(503);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(problem.rawBody()).doesNotContain("127.0.0.1", "certs", "JWK", "Jwt");
    // The token may be valid: the client must retry, not authenticate again.
    assertThat(response.headers().allValues("WWW-Authenticate")).isEmpty();
  }

  @Test
  void outageIsLoggedOnceByTheApplicationAndNeverByTheContainer() {
    HttpResponse<String> response =
        http.getWithBearerToken("/api/v1/anything", TestIdentityProvider.shared().validToken());

    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problemLog.list).hasSize(1);
    ILoggingEvent entry = problemLog.list.get(0);
    assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
    assertThat(entry.getFormattedMessage())
        .startsWith("HTTP problem status=503 code=platform.dependency_unavailable");
    assertThat(entry.getMDCPropertyMap()).containsEntry("correlationId", problem.correlationId());
    assertThat(containerLog.list)
        .filteredOn(event -> event.getLevel().isGreaterOrEqual(Level.WARN))
        .as("failures logged by the servlet container")
        .isEmpty();
  }

  /** Requests without a credential never needed the keys and are refused as usual. */
  @Test
  void anonymousRequestIsStillAskedToAuthenticate() {
    HttpResponse<String> response = http.get("/api/v1/anything");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
  }

  @Test
  void readinessDoesNotDependOnTheIdentityProvider() {
    HttpResponse<String> response = http.get("/actuator/health/readiness");

    assertThat(response.statusCode()).isEqualTo(200);
  }

  /** Parent of every logger the embedded servlet container uses for request processing. */
  private static final String SERVLET_CONTAINER = "org.apache.catalina";

  private static Logger logger(String name) {
    return (Logger) LoggerFactory.getLogger(name);
  }
}
