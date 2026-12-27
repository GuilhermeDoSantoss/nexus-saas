package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * The problem counter the security alerts read (OBS-02, OBS-07): the platform's own errors are
 * counted from zero, so the first burst after a start is visible to Prometheus.
 */
class ProblemLoggerTest {

  private static final String METER = "nexus.http.problems";

  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private final ProblemLogger problems = new ProblemLogger(meters);

  @Test
  void everyPlatformErrorIsCountedFromZero() {
    assertThat(meters.find(METER).counters()).hasSize(PlatformError.values().length);
    for (PlatformError error : PlatformError.values()) {
      assertThat(counter(error).count()).as(error.name()).isZero();
    }
  }

  /** The increment lands on the series registered at start-up, not on a second one. */
  @Test
  void aProblemIncrementsTheRegisteredSeries() {
    ProblemDetail problem = ProblemDetail.forStatus(401);
    problem.setProperty("code", "auth.invalid_token");

    problems.record(problem, new MockHttpServletRequest("GET", "/api/v1/organizations"), null);

    assertThat(counter(PlatformError.INVALID_TOKEN).count()).isEqualTo(1);
    assertThat(meters.find(METER).counters()).hasSize(PlatformError.values().length);
  }

  private Counter counter(PlatformError error) {
    return meters
        .get(METER)
        .tag("status", Integer.toString(error.type().status().value()))
        .tag("code", error.code().value())
        .counter();
  }
}
