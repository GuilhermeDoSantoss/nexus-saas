package io.github.guilhermedosantoss.nexus.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.guilhermedosantoss.nexus.testsupport.HttpProbe;
import io.github.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

/**
 * Proves that the application starts with its production configuration against a real PostgreSQL
 * and that the operational probes behave as orchestrators expect.
 */
@IntegrationTest
class ApplicationHealthIntegrationTest {

  private final HttpProbe http;

  ApplicationHealthIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @Test
  void aggregateHealthIsPublicAndRevealsNoInternals() {
    HttpResponse<String> response = http.get("/actuator/health");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body())
        .contains("\"status\":\"UP\"")
        .doesNotContain("components", "details", "db", "diskSpace");
  }

  @Test
  void livenessProbeReportsUpWithoutDependingOnExternalSystems() {
    HttpResponse<String> response = http.get("/actuator/health/liveness");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"");
  }

  @Test
  void readinessProbeIsGatedByTheDatabase() {
    HttpResponse<String> response = http.get("/actuator/health/readiness");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body())
        .contains("\"status\":\"UP\"")
        .contains("\"db\":{\"status\":\"UP\"")
        .contains("\"readinessState\":{\"status\":\"UP\"");
  }
}
