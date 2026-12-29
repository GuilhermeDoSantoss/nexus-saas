package com.guilhermedosantoss.nexus.bootstrap.error;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Writes the log entry that corresponds to an error response.
 *
 * <p>The response carries only what is safe to publish; the log entry carries the rest (the
 * exception and its stack trace for server errors). Both share the correlation id, which is already
 * in the logging context, so an operator goes from the id a customer quotes to the cause.
 *
 * <p>Levels follow who has to act: {@code ERROR} for server errors (someone must look), {@code
 * WARN} for a denied operation (may be an attack or a misconfigured role), {@code INFO} for other
 * client errors and {@code DEBUG} for unauthenticated requests, which arrive in bulk from scanners
 * and would bury the useful entries.
 *
 * <p>The raw request path is never logged: paths can embed secrets such as invitation tokens. The
 * route pattern is logged instead when a handler was matched.
 *
 * <p>Every problem is also counted ({@code nexus_http_problems_total}, OBS-02) by status and code.
 * Both are closed sets fixed by the code (the error catalogue), so the counter's cardinality is
 * bounded whatever the traffic; no route, tenant or identity is a label. This is what the security
 * dashboard and the alerts read: authentication and authorization refusals by reason, quota
 * rejections, rate-limit refusals and server errors, all from one place.
 *
 * <p>The counters of the platform's own errors exist from start-up, at zero. A counter born with
 * its first increment gives Prometheus nothing to compare with, so {@code rate} and {@code
 * increase} read the first burst after a start as no change, and an attack on a freshly started
 * application would raise no alert (OBS-07). Business codes are declared by each module and no
 * alert reads them, so they keep appearing with their first occurrence.
 */
@Component
class ProblemLogger {

  private static final Logger LOGGER = LoggerFactory.getLogger(ProblemLogger.class);
  private static final String FORMAT = "HTTP problem status={} code={} method={} route={}";
  private static final String UNMATCHED_ROUTE = "-";
  private static final String PROBLEMS_METER = "nexus.http.problems";

  private final MeterRegistry meters;

  ProblemLogger(MeterRegistry meters) {
    this.meters = Objects.requireNonNull(meters, "meters");
    for (PlatformError error : PlatformError.values()) {
      problems(error.type().status().value(), error.code().value());
    }
  }

  /**
   * Records the problem.
   *
   * @param cause exception that produced the problem, or {@code null} when only a status is known;
   *     its stack trace is written for server errors only
   */
  void record(ProblemDetail problem, HttpServletRequest request, Throwable cause) {
    int status = problem.getStatus();
    Object code = problem.getProperties() == null ? null : problem.getProperties().get("code");
    String method = OriginalRequest.methodOf(request);
    String route = routeOf(request);
    problems(status, String.valueOf(code)).increment();

    if (status >= 500) {
      LOGGER.error(FORMAT, status, code, method, route, cause);
    } else if (status == 403) {
      LOGGER.warn(FORMAT, status, code, method, route);
    } else if (status == 401) {
      LOGGER.debug(FORMAT, status, code, method, route);
    } else {
      LOGGER.info(FORMAT, status, code, method, route);
    }
  }

  // The one definition of the counter's name and labels: registration and increment must agree, or
  // the zero registered at start-up would belong to another series.
  private Counter problems(int status, String code) {
    return meters.counter(PROBLEMS_METER, "status", Integer.toString(status), "code", code);
  }

  private static String routeOf(HttpServletRequest request) {
    // On the ERROR dispatch the matched pattern is the error page itself, which says nothing.
    if (request.getDispatcherType() != DispatcherType.REQUEST) {
      return UNMATCHED_ROUTE;
    }
    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    return pattern == null ? UNMATCHED_ROUTE : pattern.toString();
  }
}
