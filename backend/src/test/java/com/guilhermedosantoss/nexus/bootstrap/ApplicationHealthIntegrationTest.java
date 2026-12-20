package com.guilhermedosantoss.nexus.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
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

  /** The endpoint is anonymous: listing components would disclose the internal topology. */
  @Test
  void aggregateHealthIsPublicAndRevealsNoInternals() {
    HttpResponse<String> response = http.get("/actuator/health");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body())
        .contains("\"status\":\"UP\"")
        .doesNotContain("components", "details", "db", "diskSpace");
  }

  /**
   * Liveness answers "should this process be restarted?". It keeps the Spring Boot default group
   * (process state only): if the database were part of it, a database outage would make the
   * orchestrator restart healthy instances in a loop. The dependency belongs to readiness, below.
   */
  @Test
  void livenessProbeReportsUpWithoutDependingOnExternalSystems() {
    HttpResponse<String> response = http.get("/actuator/health/liveness");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"");
  }

  /**
   * Readiness answers "may this instance receive traffic?". The integration profile shows the
   * components of this group only, so the test can prove which indicators gate it.
   */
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
