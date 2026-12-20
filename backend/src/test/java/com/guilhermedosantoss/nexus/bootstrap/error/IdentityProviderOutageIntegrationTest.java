package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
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

  IdentityProviderOutageIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @Test
  void tokenThatCannotBeVerifiedIsReportedAsATemporaryOutage() {
    HttpResponse<String> response =
        http.getWithBearerToken("/api/v1/anything", TestIdentityProvider.shared().validToken());

    assertThat(response.statusCode()).isEqualTo(503);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(problem.rawBody()).doesNotContain("127.0.0.1", "certs", "JWK", "Jwt");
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
}
