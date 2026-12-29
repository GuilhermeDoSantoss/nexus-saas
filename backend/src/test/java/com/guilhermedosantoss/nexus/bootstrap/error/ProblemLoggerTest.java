package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * The problem counter the security alerts read (OBS-02, OBS-07): the platform's own errors are
 * counted from zero, so the first burst after a start is visible to Prometheus.
 */
@ExtendWith(OutputCaptureExtension.class)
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

  /**
   * A refusal rendered by the container is logged with the method the client used, not with the
   * {@code GET} of the dispatch to the error page.
   */
  @Test
  void theLogTellsTheMethodOfTheClient(CapturedOutput output) {
    ProblemDetail problem = ProblemDetail.forStatus(400);
    problem.setProperty("code", "request.rejected");
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
    request.setAttribute(RequestDispatcher.ERROR_METHOD, "DELETE");

    problems.record(problem, request, null);

    assertThat(output)
        .contains("HTTP problem status=400 code=request.rejected method=DELETE route=-");
  }

  private Counter counter(PlatformError error) {
    return meters
        .get(METER)
        .tag("status", Integer.toString(error.type().status().value()))
        .tag("code", error.code().value())
        .counter();
  }
}
